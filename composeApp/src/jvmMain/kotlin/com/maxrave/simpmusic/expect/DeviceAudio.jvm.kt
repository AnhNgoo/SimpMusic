/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Muzix by jpcmpc123 (24c4247 / ca9e337).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.expect

import androidx.compose.runtime.Composable
import com.maxrave.domain.data.player.DeviceAudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "m4a", "ogg", "aac", "opus")
private const val MAX_SCANNED_FILES = 2_000

private fun resolveJvmMusicDirs(): List<File> {
    val dirs = mutableListOf<File>()
    if (System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)) {
        runCatching {
            val process =
                ProcessBuilder(
                    "reg",
                    "query",
                    """HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\User Shell Folders""",
                    "/v",
                    "My Music",
                ).redirectErrorStream(true).start()
            val finished = process.waitFor(2, TimeUnit.SECONDS)
            if (finished && process.exitValue() == 0) {
                val output = process.inputStream.bufferedReader().readText()
                val raw = Regex("""My Music\s+REG_(?:EXPAND_)?SZ\s+(.+)""", RegexOption.IGNORE_CASE).find(output)?.groupValues?.get(1)?.trim()
                if (!raw.isNullOrEmpty()) {
                    val env = System.getenv()
                    val expanded =
                        Regex("""%([^%]+)%""").replace(raw) { token ->
                            val key = token.groupValues[1]
                            env.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value ?: token.value
                        }
                    dirs.add(File(expanded))
                }
            } else if (!finished) {
                process.destroyForcibly()
            }
        }
    }
    System.getProperty("user.home")?.takeIf { it.isNotBlank() }?.let { dirs.add(File(it, "Music")) }
    return dirs.filter { it.isDirectory }.mapNotNull { runCatching { it.canonicalFile }.getOrNull() }.distinct()
}

actual fun hasDeviceAudioPermission(): Boolean = true

@Composable
actual fun rememberDeviceAudioPermissionRequester(onResult: (Boolean) -> Unit): () -> Unit = { onResult(true) }

actual suspend fun scanDeviceAudioTracks(): List<DeviceAudioTrack> =
    withContext(Dispatchers.IO) {
        val seen = mutableSetOf<File>()
        val tracks = mutableListOf<DeviceAudioTrack>()
        for (musicDir in resolveJvmMusicDirs()) {
            if (tracks.size >= MAX_SCANNED_FILES) break
            musicDir
                .walkTopDown()
                .maxDepth(4)
                .filter { it.isFile && it.extension.lowercase() in AUDIO_EXTENSIONS }
                .take(MAX_SCANNED_FILES - tracks.size)
                .forEach { file ->
                    val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return@forEach
                    if (seen.add(canonical)) {
                        tracks +=
                            DeviceAudioTrack(
                                uri = canonical.absolutePath,
                                title = canonical.nameWithoutExtension,
                                artist = canonical.parentFile?.name.orEmpty().takeUnless { canonical.parentFile == musicDir }.orEmpty(),
                                album = canonical.parentFile?.name.orEmpty(),
                            )
                    }
                }
        }
        tracks.sortedBy { it.title.lowercase() }
    }
