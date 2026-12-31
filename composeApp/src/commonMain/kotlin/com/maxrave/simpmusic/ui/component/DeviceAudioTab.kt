/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Muzix by jpcmpc123 (24c4247 / ca9e337).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.maxrave.domain.data.player.DeviceAudioTrack
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.domain.mediaservice.handler.PlaylistType
import com.maxrave.domain.mediaservice.handler.QueueData
import com.maxrave.simpmusic.expect.hasDeviceAudioPermission
import com.maxrave.simpmusic.expect.rememberDeviceAudioPermissionRequester
import com.maxrave.simpmusic.expect.scanDeviceAudioTracks
import com.maxrave.simpmusic.ui.theme.typo
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import simpmusic.composeapp.generated.resources.Res
import simpmusic.composeapp.generated.resources.device_audio_empty
import simpmusic.composeapp.generated.resources.device_audio_grant_permission
import simpmusic.composeapp.generated.resources.device_audio_refresh
import simpmusic.composeapp.generated.resources.device_audio_tab

@Composable
fun DeviceAudioTab(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val mediaPlayerHandler: MediaPlayerHandler = koinInject()
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<DeviceAudioTrack>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var hasPermission by remember { mutableStateOf(hasDeviceAudioPermission()) }
    var query by remember { mutableStateOf("") }
    val playlistTitle = stringResource(Res.string.device_audio_tab)

    suspend fun reload() {
        hasPermission = hasDeviceAudioPermission()
        if (!hasPermission) {
            tracks = emptyList()
            loading = false
            return
        }
        loading = true
        tracks = scanDeviceAudioTracks()
        loading = false
    }

    val requestPermission =
        rememberDeviceAudioPermissionRequester { granted ->
            hasPermission = granted
            if (granted) scope.launch { reload() }
        }

    LaunchedEffect(Unit) {
        if (hasDeviceAudioPermission()) {
            reload()
        } else {
            loading = false
            requestPermission()
        }
    }

    val filtered =
        remember(tracks, query) {
            val needle = query.trim().lowercase()
            if (needle.isEmpty()) {
                tracks
            } else {
                tracks.filter {
                    it.title.lowercase().contains(needle) ||
                        it.artist.lowercase().contains(needle) ||
                        it.album.lowercase().contains(needle)
                }
            }
        }

    LazyColumn(
        contentPadding = contentPadding,
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "header") {
            Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$playlistTitle (${tracks.size})",
                        style = typo().titleMedium,
                    )
                    TextButton(
                        onClick = {
                            if (hasDeviceAudioPermission()) {
                                scope.launch { reload() }
                            } else {
                                requestPermission()
                            }
                        },
                    ) {
                        Text(stringResource(Res.string.device_audio_refresh))
                    }
                }
                SearchTextField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = playlistTitle,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (loading) {
            item(key = "loading") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        } else if (filtered.isEmpty()) {
            item(key = "empty") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.device_audio_empty),
                        style = typo().bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!hasPermission) {
                        Button(onClick = requestPermission) {
                            Text(stringResource(Res.string.device_audio_grant_permission))
                        }
                    }
                }
            }
        } else {
            itemsIndexed(filtered, key = { _, item -> item.uri }) { index, item ->
                val trackModel = remember(item) { item.toTrack() }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val queueTracks = ArrayList(filtered.map { it.toTrack() })
                                mediaPlayerHandler.setQueueData(
                                    QueueData.Data(
                                        listTracks = queueTracks,
                                        firstPlayedTrack = trackModel,
                                        playlistId = "DEVICE_AUDIO",
                                        playlistName = playlistTitle,
                                        playlistType = PlaylistType.LOCAL_PLAYLIST,
                                        continuation = null,
                                    ),
                                )
                                mediaPlayerHandler.loadPlaylistOrAlbum(index)
                            }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = item.artworkUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = trackModel.title,
                            style = typo().bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOf(item.artist, item.album).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { playlistTitle },
                            style = typo().bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val durationText = trackModel.duration.orEmpty()
                    if (durationText.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = durationText,
                            style = typo().bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item(key = "bottom_space") { Spacer(Modifier.height(24.dp)) }
    }
}
