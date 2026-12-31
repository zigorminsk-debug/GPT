package app.gptmobile

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Mic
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

class MainActivity : ComponentActivity() {
    private val auth by lazy { ChatGPTAuth(applicationContext) }
    private var account by mutableStateOf<ChatGPTAuth.Account?>(null)
    private var signingIn by mutableStateOf(false)
    private var authMessage by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        account = runCatching { auth.currentAccount() }.getOrNull()
        setContent { GPTMobileApp(
            account = account,
            signingIn = signingIn,
            authMessage = authMessage,
            onSignIn = ::startSignIn,
            onSignOut = {
                auth.signOut()
                account = null
                authMessage = "Аккаунт отключён на этом устройстве."
            }
        ) }
    }

    private fun startSignIn() {
        if (signingIn) return
        signingIn = true
        authMessage = "Открой системный браузер и подтверди доступ."
        lifecycleScope.launch {
            try {
                account = auth.signIn { url ->
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
                authMessage = "ChatGPT подключён. Следующий этап — отправка сообщений."
            } catch (e: Exception) {
                authMessage = e.message ?: "Не удалось выполнить вход."
            } finally {
                signingIn = false
            }
        }
    }
}

@Composable
private fun GPTMobileApp(
    account: ChatGPTAuth.Account?,
    signingIn: Boolean,
    authMessage: String?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    MaterialTheme(colorScheme = darkColorScheme(
        background = Color(0xFF101214),
        surface = Color(0xFF1A1D20),
        primary = Color(0xFF9CCDBB)
    )) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ChatHome(account, signingIn, authMessage, onSignIn, onSignOut)
        }
    }
}

@Composable
private fun ChatHome(
    account: ChatGPTAuth.Account?,
    signingIn: Boolean,
    authMessage: String?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    var prompt by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("GPT Mobile", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text("Независимый клиент для Android", color = Color(0xFF9AA3A8), style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { prompt = "" }) {
                Icon(Icons.Outlined.Add, contentDescription = "Новый чат")
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2522)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (account == null) "Подключи свой ChatGPT" else "ChatGPT подключён",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    account?.email ?: "Вход выполняется через системный браузер OpenAI. Приложение запросит отдельное разрешение на использование доступного лимита ChatGPT.",
                    color = Color(0xFFD0D8D4), style = MaterialTheme.typography.bodyMedium
                )
                if (account == null) {
                    Button(onClick = onSignIn, enabled = !signingIn) {
                        Text(if (signingIn) "Ожидаю подтверждения…" else "Продолжить с ChatGPT")
                    }
                } else {
                    OutlinedButton(onClick = onSignOut) { Text("Отключить аккаунт") }
                }
                authMessage?.let {
                    Text(it, color = Color(0xFFB7DDCA), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(58.dp).background(Color(0xFF24342E), CircleShape), contentAlignment = Alignment.Center) {
                    Text("✳", color = Color(0xFFB7DDCA), style = MaterialTheme.typography.headlineMedium)
                }
                Text("Чем могу помочь?", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (account == null) "Сначала подключи аккаунт ChatGPT." else "Подключение готово. Отправка сообщений появится следующим этапом.",
                    color = Color(0xFF9AA3A8)
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = { }) { Icon(Icons.Outlined.AttachFile, contentDescription = "Прикрепить файл") }
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                modifier = Modifier.weight(1f), placeholder = { Text("Напиши сообщение…") },
                maxLines = 4, shape = RoundedCornerShape(24.dp), enabled = account != null
            )
            IconButton(onClick = { }) { Icon(Icons.Outlined.Mic, contentDescription = "Голос") }
            IconButton(onClick = { }, enabled = false) { Icon(Icons.Outlined.Send, contentDescription = "Отправить") }
        }
        Text(
            "Независимый проект. Не является официальным приложением OpenAI.",
            Modifier.align(Alignment.CenterHorizontally),
            color = Color(0xFF737D82), style = MaterialTheme.typography.labelSmall
        )
    }
}
