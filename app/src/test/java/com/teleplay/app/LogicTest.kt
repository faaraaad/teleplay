package com.teleplay.app

import com.teleplay.app.data.BackupCrypto
import com.teleplay.app.data.matchesQuery
import com.teleplay.app.player.orderPlayingNext
import com.teleplay.app.voice.AutoGain
import com.teleplay.app.voice.FRAME
import com.teleplay.app.voice.Matcher
import com.teleplay.app.voice.Segmenter
import com.teleplay.app.voice.matchCost
import com.teleplay.app.voice.mfcc
import com.teleplay.app.voice.VoiceAction
import com.teleplay.app.youtube.largeCover
import com.teleplay.app.youtube.parseContentRange
import com.teleplay.app.youtube.queryParam
import com.teleplay.app.youtube.youTubeDisplayName
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun youTubeNamesCoversAndRanges() {
        assertEquals("Adele - Hello", youTubeDisplayName("Hello", "Adele"))
        assertEquals("Adele - Hello (Live)", youTubeDisplayName("Adele - Hello (Live)", "Some Channel"))
        assertEquals("Hello", youTubeDisplayName("Hello", ""))
        assertEquals("https://lh3.x/a=w544-h544-l90-rj", largeCover("https://lh3.x/a=w120-h120-l90-rj"))
        assertEquals("https://i.ytimg.com/vi/a/hq720.jpg", largeCover("https://i.ytimg.com/vi/a/hq720.jpg"))
        assertEquals("4510609", queryParam("https://h/videoplayback?expire=17&gir=yes&clen=4510609&dur=2", "clen"))
        assertNull(queryParam("https://h/videoplayback?xclen=1", "clen"))
        assertEquals(1048575L to 4510609L, parseContentRange("bytes 0-1048575/4510609"))
        assertNull(parseContentRange(null)) // e.g. a 403 page
    }

    @Test
    fun quietMicAudioIsAmplifiedWithoutClipping() {
        val gain = AutoGain()
        val out = FloatArray(2)
        gain.apply(shortArrayOf(150, -150), out)
        assertEquals(0.3f, out[0], 0.01f)
        gain.apply(shortArrayOf(20000, -20000), out) // sudden loud frame: no boost, no overshoot
        assertEquals(20000 / 32768f, out[0], 0.001f)
        AutoGain().apply(shortArrayOf(1, 0), out) // near silence: boost is capped
        assertEquals(100 / 32768f, out[0], 0.0001f)
    }

    private fun sweep(from: Double, to: Double, seed: Int, length: Int = 8000): FloatArray {
        val noise = java.util.Random(seed.toLong())
        var phase = 0.0
        return FloatArray(length) { i ->
            phase += 2 * Math.PI * (from + (to - from) * i / length) / 16000
            (0.3 * Math.sin(phase) + 0.003 * noise.nextGaussian()).toFloat()
        }
    }

    private fun quiet(samples: Int, seed: Int) =
        java.util.Random(seed.toLong()).let { r -> FloatArray(samples) { 0.003f * r.nextGaussian().toFloat() } }

    @Test
    fun voiceSamplesMatchTheSamePhraseOnly() {
        assertEquals(0f, matchCost(mfcc(sweep(300.0, 2000.0, 1)), mfcc(sweep(300.0, 2000.0, 1))), 1e-4f)
        val samples = mapOf(
            VoiceAction.NEXT to (1..3).map { mfcc(sweep(300.0, 2000.0, it)) },
            VoiceAction.PAUSE to (1..3).map { mfcc(sweep(2000.0, 300.0, it)) }
        )
        val matcher = Matcher(samples, 0.5f)
        // Heard with quiet around it and 10% faster, as in real listening.
        val heard = quiet(8000, 9) + sweep(300.0, 2000.0, 7, length = 7200) + quiet(8000, 10)
        assertEquals(VoiceAction.NEXT, matcher.pick(matcher.ratios(mfcc(heard))))
        assertEquals(VoiceAction.PAUSE, matcher.pick(matcher.ratios(mfcc(sweep(2000.0, 300.0, 8)))))
        assertNull(matcher.pick(matcher.ratios(mfcc(sweep(800.0, 900.0, 11)))))
        assertTrue(Matcher(mapOf(VoiceAction.NEXT to samples.getValue(VoiceAction.NEXT).take(1)), 0.5f).isEmpty)
    }

    @Test
    fun speechIsCutWithPaddingAndLongSpeechIsSplit() {
        val segmenter = Segmenter()
        val frame = FloatArray(FRAME)
        val emitted = (List(6) { false } + List(3) { true } + List(10) { false }).mapNotNull { segmenter.push(frame, it) }
        assertEquals(listOf(4 + 3 + 4), emitted.map { it.size / FRAME }) // pre-roll + speech + tail
        val long = Segmenter(maxFrames = 20)
        assertEquals(listOf(20, 20), List(30) { long.push(frame, true) }.mapNotNull { it?.size?.div(FRAME) })
    }

    @Test
    fun searchNeedsEveryWordInSomeField() {
        assertTrue(matchesQuery("", "anything"))
        assertTrue(matchesQuery(" dawn  ARTIST ", "Dawn", "Test Artist"))
        assertFalse(matchesQuery("dawn dusk", "Dawn", "Test Artist"))
        // Arabic yeh typed, Persian yeh stored.
        assertTrue(matchesQuery("علي", "علی"))
    }

    @Test
    fun queuedItemPlaysRightAfterCurrentWhenShuffled() {
        assertArrayEquals(intArrayOf(3, 0, 1, 2, 4), orderPlayingNext(listOf(3, 0, 2, 1, 4), 0, 1..1))
        assertArrayEquals(intArrayOf(2, 0, 1), orderPlayingNext(listOf(1, 2, 0), 0, 1..1))
    }

    @Test
    fun backupRoundTripAndRejection() {
        val secret = "api_hash and session".toByteArray()
        val file = BackupCrypto.encrypt(secret, "correct horse")
        assertArrayEquals(secret, BackupCrypto.decrypt(file, "correct horse"))
        assertFalse(String(file).contains("api_hash"))
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.decrypt(file, "wrong") }
        file[file.lastIndex] = (file.last() + 1).toByte()
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.decrypt(file, "correct horse") }
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.decrypt(ByteArray(100), "x") }
    }
}
