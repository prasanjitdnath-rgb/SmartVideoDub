package com.smartvideodub.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartvideodub.app.DubViewModel
import com.smartvideodub.app.Screen
import com.smartvideodub.app.UiState
import com.smartvideodub.app.data.Emotion
import com.smartvideodub.app.data.Fit
import com.smartvideodub.app.data.LANGUAGES
import com.smartvideodub.app.data.Language
import com.smartvideodub.app.data.Segment
import com.smartvideodub.app.data.VoiceEngine
import com.smartvideodub.app.data.langName
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun EditorScreen(ui: UiState, vm: DubViewModel) {
    val player = rememberInPagePlayer(ui.videoUri, ui.videoName, autoPlay = false)
    var pos by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            pos = player?.position() ?: 0L
            playing = player?.isPlaying == true
            delay(60)
        }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    val s = ui.settings
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val squeezed = ui.segments.count { it.fit == Fit.FAST || it.fit == Fit.TRIMMED }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenHeader(ui.videoName, onBack = { vm.back() }) {
            IconButton({ vm.go(Screen.SETTINGS) }) { Icon(Icons.Rounded.Tune, "Settings") }
        }
        PlayerSlot(player, Modifier.fillMaxWidth().height(210.dp))
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (ui.error != null || ui.notice != null) item(key = "banners") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.error?.let { Banner(it, true) { vm.dismissError() } }
                    ui.notice?.let { Banner(it, false) { vm.dismissNotice() } }
                }
            }

            item(key = "setup") {
                Panel {
                    Text("Languages", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        LangPicker("Spoken in the video", s.srcLang, listOf(Language("auto", "Auto-detect")) + LANGUAGES, !ui.busy, Modifier.weight(1f)) { vm.setLang(true, it) }
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(horizontal = 8.dp, vertical = 10.dp), tint = muted)
                        LangPicker("Dub in", s.tgtLang, LANGUAGES, !ui.busy, Modifier.weight(1f)) { vm.setLang(false, it) }
                    }
                    if (s.voice == VoiceEngine.SYSTEM && ui.voices.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        VoicePicker(s.sysVoiceName, ui) { name -> vm.editSettings { it.copy(sysVoiceName = name) } }
                    }
                    Spacer(Modifier.height(10.dp))
                    EngineRow("Hear", s.asr.label, s.asr.online)
                    EngineRow("Translate", s.translate.label, s.translate.online)
                    EngineRow("Speak", s.voice.label, s.voice.online)
                    ui.speakerInfo?.let {
                        Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Pal.Dub)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton({ vm.go(Screen.VOICE) }) { Text("Voice settings") }
                        TextButton({ vm.go(Screen.SETTINGS) }) { Text("Change engines") }
                    }
                    PrimaryButton(
                        if (ui.segments.isEmpty()) "Start AI dubbing" else "Dub again from scratch",
                        Icons.Rounded.AutoAwesome, Modifier.fillMaxWidth(), enabled = !ui.busy
                    ) { player?.pause(); vm.stopPreview(); vm.startDubbing() }
                }
            }

            if (ui.busy) item(key = "progress") { ProgressPanel(ui.stage, ui.progress) { vm.cancel() } }

            if (ui.segments.isEmpty() && !ui.busy) item(key = "empty") {
                Text(
                    "Dub lines will appear here after AI dubbing. Each one can be edited, nudged in time and re-voiced.",
                    style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (ui.segments.isNotEmpty()) {
                item(key = "timeline") {
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Timeline", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            IconButton({ zoom = (zoom / 1.5f).coerceAtLeast(0.25f) }) { Icon(Icons.Rounded.ZoomOut, "Zoom out") }
                            IconButton({ zoom = (zoom * 1.5f).coerceAtMost(8f) }) { Icon(Icons.Rounded.ZoomIn, "Zoom in") }
                        }
                        Spacer(Modifier.height(6.dp))
                        Timeline(ui.waveform, ui.segments, ui.durationMs, pos, playing, ui.selectedId, zoom, onSeek = { player?.seekTo(it) }, onSelect = { id ->
                            vm.select(id)
                            ui.segments.firstOrNull { it.id == id }?.let { player?.seekTo(it.startMs) }
                        })
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Legend(Pal.Original, "Original")
                            Legend(Pal.Dub, "Dub fits")
                            Legend(Pal.Warn, "Sped up")
                            Legend(Pal.Alert, "Cut short")
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Each dub clip starts at the same time as its original line. The outline is the original slot.",
                            style = MaterialTheme.typography.bodySmall, color = muted
                        )
                        TextButton({ vm.addSegment(pos) }) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add a line at the playhead")
                        }
                    }
                }

                item(key = "mix") {
                    Panel {
                        Text("Mix", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        SliderRow("Original audio", s.originalVolume, 0f..1f) { v -> vm.editSettings { it.copy(originalVolume = v) } }
                        SliderRow("Dubbed voice", s.dubVolume, 0.2f..1.5f) { v -> vm.editSettings { it.copy(dubVolume = v) } }
                        SwitchRow("Lower the original while the dub speaks", s.ducking) { on -> vm.editSettings { it.copy(ducking = on) } }
                        SwitchRow("Stretch short lines to fill their slot", s.exactFill) { on -> vm.setExactFill(on) }
                        if (squeezed > 0) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "$squeezed lines were sped up or cut to fit their slot. Shorter wording sounds more natural.",
                                style = MaterialTheme.typography.bodySmall, color = Pal.Warn
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        PrimaryButton("Export dubbed video", Icons.Rounded.Movie, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                            player?.pause(); vm.stopPreview(); vm.export()
                        }
                    }
                }

                item(key = "seg_title") {
                    Text("Dub lines (${ui.segments.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                }
                itemsIndexed(ui.segments, key = { _, sg -> sg.id }) { i, sg ->
                    val selected = ui.selectedId == sg.id
                    SegmentCard(
                        index = i + 1, seg = sg, selected = selected, busy = ui.busy,
                        onSelect = { vm.select(if (selected) null else sg.id); player?.seekTo(sg.startMs) },
                        onText = { vm.editText(sg.id, it) },
                        onNudge = { a, b -> vm.nudge(sg.id, a, b) },
                        onPreview = { player?.pause(); vm.previewDub(sg.id) },
                        onRegen = { vm.regenerate(sg.id) },
                        onEmotion = { vm.setSegEmotion(sg.id, it) },
                        onDelete = { vm.deleteSegment(sg.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LangPicker(label: String, value: String, options: List<Language>, enabled: Boolean, modifier: Modifier, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Box {
            OutlinedButton(
                { open = true }, Modifier.fillMaxWidth(), enabled = enabled, shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), contentPadding = PaddingValues(start = 12.dp, end = 4.dp)
            ) {
                Text(langName(value), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                options.forEach { l -> DropdownMenuItem(text = { Text(l.name) }, onClick = { onSelect(l.code); open = false }) }
            }
        }
    }
}

@Composable
internal fun VoicePicker(current: String, ui: UiState, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text("Voice", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Box {
            OutlinedButton(
                { open = true }, Modifier.fillMaxWidth(), enabled = !ui.busy, shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), contentPadding = PaddingValues(start = 12.dp, end = 4.dp)
            ) {
                Text(ui.voices.firstOrNull { it.name == current }?.label ?: "Default voice", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem(text = { Text("Default voice") }, onClick = { onSelect(""); open = false })
                ui.voices.forEach { v -> DropdownMenuItem(text = { Text(v.label) }, onClick = { onSelect(v.name); open = false }) }
            }
        }
    }
}

@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value, onChange, valueRange = range)
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}

@Composable
private fun FitTag(seg: Segment) {
    val speed = String.format(Locale.US, "%.1f", seg.speed)
    when (seg.fit) {
        Fit.OK -> Tag(if (seg.speed > 1.02f || seg.speed < 0.98f) "$speed× fits" else "Fits", Pal.Dub)
        Fit.FAST -> Tag("$speed× faster", Pal.Warn)
        Fit.TRIMMED -> Tag("Cut short", Pal.Alert)
        Fit.EMPTY -> Tag("No voice yet", Pal.Muted)
    }
}

@Composable
private fun SegmentCard(
    index: Int, seg: Segment, selected: Boolean, busy: Boolean,
    onSelect: () -> Unit, onText: (String) -> Unit, onNudge: (Long, Long) -> Unit,
    onPreview: () -> Unit, onRegen: () -> Unit, onEmotion: (Emotion) -> Unit, onDelete: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, if (selected) Pal.Dub else MaterialTheme.colorScheme.outline, shape)
            .clickable(onClick = onSelect).padding(14.dp).animateContentSize()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$index", Modifier.width(28.dp), style = MaterialTheme.typography.labelSmall, color = muted)
            Text("${fmtTime(seg.startMs)} to ${fmtTime(seg.endMs)}", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            FitTag(seg)
            IconButton(onPreview, enabled = seg.fit != Fit.EMPTY) { Icon(Icons.Rounded.PlayArrow, "Hear this line") }
        }
        if (seg.srcText.isNotBlank()) {
            Text(seg.srcText, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = if (selected) 6 else 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
        }
        if (selected) {
            OutlinedTextField(
                seg.dubText, onText, Modifier.fillMaxWidth(), label = { Text("Dub text") },
                minLines = 2, maxLines = 6, shape = RoundedCornerShape(12.dp)
            )
            Spacer(Modifier.height(10.dp))
            NudgeRow("Start", { onNudge(-100, 0) }, { onNudge(100, 0) })
            NudgeRow("End", { onNudge(0, -100) }, { onNudge(0, 100) })
            Spacer(Modifier.height(10.dp))
            EmotionPicker(seg.emotion, onEmotion)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("Update voice", Icons.Rounded.Refresh, enabled = !busy, onClick = onRegen)
                TextButton(onDelete) { Text("Delete", color = Pal.Alert) }
            }
        } else {
            Text(seg.dubText.ifBlank { "No dub text yet" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (seg.emotion != Emotion.NEUTRAL) {
                Spacer(Modifier.height(6.dp))
                Tag(seg.emotion.label, Pal.Sky)
            }
        }
        if (seg.dirty && seg.dubText.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text("Text changed. The voice refreshes on export or with Update voice.", style = MaterialTheme.typography.bodySmall, color = Pal.Warn)
        }
    }
}

@Composable
private fun EmotionPicker(current: Emotion, onSelect: (Emotion) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            { open = true }, shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), contentPadding = PaddingValues(start = 14.dp, end = 6.dp)
        ) {
            Text("Emotion: ${current.label}", maxLines = 1)
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            Emotion.values().filter { !it.isAuto }.forEach { e ->
                DropdownMenuItem(text = { Text(e.label) }, onClick = { onSelect(e); open = false })
            }
        }
    }
}

@Composable
private fun NudgeRow(label: String, minus: () -> Unit, plus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, Modifier.width(52.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NudgeButton("-0.1 s", minus)
        Spacer(Modifier.width(8.dp))
        NudgeButton("+0.1 s", plus)
    }
}

@Composable
private fun NudgeButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick, Modifier.height(34.dp), shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    ) { Text(text, style = MaterialTheme.typography.labelSmall) }
}
