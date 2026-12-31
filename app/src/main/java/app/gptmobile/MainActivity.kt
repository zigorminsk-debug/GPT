package app.gptmobile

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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GPTMobileApp() }
    }
}

@Composable
private fun GPTMobileApp() {
    MaterialTheme(colorScheme = darkColorScheme(
        background = Color(0xFF101214),
        surface = Color(0xFF1A1D20),
        primary = Color(0xFF9CCDBB)
    )) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ChatHome()
        }
    }
}

@Composable
private fun ChatHome() {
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
                Text("Подключи свой ChatGPT", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                Text(
                    "Вход будет проходить через системный браузер OpenAI. Приложение отдельно запросит разрешение на использование доступного лимита ChatGPT.",
                    color = Color(0xFFD0D8D4), style = MaterialTheme.typography.bodyMedium
                )
                Button(onClick = { }) { Text("Войти через ChatGPT") }
                Text("Авторизация ещё не подключена в этой сборке.", color = Color(0xFFE7C58A), style = MaterialTheme.typography.labelSmall)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(58.dp).background(Color(0xFF24342E), CircleShape), contentAlignment = Alignment.Center) {
                    Text("✳", color = Color(0xFFB7DDCA), style = MaterialTheme.typography.headlineMedium)
                }
                Text("Чем могу помочь?", style = MaterialTheme.typography.headlineSmall)
                Text("После подключения аккаунта здесь появятся диалоги.", color = Color(0xFF9AA3A8))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = { }) { Icon(Icons.Outlined.AttachFile, contentDescription = "Прикрепить файл") }
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                modifier = Modifier.weight(1f), placeholder = { Text("Напиши сообщение…") },
                maxLines = 4, shape = RoundedCornerShape(24.dp)
            )
            IconButton(onClick = { }) { Icon(Icons.Outlined.Mic, contentDescription = "Голос") }
            IconButton(onClick = { }) { Icon(Icons.Outlined.Send, contentDescription = "Отправить") }
        }
        Text(
            "Независимый проект. Не является официальным приложением OpenAI.",
            Modifier.align(Alignment.CenterHorizontally),
            color = Color(0xFF737D82), style = MaterialTheme.typography.labelSmall
        )
    }
}
