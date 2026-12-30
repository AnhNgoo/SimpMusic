/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Joseo by SrCapuchino (ScreenClock.kt, ff32be9).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.utils

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform

/** Minimum interval between player UI clock redraws (~4 Hz instead of 20–120 Hz). */
const val SCREEN_STEP_MS = 250L

/** Throttles rapid playback timeline emissions for low-overhead UI progress bars and timers. */
fun <T> Flow<T>.atScreenPace(stepMs: Long = SCREEN_STEP_MS): Flow<T> =
    conflate().transform { value ->
        emit(value)
        delay(stepMs)
    }
