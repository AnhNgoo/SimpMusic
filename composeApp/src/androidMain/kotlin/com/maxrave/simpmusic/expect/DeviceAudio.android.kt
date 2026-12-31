/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Muzix by jpcmpc123 (24c4247 / ca9e337).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.expect

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.maxrave.domain.data.player.DeviceAudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.mp.KoinPlatform.getKoin

actual suspend fun scanDeviceAudioTracks(): List<DeviceAudioTrack> =
    withContext(Dispatchers.IO) {
        val context: Context = runCatching { getKoin().get<Context>() }.getOrNull() ?: return@withContext emptyList()
        val permission =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                android.Manifest.permission.READ_MEDIA_AUDIO
            } else {
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            }
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            return@withContext emptyList()
        }
        val projection =
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
            )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        val albumArtBase = android.net.Uri.parse("content://media/external/audio/albumart")
        val tracks = mutableListOf<DeviceAudioTrack>()
        runCatching {
            context.contentResolver
                .query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, null, sortOrder)
                ?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                        val albumId = cursor.getLong(albumIdCol)
                        val artUri = if (albumId > 0L) ContentUris.withAppendedId(albumArtBase, albumId).toString() else null
                        val artist = cursor.getString(artistCol).orEmpty().takeUnless { it == "<unknown>" }.orEmpty()
                        tracks.add(
                            DeviceAudioTrack(
                                uri = contentUri,
                                title = cursor.getString(titleCol).orEmpty(),
                                artist = artist,
                                album = cursor.getString(albumCol).orEmpty(),
                                durationSeconds = (cursor.getLong(durCol) / 1000L).toInt().coerceAtLeast(0),
                                artworkUri = artUri,
                            ),
                        )
                    }
                }
        }
        tracks
    }
