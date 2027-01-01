package app.gptmobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

private data class ChatMessage(val id: Long, val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity() {
    private val auth by lazy { ChatGPTAuth(applicationContext) }
    private val api by lazy { ChatGPTApi(auth) }
    private val uiPrefs by lazy { getSharedPreferences("gpt_mobile_ui", MODE_PRIVATE) }
    private var account by mutableStateOf<ChatGPTAuth.Account?>(null)
    private var signingIn by mutableStateOf(false)
    private var sending by mutableStateOf(false)
    private var status by mutableStateOf<String?>(null)
    private var models by mutableStateOf<List<GPTModel>>(emptyList())
    private var selectedModel by mutableStateOf("")
    private var messages by mutableStateOf(listOf<ChatMessage>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        account = runCatching { auth.currentAccount() }.getOrNull()
        val launchedByAuthReturn = isAuthCompleteIntent(intent)
        if (launchedByAuthReturn) clearPendingSignIn()
        setContent {
            GPTMobileApp(
                account = account,
                signingIn = signingIn,
                sending = sending,
                status = status,
                models = models,
                selectedModel = selectedModel,
                messages = messages,
                onSignIn = ::startSignIn,
                onSignOut = ::startSignOut,
                onRefreshModels = ::loadModels,
                onSelectModel = { selectedModel = it },
                onSend = ::sendMessage,
                onNewChat = { messages = emptyList() }
            )
        }
        when {
            account != null -> Unit
            launchedByAuthReturn ->
                status = "Вход не завершился. Нажмите «Продолжить с ChatGPT» ещё раз."
            pendingSignInAgeMs() < SIGNIN_PENDING_TTL_MS ->
                status = "Вход уже открыт в браузере. Завершите его там."
        }
        if (account != null) loadModels()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isAuthCompleteIntent(intent)) {
            // Возврат из OAuth: браузер уже закрылся, забираем управление обратно.
            clearPendingSignIn()
            signingIn = false
            status = "Вход завершён, сохраняю сессию…"
        }
    }

    private fun isAuthCompleteIntent(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_VIEW &&
            intent.data?.scheme == "gptmobile" &&
            intent.data?.host == "auth-complete"

    private fun pendingSignInAgeMs(): Long {
        val since = uiPrefs.getLong(SIGNIN_PENDING_SINCE, 0L)
        return if (since == 0L) Long.MAX_VALUE else System.currentTimeMillis() - since
    }

    private fun beginPendingSignIn() {
        uiPrefs.edit().putLong(SIGNIN_PENDING_SINCE, System.currentTimeMillis()).apply()
    }

    private fun clearPendingSignIn() {
        uiPrefs.edit().remove(SIGNIN_PENDING_SINCE).apply()
    }

    private fun startSignIn() {
        if (signingIn) return
        if (pendingSignInAgeMs() < SIGNIN_PENDING_TTL_MS) {
            status = "Вход уже открыт в браузере. Завершите его там."
            return
        }
        signingIn = true
        beginPendingSignIn()
        status = "Открой системный браузер и подтверди доступ к ChatGPT."
        lifecycleScope.launch {
            try {
                account = auth.signIn { url ->
                    val tab = CustomTabsIntent.Builder()
                        .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
                        .setUrlBarHidingEnabled(true)
                        .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
                        .build()
                    tab.launchUrl(this@MainActivity, Uri.parse(url))
                }
                status = "Аккаунт подключён. Загружаю доступные модели…"
                loadModels()
            } catch (e: java.net.SocketTimeoutException) {
                status = "Время ожидания входа истекло. Попробуйте ещё раз — экран согласия можно открыть заново."
            } catch (e: Exception) {
                status = e.message ?: "Не удалось выполнить вход."
            } finally {
                signingIn = false
                clearPendingSignIn()
            }
        }
    }

    private fun startSignOut() {
        clearPendingSignIn()
        lifecycleScope.launch {
            val remoteRevoked = runCatching { auth.signOut() }.getOrDefault(false)
            account = null
            models = emptyList()
            selectedModel = ""
            messages = emptyList()
            status = if (remoteRevoked) "Сессия ChatGPT отключена." else
                "Токены удалены с телефона. Удалённое отключение не подтверждено; при необходимости отключи GPT Mobile в настройках ChatGPT."
        }
    }

    private fun loadModels() {
        if (account == null) return
        lifecycleScope.launch {
            try {
                models = api.listModels()
                if (selectedModel.isBlank() || models.none { it.slug == selectedModel }) {
                    selectedModel = models.firstOrNull()?.slug.orEmpty()
                }
                status = if (models.isEmpty()) "Для этого подключения модели не доступны." else
                    "Подключено: ${account?.email}. Модели загружены."
            } catch (e: Exception) {
                status = e.message ?: "Не удалось загрузить модели."
            }
        }
    }

    private fun sendMessage(prompt: String) {
        if (sending || account == null || selectedModel.isBlank() || prompt.isBlank()) return
        sending = true
        val userId = System.nanoTime()
        val assistantId = userId + 1
        messages = messages + ChatMessage(userId, prompt, true) + ChatMessage(assistantId, "", false)
        lifecycleScope.launch {
            try {
                api.sendMessage(selectedModel, prompt) { delta ->
                    val last = messages.lastOrNull()
                    if (last?.id == assistantId) {
                        messages = messages.dropLast(1) + last.copy(text = last.text + delta)
                    }
                }
                if (messages.lastOrNull()?.id == assistantId && messages.last().text.isBlank()) {
                    messages = messages.dropLast(1) + messages.last().copy(text = "Пустой ответ.")
                }
            } catch (e: Exception) {
                val last = messages.lastOrNull()
                if (last?.id == assistantId) {
                    messages = messages.dropLast(1) + last.copy(
                        text = if (last.text.isBlank()) "Ошибка: ${e.message}" else last.text + "\n\n[Поток прерван: ${e.message}]"
                    )
                }
                status = e.message
            } finally {
                sending = false
            }
        }
    }

    private companion object {
        const val SIGNIN_PENDING_SINCE = "signin_pending_since"
        const val SIGNIN_PENDING_TTL_MS = 15 * 60 * 1000L
    }
}

@Composable
private fun GPTMobileApp(
    account: ChatGPTAuth.Account?,
    signingIn: Boolean,
    sending: Boolean,
    status: String?,
    models: List<GPTModel>,
    selectedModel: String,
    messages: List<ChatMessage>,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onRefreshModels: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSend: (String) -> Unit,
    onNewChat: () -> Unit
) {
    MaterialTheme(colorScheme = darkColorScheme(
        background = Color(0xFF101214),
        surface = Color(0xFF1A1D20),
        primary = Color(0xFF9CCDBB)
    )) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ChatHome(
                account, signingIn, sending, status, models, selectedModel, messages,
                onSignIn, onSignOut, onRefreshModels, onSelectModel, onSend, onNewChat
            )
        }
    }
}

