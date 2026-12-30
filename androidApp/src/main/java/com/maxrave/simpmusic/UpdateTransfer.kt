package com.maxrave.simpmusic

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal fun copyVerifiedUpdate(
    input: InputStream,
    output: OutputStream,
    size: Long,
    expectedHash: ByteArray,
    checkActive: () -> Unit,
    onProgress: (Int) -> Unit,
) {
    require(size > 0)
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    var lastPercent = 0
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
