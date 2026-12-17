package com.smartvideodub.app.audio

import com.smartvideodub.app.data.Fit
import kotlin.math.max
import kotlin.math.min

/**
 * Timeline fitting. Every dubbed line is anchored to the exact start time of the original line and is
 * time-compressed (pitch preserved) so it ends inside its original slot, or at most slightly into the
 * silence before the next line. Nothing is ever placed earlier or later than the original timestamps.
 */
object Sync {
    class Result(val clip: ShortArray, val speed: Float, val fit: Fit, val dubMs: Long)

    fun fit(natural: ShortArray, startMs: Long, endMs: Long, nextStartMs: Long?, totalMs: Long, exact: Boolean): Result {
        if (natural.isEmpty()) return Result(natural, 1f, Fit.EMPTY, 0)
        val natMs = natural.size * 1000.0 / DUB_RATE
        val slot = max(endMs - startMs, 300L).toDouble()
        val latestEnd = min(nextStartMs ?: totalMs, endMs + 600L)
        val maxMs = max(latestEnd - startMs - 30L, slot.toLong()).toDouble()

        val tempo: Double = when {
            exact -> (natMs / slot).coerceIn(0.8, 2.0)
            natMs <= slot -> 1.0
            else -> {
                val target = (natMs / 1.3).coerceIn(slot, maxMs)
                (natMs / target).coerceIn(1.0, 2.0)
            }
        }
        var clip = Wsola.stretch(natural, DUB_RATE, tempo)
        val maxSamples = (maxMs * DUB_RATE / 1000).toInt()
        var trimmed = false
        if (clip.size > maxSamples) {
            clip = Wsola.fadeOut(clip.copyOf(maxSamples), DUB_RATE)
            trimmed = true
        }
        val fit = when {
            trimmed || tempo > 1.7 -> Fit.TRIMMED
            tempo > 1.25 -> Fit.FAST
            else -> Fit.OK
        }
        return Result(clip, tempo.toFloat(), fit, clip.size * 1000L / DUB_RATE)
    }
}
