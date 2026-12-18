package com.smartvideodub.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.smartvideodub.app.UiState

@Composable
fun HomeScreen(ui: UiState, onPick: () -> Unit, onContinue: () -> Unit, onSettings: () -> Unit, onModels: () -> Unit, onVoice: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogo(56.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Smart Video Dub", style = MaterialTheme.typography.titleLarge)
                Text("Dub any video and keep every line on the original timing.", style = MaterialTheme.typography.bodyMedium, color = muted)
            }
        }

        Panel {
            Text("Dub a video", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Pick a video. The app transcribes the speech, translates it, speaks it in a new voice and places each line at the exact moment the original line starts. The original sound stays underneath.",
                style = MaterialTheme.typography.bodyMedium, color = muted
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Choose a video", Icons.Rounded.VideoLibrary, Modifier.fillMaxWidth(), onClick = onPick)
        }

        if (ui.videoUri != null) {
            Panel(onClick = onContinue) {
                Text("Continue editing", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (ui.segments.isEmpty()) ui.videoName else "${ui.videoName}, ${ui.segments.size} dub lines",
                    style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1
                )
            }
        }

        Panel {
            Text("Your pipeline", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            EngineRow("Hear", ui.settings.asr.label, ui.settings.asr.online, onClick = onSettings)
            EngineRow("Translate", ui.settings.translate.label, ui.settings.translate.online, onClick = onSettings)
            EngineRow("Speak", ui.settings.voice.label, ui.settings.voice.online, onClick = onVoice)
        }

        SecondaryButton("Voice settings", Icons.Rounded.RecordVoiceOver, Modifier.fillMaxWidth(), onClick = onVoice)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Offline models", Icons.Rounded.CloudDownload, Modifier.weight(1f), onClick = onModels)
            SecondaryButton("Settings", Icons.Rounded.Settings, Modifier.weight(1f), onClick = onSettings)
        }

        Text(
            "Online engines receive only the speech audio or the text of each line, never the video file.",
            style = MaterialTheme.typography.bodySmall, color = muted
        )
    }
}

@Composable
fun EngineRow(role: String, name: String, online: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val m = if (onClick != null) modifier.fillMaxWidth().clickable(onClick = onClick) else modifier.fillMaxWidth()
    Row(m.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(role, Modifier.width(78.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(name, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        OnlineTag(online)
    }
}
