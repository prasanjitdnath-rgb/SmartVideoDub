package com.smartvideodub.app.ui

import android.content.Intent
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.smartvideodub.app.DubViewModel
import com.smartvideodub.app.UiState
import com.smartvideodub.app.ai.MlKitModels
import com.smartvideodub.app.ai.VOSK_MODELS
import com.smartvideodub.app.data.LANGUAGES

@Composable
fun ModelsScreen(ui: UiState, vm: DubViewModel) {
    val ctx = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ScreenHeader("Offline models", onBack = { vm.back() })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (ui.error != null) Banner(ui.error, true) { vm.dismissError() }

            Panel {
                Text("Speech recognition", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Download one model for each language you want to transcribe offline. After that no internet is needed.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
                Spacer(Modifier.height(6.dp))
                VOSK_MODELS.forEach { m ->
                    ModelRow(
                        m.label, "${m.sizeMb} MB", m.id in ui.voskInstalled, ui.voskProgress[m.id], false,
                        onGet = { vm.downloadVosk(m) }, onDelete = { vm.deleteVosk(m) }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("No model for your language? Use the Whisper API in Settings.", style = MaterialTheme.typography.bodySmall, color = muted)
            }

            Panel {
                Text("Translation packs", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Google ML Kit translates on the phone. A pack downloads automatically the first time you need it, or you can fetch it now (about 30 MB each).",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
                Spacer(Modifier.height(6.dp))
                LANGUAGES.filter { MlKitModels.supported(it.code) }.forEach { l ->
                    ModelRow(
                        l.name, if (l.code == "en") "Built in" else "About 30 MB", l.code == "en" || l.code in ui.mlkitInstalled, null,
                        l.code in ui.mlkitBusy, onGet = { vm.downloadMl(l.code) }, onDelete = { vm.deleteMl(l.code) }
                    )
                }
            }

            Panel {
                Text("System voices", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Offline dubbing voices come from the text-to-speech engine on your phone. Install the voice data for your dub language there.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Open voice settings", Icons.Rounded.Language) {
                    val ok = runCatching { ctx.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }.isSuccess
                    if (!ok) runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(
    title: String, subtitle: String, installed: Boolean, progress: Float?, busy: Boolean,
    onGet: () -> Unit, onDelete: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            progress != null -> Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = Pal.Dub)
            busy -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            installed -> {
                Tag("Ready", Pal.Dub)
                if (subtitle != "Built in") IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, "Delete") }
            }
            else -> TextButton(onGet) { Text("Download") }
        }
    }
}
