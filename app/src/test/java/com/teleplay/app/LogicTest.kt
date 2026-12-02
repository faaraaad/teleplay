package com.teleplay.app

import com.teleplay.app.data.BackupCrypto
import com.teleplay.app.data.matchesQuery
import com.teleplay.app.player.orderPlayingNext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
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
