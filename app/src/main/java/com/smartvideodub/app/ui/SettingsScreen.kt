package com.smartvideodub.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.smartvideodub.app.DubViewModel
import com.smartvideodub.app.Screen
import com.smartvideodub.app.UiState
import com.smartvideodub.app.data.AppSettings
import com.smartvideodub.app.data.AsrEngine
import com.smartvideodub.app.data.TranslateEngine

private const val GROQ = "https://api.groq.com/openai/v1"
private const val GEMINI_OPENAI = "https://generativelanguage.googleapis.com/v1beta/openai"
private const val OPENAI = "https://api.openai.com/v1"

@Composable
fun SettingsScreen(ui: UiState, vm: DubViewModel) {
    val s = ui.settings
    val uri = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        ScreenHeader("Engines and keys", onBack = { vm.back() })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Panel {
                Text("Hear: speech recognition", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                AsrEngine.values().forEach { e -> Choice(e.label, e.online, s.asr == e) { vm.editSettings { it.copy(asr = e) } } }
                Text(
                    "Vosk needs a downloaded model for the spoken language (Offline models). Languages without a Vosk model, such as Bengali, work with Whisper.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
            }
            Panel {
                Text("Translate", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                TranslateEngine.values().forEach { e -> Choice(e.label, e.online, s.translate == e) { vm.editSettings { it.copy(translate = e) } } }
                Text(
                    "The AI chat model is told how many seconds each line has, so it writes translations that fit the timing.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
            }
            Panel(onClick = { vm.go(Screen.VOICE) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Voice settings", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Engine, male or female voice, emotions and a live voice test.",
                            style = MaterialTheme.typography.bodySmall, color = muted
                        )
                    }
                    OnlineTag(s.voice.online)
                }
            }

            Panel {
                Text("Online AI endpoint", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Used by Whisper, the AI translator and OpenAI-compatible voices (voice options are in Voice settings). Pick a preset, then paste your key.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(s.apiBaseUrl == GROQ, {
                        vm.editSettings { it.copy(apiBaseUrl = GROQ, whisperModel = "whisper-large-v3-turbo", chatModel = "llama-3.3-70b-versatile") }
                    }, { Text("Groq (free tier)") })
                    FilterChip(s.apiBaseUrl == GEMINI_OPENAI, {
                        vm.editSettings { it.copy(apiBaseUrl = GEMINI_OPENAI, whisperModel = "", chatModel = "gemini-3.8-flash") }
                    }, { Text("Gemini (free tier)") })
                    FilterChip(s.apiBaseUrl == OPENAI, {
                        vm.editSettings { it.copy(apiBaseUrl = OPENAI, whisperModel = "whisper-1", chatModel = "gpt-4o-mini", openAiTtsModel = "gpt-4o-mini-tts") }
                    }, { Text("OpenAI") })
                }
                Spacer(Modifier.height(10.dp))
                Field("Base URL", s.apiBaseUrl) { v -> vm.editSettings { it.copy(apiBaseUrl = v.trim()) } }
                Field("API key", s.apiKey, secret = true) { v -> vm.editSettings { it.copy(apiKey = v.trim()) } }
                Field("Whisper model", s.whisperModel, hint = "Not available on the Gemini preset. Use Groq or OpenAI for speech recognition.") { v -> vm.editSettings { it.copy(whisperModel = v.trim()) } }
                Field("Chat model for translation", s.chatModel) { v -> vm.editSettings { it.copy(chatModel = v.trim()) } }
                Row {
                    TextButton({ uri.openUri("https://console.groq.com/keys") }) { Text("Get a free Groq key") }
                }
            }

            Text(
                "Model names change over time. If an online engine reports that a model was not found, replace the name above with a current one from the provider.",
                style = MaterialTheme.typography.bodySmall, color = muted
            )
        }
    }
}

@Composable
internal fun Choice(label: String, online: Boolean?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected, onClick = null)
        Spacer(Modifier.width(10.dp))
        Text(label, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        if (online != null) OnlineTag(online)
    }
}

@Composable
internal fun Field(label: String, value: String, secret: Boolean = false, hint: String? = null, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().padding(bottom = 8.dp), label = { Text(label) }, singleLine = true,
        shape = RoundedCornerShape(12.dp),
        visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = {
            if (secret) IconButton({ show = !show }) {
                Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Show or hide the key")
            }
        },
        supportingText = { if (hint != null) Text(hint) }
    )
}
