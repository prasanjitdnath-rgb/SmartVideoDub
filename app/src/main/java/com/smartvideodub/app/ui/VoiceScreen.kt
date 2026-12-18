package com.smartvideodub.app.ui

import android.content.Intent
import android.provider.Settings
import android.speech.tts.TextToSpeech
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
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartvideodub.app.DubViewModel
import com.smartvideodub.app.UiState
import com.smartvideodub.app.data.Emotion
import com.smartvideodub.app.data.GEMINI_AUTO_FEMALE
import com.smartvideodub.app.data.GEMINI_AUTO_MALE
import com.smartvideodub.app.data.GEMINI_VOICES
import com.smartvideodub.app.data.OPENAI_AUTO_FEMALE
import com.smartvideodub.app.data.OPENAI_AUTO_MALE
import com.smartvideodub.app.data.OPENAI_VOICES
import com.smartvideodub.app.data.VoiceEngine
import com.smartvideodub.app.data.VoicePick
import com.smartvideodub.app.data.langName

/** Everything about the dubbing voice in one place: engine, who speaks, emotion, a live test and the online accounts. */
@Composable
fun VoiceScreen(ui: UiState, vm: DubViewModel) {
    val s = ui.settings
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var testEmotion by remember { mutableStateOf(Emotion.HAPPY) }
    LaunchedEffect(s.voice, s.tgtLang) { vm.loadVoices() }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        ScreenHeader("Voice settings", onBack = { vm.back() })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ui.error?.let { Banner(it, true) { vm.dismissError() } }
            ui.notice?.let { Banner(it, false) { vm.dismissNotice() } }

            Panel {
                Text("Voice engine", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Online voices sound the most human and follow emotions best. Offline voices need no internet.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
                Spacer(Modifier.height(6.dp))
                VoiceEngine.values().forEach { e ->
                    Choice(e.label, e.online, s.voice == e) { vm.editSettings { it.copy(voice = e) }; vm.loadVoices() }
                }
                if (s.voice == VoiceEngine.SYSTEM) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Install system voices", Icons.Rounded.Language) {
                        val ok = runCatching { ctx.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }.isSuccess
                        if (!ok) runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                    }
                }
            }

            Panel {
                Text("Who speaks", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                if (s.voice == VoiceEngine.SYSTEM) {
                    Text(
                        "Offline voices come from the text-to-speech engine on your phone. Pick one for ${langName(s.tgtLang)}. Matching a male or female speaker needs an online voice.",
                        style = MaterialTheme.typography.bodySmall, color = muted
                    )
                    Spacer(Modifier.height(8.dp))
                    if (ui.voices.isEmpty()) {
                        Text("No voice found for this language. Install one with the button above.", style = MaterialTheme.typography.bodySmall, color = Pal.Warn)
                    } else {
                        VoicePicker(s.sysVoiceName, ui) { name -> vm.editSettings { it.copy(sysVoiceName = name) } }
                    }
                } else {
                    VoicePick.values().forEach { p -> Choice(p.label, null, s.voicePick == p) { vm.editSettings { it.copy(voicePick = p) } } }
                    Text(s.voicePick.hint, Modifier.padding(start = 4.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall, color = muted)
                    val gem = s.voice == VoiceEngine.GEMINI
                    Text(
                        "Default voices: " + if (gem) "$GEMINI_AUTO_FEMALE (female), $GEMINI_AUTO_MALE (male)" else "$OPENAI_AUTO_FEMALE (female), $OPENAI_AUTO_MALE (male)",
                        Modifier.padding(start = 4.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall, color = muted
                    )
                    ui.speakerInfo?.let {
                        Text(
                            "$it. Auto uses this for the voice.", Modifier.padding(start = 4.dp, top = 6.dp),
                            style = MaterialTheme.typography.bodySmall, color = Pal.Dub
                        )
                    }
                    if (s.voicePick == VoicePick.CUSTOM) {
                        Spacer(Modifier.height(8.dp))
                        if (gem) {
                            GEMINI_VOICES.forEach { v ->
                                VoiceRow(v.name, v.style + ", " + if (v.female) "female" else "male", s.geminiVoice == v.name) {
                                    vm.editSettings { it.copy(geminiVoice = v.name) }
                                }
                            }
                        } else {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OPENAI_VOICES.forEach { n ->
                                    FilterChip(s.openAiTtsVoice == n, { vm.editSettings { it.copy(openAiTtsVoice = n) } }, { Text(n) })
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Field("Voice name", s.openAiTtsVoice) { v -> vm.editSettings { it.copy(openAiTtsVoice = v.trim()) } }
                        }
                    }
                }
            }

            Panel {
                Text("Emotion", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Auto listens to the real speaker on every line (pitch, loudness and pace) and gives the dub the same feeling. Or lock one emotion for the whole video. You can still change any single line in the editor.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
                Spacer(Modifier.height(6.dp))
                Emotion.values().forEach { e -> Choice(e.label, null, s.emotion == e) { vm.editSettings { it.copy(emotion = e) } } }
                Spacer(Modifier.height(4.dp))
                SwitchRow("Match the loudness of each original line", s.matchLoudness) { on -> vm.editSettings { it.copy(matchLoudness = on) } }
                Text(
                    "Gemini voices and gpt-4o voices act the emotion. Offline voices can only change pitch and pace, so the effect is lighter.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
            }

            Panel {
                Text("Try the voice", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Plays a short ${langName(s.tgtLang)} sample with the voice above.",
                    style = MaterialTheme.typography.bodySmall, color = muted
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Emotion.values().filter { !it.isAuto }.forEach { e ->
                        FilterChip(testEmotion == e, { testEmotion = e }, { Text(e.label) })
                    }
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    if (ui.busy) ui.stage.ifBlank { "Working" } else "Play sample", Icons.Rounded.PlayArrow,
                    Modifier.fillMaxWidth(), enabled = !ui.busy
                ) { vm.testVoice(testEmotion) }
            }

            if (s.voice == VoiceEngine.GEMINI) {
                Panel {
                    Text("Gemini account", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Free tier from Google AI Studio. It is rate limited, so long videos take longer.",
                        style = MaterialTheme.typography.bodySmall, color = muted
                    )
                    Spacer(Modifier.height(10.dp))
                    Field("Gemini API key", s.geminiKey, secret = true) { v -> vm.editSettings { it.copy(geminiKey = v.trim()) } }
                    Field("Voice model", s.geminiTtsModel, hint = "If a model is reported as not found, use a current one from Google.") { v ->
                        vm.editSettings { it.copy(geminiTtsModel = v.trim()) }
                    }
                    Row { TextButton({ uri.openUri("https://aistudio.google.com/apikey") }) { Text("Get a free Gemini key") } }
                }
            }
            if (s.voice == VoiceEngine.OPENAI) {
                Panel {
                    Text("OpenAI-compatible voice", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Uses the endpoint and API key from Settings. Emotions need a gpt-4o based voice model such as gpt-4o-mini-tts.",
                        style = MaterialTheme.typography.bodySmall, color = muted
                    )
                    Spacer(Modifier.height(10.dp))
                    Field("Voice model", s.openAiTtsModel) { v -> vm.editSettings { it.copy(openAiTtsModel = v.trim()) } }
                }
            }

            if (ui.segments.isNotEmpty()) {
                Panel {
                    Text("Current dub", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Apply the engine, voice, emotion and loudness settings to the ${ui.segments.size} lines you are editing. This re-voices every line and replaces emotions you set by hand.",
                        style = MaterialTheme.typography.bodySmall, color = muted
                    )
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("Apply to all lines", Icons.Rounded.Refresh, Modifier.fillMaxWidth(), enabled = !ui.busy) { vm.reapplyVoice() }
                }
            }
        }
    }
}

@Composable
private fun VoiceRow(name: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected, onClick = null)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
