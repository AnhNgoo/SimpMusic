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
import java.util.concurrent.TimeUnit
import kotlin.streams.asSequence

private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "m4a", "ogg", "aac", "opus")
private const val MAX_AUDIO_FILES = 2_000
private const val MAX_VISITED_ENTRIES = 20_000

/** Parses `reg query ... /v "My Music"` output and expands `%VAR%` placeholders. */
internal fun parseWindowsMusicFolder(
    regOutput: String,
    env: Map<String, String> = System.getenv(),
): Path? {
    val match = Regex("""My Music\s+REG_(?:EXPAND_)?SZ\s+(.+)""", RegexOption.IGNORE_CASE).find(regOutput)
        ?: return null
    val raw = match.groupValues[1].trim()
    if (raw.isEmpty()) return null
    val expanded =
        Regex("""%([^%]+)%""").replace(raw) { token ->
            val key = token.groupValues[1]
            env.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value ?: token.value
        }
    return runCatching { Path.of(expanded) }.getOrNull()
}

internal fun defaultDeviceAudioRoots(): List<Path> {
    val candidates = mutableListOf<Path>()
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
                parseWindowsMusicFolder(process.inputStream.bufferedReader().readText())?.let(candidates::add)
            } else if (!finished) {
                process.destroyForcibly()
            }
        }
    }
    System.getProperty("user.home")?.takeIf { it.isNotBlank() }?.let { candidates.add(Path.of(it, "Music")) }
    return candidates
        .filter { Files.isDirectory(it) }
        .mapNotNull { runCatching { it.toRealPath() }.getOrNull() }
        .distinct()
}

internal fun scanDeviceAudioLibrary(roots: List<Path> = defaultDeviceAudioRoots()): List<Track> {
    val tracks = mutableListOf<Track>()
    val seenPaths = mutableSetOf<Path>()
    var remaining = MAX_AUDIO_FILES
    for (root in roots) {
        if (remaining <= 0 || !Files.isDirectory(root)) continue
        try {
            val confinedRoot = root.toRealPath()
            Files.walk(confinedRoot, 4).use { entries ->
                entries.asSequence().take(MAX_VISITED_ENTRIES).filter { file ->
                    Files.isRegularFile(file, NOFOLLOW_LINKS) &&
                        file.fileName.toString().substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
                }.take(remaining).forEach { file ->
                    val canonical = file.toRealPath()
                    if (canonical.startsWith(confinedRoot) && seenPaths.add(canonical)) {
                        val folder = canonical.parent?.fileName?.toString().orEmpty()
                        tracks += DeviceAudioTrack(
                            uri = canonical.toString(),
                            title = canonical.fileName.toString().substringBeforeLast('.'),
                            artist = folder.takeUnless { canonical.parent == confinedRoot }.orEmpty(),
                            album = folder,
                        ).toTrack()
                        remaining--
                    }
                }
            }
        } catch (_: IOException) {
            // Keep files already read if a folder disappears or is inaccessible during a refresh.
        } catch (_: UncheckedIOException) {
            // Files.walk reports a directory that disappears through its stream iterator.
        }
    }
    return tracks.sortedBy { it.title.lowercase() }
}

internal fun scanDeviceAudioLibrary(root: Path): List<Track> = scanDeviceAudioLibrary(listOf(root))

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
