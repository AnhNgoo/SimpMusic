package com.maxrave.simpmusic.server.bridge

import com.maxrave.domain.data.player.deviceAudioMediaId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DeviceAudioLibraryTest {
    @Test
    fun `scan includes supported files and ignores deeper or unsupported files`() {
        val root = Files.createTempDirectory("ag-audio-test")
        try {
            Files.createDirectories(root.resolve("Album"))
            Files.write(root.resolve("Album/Second.FLAC"), byteArrayOf(1))
            Files.write(root.resolve("First.mp3"), byteArrayOf(1))
            Files.write(root.resolve("notes.txt"), byteArrayOf(1))
            Files.createDirectories(root.resolve("one/two/three/four"))
            Files.write(root.resolve("one/two/three/four/Too deep.wav"), byteArrayOf(1))
            val tracks = scanDeviceAudioLibrary(root)
            assertEquals(listOf("First", "Second"), tracks.map { it.title })
            assertEquals("Album", tracks[1].artists!!.single().name)
            assertTrue(tracks.all { it.videoId.startsWith("device_audio:") })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `selection is limited to the current filtered library and preserves its order`() {
        val root = Files.createTempDirectory("ag-audio-selection")
        try {
            Files.write(root.resolve("Blue one.mp3"), byteArrayOf(1))
            Files.write(root.resolve("Blue two.mp3"), byteArrayOf(1))
            Files.write(root.resolve("Other.mp3"), byteArrayOf(1))
            val tracks = scanDeviceAudioLibrary(root)
            val selected = selectDeviceAudioQueue(tracks, tracks[1].videoId, "blue")!!
            assertEquals(listOf("Blue one", "Blue two"), selected.tracks.map { it.title })
            assertEquals(1, selected.index)
            assertEquals("DEVICE_AUDIO", selected.playlistId)
            assertEquals(QueueKind.LOCAL_PLAYLIST, selected.type)
            assertEquals(null, selectDeviceAudioQueue(tracks, tracks[2].videoId, "blue"))
            assertEquals(null, selectDeviceAudioQueue(tracks, deviceAudioMediaId("C:/outside.mp3"), ""))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `missing music folder is empty`() {
        val parent = Files.createTempDirectory("ag-no-audio")
        try {
            assertTrue(scanDeviceAudioLibrary(parent.resolve("missing")).isEmpty())
        } finally {
            parent.toFile().deleteRecursively()
        }
    }

    @Test
    fun `windows registry parser expands relocated music folder`() {
        val sample =
            """
            HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Explorer\User Shell Folders
                My Music    REG_EXPAND_SZ    %USERPROFILE%\RelocatedMusic
            """.trimIndent()
        val parsed = parseWindowsMusicFolder(sample, mapOf("USERPROFILE" to "D:\\GodPunish"))
        assertEquals(java.nio.file.Path.of("D:\\GodPunish\\RelocatedMusic"), parsed)
    }

    @Test
    fun `multi-root scan deduplicates overlapping directories`() {
        val root = Files.createTempDirectory("ag-dup-audio")
        try {
            Files.write(root.resolve("Solo.mp3"), byteArrayOf(1))
            val tracks = scanDeviceAudioLibrary(listOf(root, root))
            assertEquals(listOf("Solo"), tracks.map { it.title })
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
