package com.teleplay.app.voice

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

private const val RATE = 16_000
const val FRAME = 512 // 32 ms, the window Silero VAD expects
private const val VAD_THRESHOLD = 0.4f
private const val MAX_FRAMES = 94 // 3 s: longest phrase looked at in one go
private const val PAD = 4 // ~0.13 s kept before and after speech
private const val HANGOVER = 10 // ~0.3 s of quiet ends a phrase

/** Cuts stretches of speech out of a stream of [FRAME]-sized frames. */
class Segmenter(private val maxFrames: Int = MAX_FRAMES) {
    private val buf = FloatArray(maxFrames * FRAME)
    private var frames = 0
    private var lastSpeech = -1 // frame index in buf; -1 while waiting for speech

    /** Returns a finished stretch of speech (with [PAD] frames around it), or null. */
    fun push(frame: FloatArray, speech: Boolean): FloatArray? {
        if (lastSpeech < 0 && !speech && frames == PAD) {
            System.arraycopy(buf, FRAME, buf, 0, (PAD - 1) * FRAME) // keep only the pre-roll
            frames--
        }
        System.arraycopy(frame, 0, buf, frames * FRAME, FRAME)
        frames++
        if (speech) lastSpeech = frames - 1
        if (lastSpeech < 0) return null
        if (frames - 1 - lastSpeech >= HANGOVER) {
            val out = buf.copyOf(minOf(frames, lastSpeech + 1 + PAD) * FRAME)
            frames = 0
            lastSpeech = -1
            return out
        }
        if (frames < maxFrames) return null
        // Too long (e.g. song vocals): look at it, then keep the second half so a phrase across the cut is not lost.
        val out = buf.copyOf()
        val shift = maxFrames / 2
        System.arraycopy(buf, shift * FRAME, buf, 0, (maxFrames - shift) * FRAME)
        frames -= shift
        lastSpeech = maxOf(lastSpeech - shift, 0)
        return out
    }
}

/** Calls [onSpeech] for every stretch of speech heard, until [keepGoing] is false. Blocks; never on the main thread. */
@SuppressLint("MissingPermission") // callers check RECORD_AUDIO first
fun listenForSpeech(assets: AssetManager, keepGoing: () -> Boolean, onSpeech: (FloatArray) -> Unit) {
    val vad = Vad(assets, VadModelConfig(
        sileroVadModelConfig = SileroVadModelConfig(model = "voice/vad.onnx", windowSize = FRAME),
        sampleRate = RATE,
        numThreads = 1
    ))
    var mic: AudioRecord? = null
    var echo: AcousticEchoCanceler? = null
    try {
        val minBytes = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        mic = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBytes, RATE) // >= 0.5 s
        )
        check(mic.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
        if (AcousticEchoCanceler.isAvailable()) echo = AcousticEchoCanceler.create(mic.audioSessionId)?.apply { enabled = true }
        val pcm = ShortArray(FRAME)
        val frame = FloatArray(FRAME)
        val gain = AutoGain()
        val segmenter = Segmenter()
        mic.startRecording()
        while (keepGoing()) {
            if (mic.read(pcm, 0, FRAME, AudioRecord.READ_BLOCKING) != FRAME) break
            gain.apply(pcm, frame)
            segmenter.push(frame, vad.compute(frame) >= VAD_THRESHOLD)?.let(onSpeech)
        }
    } finally {
        echo?.release()
        mic?.release()
        vad.release()
    }
}

/** Records one spoken phrase for training. Null if nothing was said within 5 s. Blocks. */
fun recordPhrase(assets: AssetManager): Array<FloatArray>? {
    var phrase: FloatArray? = null
    val end = SystemClock.elapsedRealtime() + 5_000
    listenForSpeech(assets, { phrase == null && SystemClock.elapsedRealtime() < end }) { phrase = it }
    return phrase?.let(::mfcc)?.takeIf { it.size >= 25 } // shorter than ~0.25 s is a click, not a phrase
}

/** One listening session; [run] blocks its (background) thread until [stop]. */
class VoiceListener(
    private val assets: AssetManager,
    private val samplesDir: File,
    private val sensitivity: Float,
    private val onAction: (VoiceAction) -> Unit
) : Runnable {
    @Volatile private var stopped = false

    fun stop() { stopped = true }

    override fun run() {
        if (stopped) return
        // Throwable: a missing native library must switch voice off, not crash playback.
        try {
            val matcher = Matcher(VoiceSamples.load(samplesDir), sensitivity)
            if (matcher.isEmpty) return
            listenForSpeech(assets, { !stopped }) { audio ->
                val ratios = matcher.ratios(mfcc(audio))
                val action = matcher.pick(ratios)
                Log.d("VoiceDiag", "heard ${audio.size / 16} ms, limit ${matcher.limit}, $ratios -> $action")
                action?.let(onAction)
            }
        } catch (e: Throwable) {
            Log.e("VoiceListener", "Voice commands stopped", e)
        }
    }
}
