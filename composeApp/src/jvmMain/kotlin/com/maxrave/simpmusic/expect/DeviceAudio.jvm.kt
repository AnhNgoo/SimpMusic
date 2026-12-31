/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Muzix by jpcmpc123 (24c4247 / ca9e337).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.expect

import com.maxrave.domain.data.player.DeviceAudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "m4a", "ogg", "aac", "opus")
private const val MAX_SCANNED_FILES = 2_000

actual suspend fun scanDeviceAudioTracks(): List<DeviceAudioTrack> =
    withContext(Dispatchers.IO) {
        val home = System.getProperty("user.home") ?: return@withContext emptyList()
        val musicDir = File(home, "Music")
        if (!musicDir.isDirectory) return@withContext emptyList()
        musicDir
            .walkTopDown()
            .maxDepth(4)
            .filter { it.isFile && it.extension.lowercase() in AUDIO_EXTENSIONS }
            .take(MAX_SCANNED_FILES)
            .sortedBy { it.nameWithoutExtension.lowercase() }
            .map { file ->
                DeviceAudioTrack(
                    uri = file.absolutePath,
                    title = file.nameWithoutExtension,
                    artist = file.parentFile?.name.orEmpty().takeUnless { it.equals("Music", ignoreCase = true) }.orEmpty(),
                    album = file.parentFile?.name.orEmpty(),
                )
            }.toList()
    }
