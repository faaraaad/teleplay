package com.teleplay.app.voice

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val TARGET = 0.3f // peak the engine should see, about -10 dBFS
private const val MAX_GAIN = 100f
private const val RELEASE = 0.995f // per 32 ms frame: the level estimate halves in about 4.5 s

/** Phones deliver speech far below what the model recognises. Rises instantly, so it does not clip. */
class AutoGain {
    private var level = 0f

    fun apply(pcm: ShortArray, out: FloatArray) {
        var peak = 0
        for (s in pcm) peak = max(peak, abs(s.toInt()))
        level = max(peak / 32768f, level * RELEASE)
        val gain = (TARGET / max(level, TARGET / MAX_GAIN)).coerceAtLeast(1f)
        for (i in pcm.indices) out[i] = min(1f, max(-1f, pcm[i] / 32768f * gain))
    }
}
