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

/** Scans local audio files stored on the current device (MediaStore on Android, ~/Music on Desktop). */
expect suspend fun scanDeviceAudioTracks(): List<DeviceAudioTrack>
