/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.expect

import androidx.compose.runtime.Composable
import com.maxrave.domain.data.player.DeviceAudioTrack

actual suspend fun scanDeviceAudioTracks(): List<DeviceAudioTrack> = emptyList()

actual fun hasDeviceAudioPermission(): Boolean = true

@Composable
actual fun rememberDeviceAudioPermissionRequester(onResult: (Boolean) -> Unit): () -> Unit = { onResult(true) }
