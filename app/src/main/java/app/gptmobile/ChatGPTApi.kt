package app.gptmobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class GPTModel(val slug: String, val name: String)

class ChatGPTApi(private val auth: ChatGPTAuth) {
    private val http = OkHttpClient.Builder()
        .callTimeout(3, TimeUnit.MINUTES)
        .build()

    suspend fun listModels(): List<GPTModel> = withContext(Dispatchers.IO) {
        val token = auth.getValidAccessToken()
        val request = Request.Builder()
            .url("https://api.openai.com/v1/models")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        var lastError: IOException? = null
        repeat(3) { attempt ->
            try {
                return@withContext http.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        if (response.code == 408 || response.code == 429 || response.code >= 500) {
                            throw IOException("Временная ошибка загрузки моделей (" + response.code + ").")
                        }
                        throw apiError(response.code, raw)
                    }
                    val root = JSONObject(raw)
                    // The public /v1/models schema uses "data" with id/name.
                    // Some ChatGPT account endpoints expose "models" with slug/display_name.
                    val models = root.optJSONArray("data") ?: root.optJSONArray("models") ?: JSONArray()
                    buildList {
                        for (i in 0 until models.length()) {
                            val item = models.optJSONObject(i) ?: continue
                            val visibility = item.optString("visibility")
                            if (visibility.isNotBlank() && visibility != "list") continue
                            val slug = item.optString("slug").ifBlank { item.optString("id") }
                            val name = item.optString("display_name")
                                .ifBlank { item.optString("name") }
                                .ifBlank { slug }
                            if (slug.isNotBlank()) add(GPTModel(slug, name))
                        }
                    }
                }
            } catch (e: IOException) {
                lastError = e
                if (attempt == 2) throw e
                delay(700L * (attempt + 1))
            }
        }
        throw lastError ?: IOException("Не удалось загрузить модели.")
    }
    suspend fun sendMessage(
        model: String,
        prompt: String,
        onDelta: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        require(model.isNotBlank()) { "Выбери модель." }
        require(prompt.isNotBlank()) { "Напиши сообщение." }
        val token = auth.getValidAccessToken()
        val payload = JSONObject()
            .put("model", model)
            .put("input", JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put("content", prompt)
            ))
            .put("store", false)
            .put("stream", true)

        val request = Request.Builder()
            .url("https://api.openai.com/v1/responses")
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw apiError(response.code, response.body?.string().orEmpty())
            }
            val source = response.body?.source() ?: error("Пустой ответ сервера")
            val fullText = StringBuilder()
            var eventType = ""
            var completed = false
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (line.startsWith("event:")) {
                    eventType = line.removePrefix("event:").trim()
                } else if (line.startsWith("data:")) {
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") continue
                    val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val type = event.optString("type", eventType)
                    when (type) {
                        "response.output_text.delta" -> {
                            val delta = event.optString("delta")
                            if (delta.isNotEmpty()) {
                                fullText.append(delta)
                                withContext(Dispatchers.Main) { onDelta(delta) }
                            }
                        }
                        "response.failed", "response.incomplete", "error" -> {
                            val error = event.optJSONObject("response")?.optJSONObject("error")
                                ?: event.optJSONObject("error")
                            throw IllegalStateException(
                                error?.optString("message")
                                    ?: error?.optString("code")
                                    ?: "Ответ не завершился успешно."
                            )
                        }
                        "response.completed" -> completed = true
                    }
                } else if (line.isBlank()) {
                    eventType = ""
                }
            }
            if (!completed) error("Поток оборвался до события response.completed.")
            fullText.toString()
        }
    }

    private fun apiError(code: Int, raw: String): Exception {
        val message = runCatching {
            JSONObject(raw).optJSONObject("error")?.optString("message")
        }.getOrNull()
        return IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Ошибка OpenAI API ($code).")
    }
}