@Composable
private fun ChatHome(
    account: ChatGPTAuth.Account?,
    signingIn: Boolean,
    sending: Boolean,
    status: String?,
    models: List<GPTModel>,
    selectedModel: String,
    messages: List<ChatMessage>,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onRefreshModels: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSend: (String) -> Unit,
    onNewChat: () -> Unit
) {
    var prompt by remember { mutableStateOf("") }
    var modelMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("GPT Mobile", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text("Независимый клиент для Android", color = Color(0xFF9AA3A8), style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onNewChat) { Icon(Icons.Outlined.Add, contentDescription = "Новый чат") }
        }

        if (account == null) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2522))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Подключи свой ChatGPT", style = MaterialTheme.typography.titleLarge)
                    Text("Вход откроется в системном браузере OpenAI. Разрешение на использование плана ChatGPT запрашивается отдельно.")
                    Button(onClick = onSignIn, enabled = !signingIn) {
                        Text(if (signingIn) "Ожидаю подтверждения…" else "Продолжить с ChatGPT")
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(account.email, style = MaterialTheme.typography.bodyMedium)
                    Text("Используется разрешённый лимит ChatGPT", color = Color(0xFF9CCDBB), style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = onSignOut) { Text("Выйти") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    OutlinedButton(onClick = { modelMenu = true }, enabled = models.isNotEmpty()) {
                        Text(models.firstOrNull { it.slug == selectedModel }?.name ?: "Выбрать модель")
                    }
                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                        models.forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model.name) },
                                onClick = { onSelectModel(model.slug); modelMenu = false }
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onRefreshModels) { Text("Обновить модели") }
            }
        }

        if (status != null) {
            Text(status, color = Color(0xFF9AA3A8), style = MaterialTheme.typography.labelSmall)
        }

        if (messages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(58.dp).background(Color(0xFF24342E), CircleShape), contentAlignment = Alignment.Center) {
                        Text("✳", color = Color(0xFFB7DDCA), style = MaterialTheme.typography.headlineMedium)
                    }
                    Text("Чем могу помочь?", style = MaterialTheme.typography.headlineSmall)
                    Text(if (account == null) "Сначала подключи аккаунт ChatGPT." else "Напиши сообщение, чтобы начать диалог.", color = Color(0xFF9AA3A8))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (message.fromUser) Color(0xFF263B33) else Color(0xFF1A1D20),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.widthIn(max = 320.dp)
                        ) {
                            Text(
                                message.text.ifBlank { if (sending) "…" else "" },
                                Modifier.padding(14.dp),
                                color = Color(0xFFE6ECE9)
                            )
                        }
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Напиши сообщение…") },
                maxLines = 5,
                shape = RoundedCornerShape(24.dp),
                enabled = account != null && models.isNotEmpty() && !sending
            )
            IconButton(
                onClick = {
                    val text = prompt.trim()
                    prompt = ""
                    onSend(text)
                },
                enabled = account != null && models.isNotEmpty() && !sending && prompt.isNotBlank()
            ) {
                Icon(Icons.Outlined.Send, contentDescription = "Отправить")
            }
        }
        Text(
            "Независимый проект. Не является официальным приложением OpenAI.",
            Modifier.align(Alignment.CenterHorizontally),
            color = Color(0xFF737D82), style = MaterialTheme.typography.labelSmall
        )
    }
}
