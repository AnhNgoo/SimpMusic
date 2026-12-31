/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Local library scanning follows DeviceAudio.jvm.kt, based on Muzix
 * (24c4247 / ca9e337). Licensed under GPL-3.0 with the project's section 7 terms.
 */
package com.maxrave.simpmusic.server.bridge

import com.maxrave.domain.data.model.browse.album.Track
import com.maxrave.domain.data.player.DeviceAudioTrack
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.streams.asSequence

private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "m4a", "ogg", "aac", "opus")
private const val MAX_AUDIO_FILES = 2_000
private const val MAX_VISITED_ENTRIES = 20_000

internal fun scanDeviceAudioLibrary(root: Path = Path.of(System.getProperty("user.home"), "Music")): List<Track> {
    if (!Files.isDirectory(root)) return emptyList()
    val tracks = mutableListOf<Track>()
    try {
        val confinedRoot = root.toRealPath()
        Files.walk(confinedRoot, 4).use { entries ->
            entries.asSequence().take(MAX_VISITED_ENTRIES).filter { file ->
                Files.isRegularFile(file, NOFOLLOW_LINKS) &&
                    file.fileName.toString().substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
            }.take(MAX_AUDIO_FILES).forEach { file ->
                val canonical = file.toRealPath()
                if (canonical.startsWith(confinedRoot)) {
                    val folder = canonical.parent?.fileName?.toString().orEmpty()
                    tracks += DeviceAudioTrack(
                        uri = canonical.toString(),
                        title = canonical.fileName.toString().substringBeforeLast('.'),
                        artist = folder.takeUnless { canonical.parent == confinedRoot }.orEmpty(),
                        album = folder,
                    ).toTrack()
                }
            }
        }
    } catch (_: IOException) {
        // Keep files already read if a folder disappears or is inaccessible during a refresh.
    } catch (_: UncheckedIOException) {
        // Files.walk reports a directory that disappears through its stream iterator.
    }
    return tracks.sortedBy { it.title.lowercase() }
}

internal fun selectDeviceAudioQueue(tracks: List<Track>, videoId: String, query: String): PlayQueueDto? {
    val needle = query.trim()
    val filtered = tracks.filter {
        needle.isEmpty() || it.title.contains(needle, ignoreCase = true) ||
            it.artists.orEmpty().any { artist -> artist.name.contains(needle, ignoreCase = true) }
    }
    val index = filtered.indexOfFirst { it.videoId == videoId }
    if (index < 0) return null
    return PlayQueueDto(
        tracks = filtered,
        index = index,
        playlistId = "DEVICE_AUDIO",
        name = null,
        type = QueueKind.LOCAL_PLAYLIST,
        continuation = null,
    )
}
