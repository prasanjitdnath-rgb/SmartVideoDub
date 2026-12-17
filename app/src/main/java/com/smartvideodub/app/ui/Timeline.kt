package com.smartvideodub.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartvideodub.app.data.Fit
import com.smartvideodub.app.data.Segment
import kotlin.math.floor
import kotlin.math.max

fun fitColor(f: Fit): Color = when (f) {
    Fit.OK -> Pal.Dub
    Fit.FAST -> Pal.Warn
    Fit.TRIMMED -> Pal.Alert
    Fit.EMPTY -> Pal.Muted
}

/**
 * Two lanes on one clock. Top: the original audio waveform with the speech slots. Bottom: for each line the
 * outlined slot it must fit, and the filled dub clip that was placed at the same start time.
 */
@Composable
fun Timeline(
    wave: FloatArray, segs: List<Segment>, durationMs: Long, posMs: Long, playing: Boolean,
    selectedId: Int?, zoom: Float, onSeek: (Long) -> Unit, onSelect: (Int) -> Unit
) {
    val density = LocalDensity.current
    val pxPerSec = with(density) { 56.dp.toPx() } * zoom
    val totalPx = (durationMs / 1000f * pxPerSec).coerceAtLeast(10f)
    val scroll = rememberScrollState()
    var viewW by remember { mutableIntStateOf(0) }
    val tm = rememberTextMeasurer()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    val rulerH = with(density) { 22.dp.toPx() }
    val origTop = with(density) { 28.dp.toPx() }
    val origH = with(density) { 64.dp.toPx() }
    val dubTop = with(density) { 104.dp.toPx() }
    val dubH = with(density) { 56.dp.toPx() }
    val tickStyle = TextStyle(fontSize = 10.sp, color = muted, fontFamily = FontFamily.Monospace)

    LaunchedEffect(posMs, playing, zoom) {
        if (playing && viewW > 0) {
            val x = posMs / 1000f * pxPerSec
            if (x > scroll.value + viewW * 0.85f || x < scroll.value) scroll.scrollTo(max(0f, x - viewW * 0.15f).toInt())
        }
    }

    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.Lane)
            .onSizeChanged { viewW = it.width }.horizontalScroll(scroll)
    ) {
        Canvas(
            Modifier.width(with(density) { totalPx.toDp() }).height(176.dp)
                .pointerInput(segs, pxPerSec, durationMs) {
                    detectTapGestures { off ->
                        val ms = (off.x / pxPerSec * 1000f).toLong()
                        val hit = if (off.y >= dubTop) segs.firstOrNull { ms >= it.startMs && ms <= max(it.endMs, it.startMs + it.dubMs) } else null
                        if (hit != null) onSelect(hit.id) else onSeek(ms.coerceIn(0L, durationMs))
                    }
                }
        ) {
            val x0 = scroll.value.toFloat() - 16f
            val x1 = x0 + viewW + 32f
            val secDp = 56f * zoom
            val step = when { secDp >= 48f -> 1; secDp >= 24f -> 2; secDp >= 10f -> 5; else -> 10 }

            // ruler
            var t = (floor(x0 / pxPerSec).toInt() / step) * step
            while (t * pxPerSec <= x1) {
                if (t >= 0) {
                    val x = t * pxPerSec
                    drawLine(Pal.Line, Offset(x, rulerH - 6f), Offset(x, rulerH), 1.5f)
                    drawText(tm, "${t / 60}:${(t % 60).toString().padStart(2, '0')}", Offset(x + 4f, 2f), tickStyle)
                }
                t += step
            }

            // lanes
            drawRoundRect(Color(0xFF111A31), Offset(x0, origTop), Size(x1 - x0, origH), CornerRadius(8f))
            drawRoundRect(Color(0xFF111A31), Offset(x0, dubTop), Size(x1 - x0, dubH), CornerRadius(8f))

            // original speech slots
            segs.forEach { sg ->
                val sx = sg.startMs / 1000f * pxPerSec
                val ex = sg.endMs / 1000f * pxPerSec
                if (ex >= x0 && sx <= x1) drawRect(Pal.Original.copy(alpha = 0.13f), Offset(sx, origTop), Size(ex - sx, origH))
            }

            // original waveform
            if (wave.isNotEmpty()) {
                val mid = origTop + origH / 2f
                var x = max(0f, x0)
                while (x <= x1) {
                    val i0 = (x / pxPerSec * 50f).toInt()
                    val i1 = ((x + 3f) / pxPerSec * 50f).toInt()
                    var peak = 0f
                    var i = i0
                    while (i <= i1 && i < wave.size) { if (wave[i] > peak) peak = wave[i]; i++ }
                    val h = peak * origH * 0.88f
                    if (h > 1f) drawLine(Pal.Original, Offset(x, mid - h / 2f), Offset(x, mid + h / 2f), 2f, StrokeCap.Round)
                    x += 3f
                }
            }

            // dub lane: slot outline (what the original line needs) + filled clip (what was placed)
            segs.forEach { sg ->
                val sx = sg.startMs / 1000f * pxPerSec
                val ex = sg.endMs / 1000f * pxPerSec
                val dx = (sg.startMs + sg.dubMs) / 1000f * pxPerSec
                if (max(ex, dx) < x0 || sx > x1) return@forEach
                val sel = sg.id == selectedId
                if (sg.dubMs > 0) {
                    drawRoundRect(fitColor(sg.fit).copy(alpha = 0.85f), Offset(sx, dubTop + 8f), Size(max(2f, dx - sx), dubH - 16f), CornerRadius(8f))
                }
                drawRoundRect(
                    if (sel) Color.White else Pal.Original.copy(alpha = 0.75f), Offset(sx, dubTop + 4f), Size(max(2f, ex - sx), dubH - 8f),
                    CornerRadius(10f), style = Stroke(if (sel) 3f else 1.5f)
                )
            }

            // playhead
            val px = posMs / 1000f * pxPerSec
            drawLine(Color.White, Offset(px, 0f), Offset(px, size.height), 2.5f)
            val tri = Path().apply { moveTo(px - 8f, 0f); lineTo(px + 8f, 0f); lineTo(px, 12f); close() }
            drawPath(tri, Color.White)
        }
    }
}
