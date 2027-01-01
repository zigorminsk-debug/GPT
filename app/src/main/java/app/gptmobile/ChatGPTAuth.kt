package app.gptmobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jwt.SignedJWT
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Open-source Sign in with ChatGPT flow.
 * The loopback listener exists only during an explicit user sign-in attempt.
 */
class SignInCancelledException : Exception("Вход отменён пользователем")

class ChatGPTAuth(private val context: Context) {
    private val http = OkHttpClient.Builder()
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    data class Account(val email: String, val clientId: String)
    private val refreshMutex = Mutex()

    @Volatile private var cancelled = false
    @Volatile private var activeListener: ServerSocket? = null

    /** Закрывает loopback-слушатель и прерывает ожидающий вход из другого потока. */
    fun cancelPendingSignIn() {
        cancelled = true
        runCatching { activeListener?.close() }
    }

    private fun prefs() = EncryptedSharedPreferences.create(
        context,
        "gpt_mobile_secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun currentAccount(): Account? {
        val p = prefs()
        val email = p.getString("email", null) ?: return null
        val clientId = p.getString("client_id", null) ?: return null
        return Account(email, clientId)
    }

    suspend fun getValidAccessToken(): String = refreshMutex.withLock {
        val p = prefs()
        val current = p.getString("access_token", null) ?: error("Сначала войди через ChatGPT.")
        if (System.currentTimeMillis() < p.getLong("expires_at", 0L) - 60_000L) return@withLock current
        val refresh = p.getString("refresh_token", null) ?: error("Сессия истекла. Войди через ChatGPT снова.")
        val clientId = p.getString("client_id", null) ?: error("Не найден client ID.")
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refresh)
            .add("client_id", clientId)
            .add("resource", "https://api.openai.com/v1")
            .build()
        val request = Request.Builder()
            .url("https://auth.openai.com/api/accounts/oauth/token")
            .post(form)
            .build()
        val data = http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Не удалось обновить сессию (${response.code}). Войди снова.")
            JSONObject(raw)
        }
        val access = data.getString("access_token")
        val editor = p.edit()
            .putString("access_token", access)
            .putLong("expires_at", System.currentTimeMillis() + data.optLong("expires_in", 3600) * 1000)
        if (data.has("refresh_token")) editor.putString("refresh_token", data.getString("refresh_token"))
        if (data.has("id_token")) editor.putString("id_token", data.getString("id_token"))
        editor.apply()
        access
    }

    suspend fun signOut(): Boolean = withContext(Dispatchers.IO) {
        val p = prefs()
        val refresh = p.getString("refresh_token", null)
        val clientId = p.getString("client_id", null)
        var revoked = false
        if (!refresh.isNullOrBlank() && !clientId.isNullOrBlank()) {
            runCatching {
                val metadataRequest = Request.Builder()
                    .url("https://auth.openai.com/.well-known/openid-configuration")
                    .get().build()
                val endpoint = http.newCall(metadataRequest).execute().use { response ->
                    if (!response.isSuccessful) error("OAuth metadata unavailable")
                    JSONObject(response.body?.string().orEmpty()).getString("revocation_endpoint")
                }
                val form = FormBody.Builder()
                    .add("token", refresh)
                    .add("token_type_hint", "refresh_token")
                    .add("client_id", clientId)
                    .build()
                val revokeRequest = Request.Builder().url(endpoint).post(form).build()
                http.newCall(revokeRequest).execute().use { response ->
                    if (!response.isSuccessful) error("Remote revocation failed")
                    revoked = true
                }
            }
        }
        // Keep host_id and client_id so the same registration can be reauthorized later.
        p.edit().remove("email").remove("subject").remove("id_token")
            .remove("access_token").remove("refresh_token").remove("expires_at")
            .remove("scopes").apply()
        revoked
    }

    suspend fun signIn(openBrowser: (String) -> Unit, onStep: (String) -> Unit = {}): Account = withContext(Dispatchers.IO) {
        val p = prefs()
        val hostId = p.getString("host_id", null) ?: "urn:uuid:${UUID.randomUUID()}".also {
            p.edit().putString("host_id", it).apply()
        }
        val state = randomUrlSafe(32)
        val nonce = randomUrlSafe(32)
        val verifier = randomUrlSafe(64)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        )

        cancelled = false
        try {
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            // Окно ожидания колбэка должно пережить чтение экрана согласия и подписание.
            // Дефолтные 3 минуты убивали слушатель ДО того, как пользователь успевал
            // нажать «Подключить» — браузер после авторизации упирался в мёртвый порт.
            server.soTimeout = 15 * 60 * 1000
            activeListener = server
            onStep("Слушаю колбэк на 127.0.0.1:" + server.localPort + "…")
            val redirect = "http://127.0.0.1:${server.localPort}/auth/callback"
            val savedClientId = p.getString("client_id", null)
            val params = linkedMapOf(
                "client_id" to (savedClientId ?: "dynamic_agent_client"),
                "response_type" to "code",
                "redirect_uri" to redirect,
                "scope" to "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct",
                "resource" to "https://api.openai.com/v1",
                "state" to state,
                "nonce" to nonce,
                "code_challenge_method" to "S256",
                "code_challenge" to challenge,
                "ext_agent_host_id" to hostId
            )
            if (savedClientId == null) {
                params["agent_name_hint"] = "GPT Mobile"
            } else {
                // Повторная авторизация: id_token_hint идентифицирует аккаунт и по
                // документации SIWC пропускает выбор аккаунта/consent — без него
                // каждый вход выглядел как полная повторная авторизация.
                p.getString("id_token", null)?.takeIf { it.isNotBlank() }
                    ?.let { params["id_token_hint"] = it }
                p.getString("email", null)?.takeIf { it.isNotBlank() }
                    ?.let { params["login_hint"] = it }
            }
            val url = "https://auth.openai.com/api/accounts/authorize?" +
                params.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

            onStep("Открываю браузер…")
            withContext(Dispatchers.Main) {
                openBrowser(url)
            }

            // Ignore browser resource requests and wait for the actual OAuth callback.
            var callback: Uri? = null
            while (callback == null) {
                val query = try {
                    server.accept().use { socket ->
                    socket.soTimeout = 30_000
                    val input = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                    val requestLine = input.readLine() ?: error("Пустой ответ авторизации")
                    while (input.readLine()?.isNotEmpty() == true) { /* consume headers */ }
                    val requestTarget = requestLine.split(" ").getOrNull(1)
                        ?: error("Некорректный callback")
                    val uri = Uri.parse("http://127.0.0.1$requestTarget")
                    val isCallback = uri.path == "/auth/callback"
                    val output = socket.getOutputStream()
                    if (isCallback) {
                        // Завершаем вход одним действием: браузер 302-редиректится на
                        // Android intent приложения, Custom Tab уходит с переднего плана,
                        // GPT Mobile возвращается сам — без второго нажатия пользователя.
                        // Обмен code/PKCE на токены продолжается параллельно ниже.
                        val response = "HTTP/1.1 302 Found\r\n" +
                            "Location: intent://auth-complete#Intent;scheme=gptmobile;package=app.gptmobile;end\r\n" +
                            "Cache-Control: no-store\r\n" +
                            "Content-Length: 0\r\n" +
                            "Connection: close\r\n\r\n"
                        output.write(response.toByteArray(Charsets.UTF_8))
                    } else {
                        // favicon.ico и прочие служебные запросы браузера игнорируем.
                        output.write(
                            "HTTP/1.1 204 No Content\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                .toByteArray(Charsets.UTF_8)
                        )
                    }
                    output.flush()
                        if (isCallback) uri else null
                    }
                } catch (e: Exception) {
                    if (cancelled) throw SignInCancelledException()
                    throw e
                }
                if (query != null) callback = query
            }
            onStep("Колбэк получен. Проверяю state…")
            val callbackUri = callback ?: error("OAuth callback не получен")
            require(callbackUri.getQueryParameter("state") == state) { "Проверка OAuth state не пройдена" }
            callbackUri.getQueryParameter("error")?.let { error("OpenAI отклонил вход: $it") }
            val code = callbackUri.getQueryParameter("code") ?: error("OpenAI не вернул код авторизации")
            val callbackClientId = callbackUri.getQueryParameter("client_id")
            if (savedClientId != null && callbackClientId != null && savedClientId != callbackClientId) {
                error("OpenAI вернул другой client_id для существующего подключения.")
            }
            val issuedClientId = callbackClientId ?: savedClientId
                ?: error("OpenAI не вернул client_id регистрации")

            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", redirect)
                .add("client_id", issuedClientId)
                .add("code_verifier", verifier)
                .add("resource", "https://api.openai.com/v1")
                .build()
            onStep("Обмениваю код на токены…")
            val tokenRequest = Request.Builder()
                .url("https://auth.openai.com/api/accounts/oauth/token")
                .post(form)
                .build()
            val tokenJson = http.newCall(tokenRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) error("Не удалось получить токен (${response.code}): $raw")
                JSONObject(raw)
            }

            onStep("Проверяю подпись ID token…")
            val idToken = tokenJson.getString("id_token")
            val claims = verifyIdToken(idToken, issuedClientId, nonce)
            val scopes = tokenJson.optString("scope", "").split(" ").toSet()
            require("chatgpt.tokens.use.direct" in scopes && "resource.invoke" in scopes) {
                "Аккаунт не разрешил использование лимита ChatGPT для приложения."
            }
            val email = claims.optString("email", "ChatGPT account")
            val subject = claims.optString("sub")
            require(subject.isNotBlank()) { "В ID token отсутствует subject." }
            p.edit()
                .putString("client_id", issuedClientId)
                .putString("email", email)
                .putString("subject", subject)
                .putString("id_token", idToken)
                .putString("access_token", tokenJson.getString("access_token"))
                .putString("refresh_token", tokenJson.getString("refresh_token"))
                .putLong("expires_at", System.currentTimeMillis() + tokenJson.optLong("expires_in", 3600) * 1000)
                .putString("scopes", scopes.joinToString(" "))
                .apply()
            Account(email, issuedClientId)
        }
        } finally {
            activeListener = null
        }
    }

    private fun verifyIdToken(token: String, clientId: String, expectedNonce: String): JSONObject {
        val jwt = SignedJWT.parse(token)
        val jwks = JWKSet.load(URL("https://auth.openai.com/.well-known/jwks.json"))
        val key = jwks.getKeyByKeyId(jwt.header.keyID) as? RSAKey
            ?: error("Не найден ключ подписи OpenAI")
        require(jwt.verify(RSASSAVerifier(key.toRSAPublicKey()))) { "Недействительная подпись ID token" }
        val claims = jwt.jwtClaimsSet
        require(claims.issuer == "https://auth.openai.com") { "Неверный issuer ID token" }
        require(claims.audience.contains(clientId)) { "Неверная audience ID token" }
        require(claims.expirationTime?.time?.let { it > System.currentTimeMillis() } == true) { "ID token истёк" }
        require(claims.getStringClaim("nonce") == expectedNonce) { "Неверный nonce ID token" }
        return JSONObject(claims.toJSONObject())
    }

    private fun randomUrlSafe(bytes: Int): String {
        val data = ByteArray(bytes)
        SecureRandom().nextBytes(data)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
