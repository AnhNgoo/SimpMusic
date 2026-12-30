package com.maxrave.simpmusic

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

class UpdateTransferTest {
    @Test
    fun copiesExactPayloadWithProgress() {
        val payload = ByteArray(70_000) { it.toByte() }
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        copyVerifiedUpdate(payload.inputStream(), output, payload.size.toLong(), hash(payload), {}, progress::add)
        assertArrayEquals(payload, output.toByteArray())
        assertEquals(listOf(93, 100), progress)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTruncatedPayload() {
        val payload = byteArrayOf(1, 2, 3)
        copyVerifiedUpdate(payload.inputStream(), ByteArrayOutputStream(), 4L, hash(payload), {}, {})
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTrailingPayload() {
        val payload = byteArrayOf(1, 2, 3)
        copyVerifiedUpdate(payload.inputStream(), ByteArrayOutputStream(), 2L, hash(payload.copyOf(2)), {}, {})
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongHash() {
        val payload = byteArrayOf(1, 2, 3)
        copyVerifiedUpdate(payload.inputStream(), ByteArrayOutputStream(), 3L, hash(byteArrayOf(3, 2, 1)), {}, {})
    }

    @Test(expected = IllegalStateException::class)
    fun checksCancellationBeforeReading() {
        val payload = byteArrayOf(1, 2, 3)
        copyVerifiedUpdate(payload.inputStream(), ByteArrayOutputStream(), 3L, hash(payload), { error("cancel") }, {})
    }

    private fun hash(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
}
