package com.maxrave.simpmusic

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal fun parseContentRangeStart(header: String?, expectedStart: Long, expectedTotal: Long): Boolean {
    if (header == null || expectedStart <= 0L || expectedTotal <= expectedStart) return false
    val match = Regex("^bytes (\\d+)-(\\d+)/(\\d+)$").matchEntire(header.trim()) ?: return false
    val start = match.groupValues[1].toLongOrNull() ?: return false
    val end = match.groupValues[2].toLongOrNull() ?: return false
    val total = match.groupValues[3].toLongOrNull() ?: return false
    return start == expectedStart && end == expectedTotal - 1L && total == expectedTotal
}

internal fun copyVerifiedUpdate(
    input: InputStream,
    output: OutputStream,
    size: Long,
    expectedHash: ByteArray,
    checkActive: () -> Unit,
    onProgress: (Int) -> Unit,
    initialBytes: Long = 0L,
    digest: MessageDigest = MessageDigest.getInstance("SHA-256"),
) {
    require(size > 0 && initialBytes in 0 until size)
    val buffer = ByteArray(64 * 1024)
    var received = initialBytes
    var lastPercent = (received * 100L / size).toInt()
    if (initialBytes > 0L) onProgress(lastPercent)
    while (received < size) {
        checkActive()
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), size - received).toInt())
        require(count > 0) { "Truncated update" }
        output.write(buffer, 0, count)
        digest.update(buffer, 0, count)
        received += count
        val percent = (received * 100L / size).toInt()
        if (percent != lastPercent) {
            onProgress(percent)
            lastPercent = percent
        }
    }
    checkActive()
    require(input.read() == -1) { "Unexpected data after update payload" }
    require(MessageDigest.isEqual(digest.digest(), expectedHash)) { "Update checksum mismatch" }
}
