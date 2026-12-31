/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file). In short:
 * - Do not use this code in closed-source or non-GPL software. Any software
 *   that includes it and is distributed must be released, with its full
 *   source code, under the GPL v3.
 * - Keep this notice intact and show "Based on SimpMusic by maxrave-dev"
 *   in the app's About or Credits screen.
 * - Give modified versions a different name, application ID and icon, and do
 *   not use the SimpMusic name or logo.
 * - Do not use this code to train, fine-tune or evaluate AI models.
 *
 * Violations will be reported, including DMCA takedown notices to the
 * hosting service or app store.
 */

package com.maxrave.simpmusic.viewModel

import com.maxrave.domain.mediaservice.handler.stopAndClearPersistedPlayback
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackSessionCleanupTest {
    @Test
    fun stopsAndResetsBeforeClearingPersistedState() =
        runBlocking {
            val events = mutableListOf<String>()
            stopAndClearPersistedPlayback(
                stopPlayerEvent = { events.add("stop") },
                resetQueue = { events.add("reset") },
                clearRecentSong = { id, pos -> events.add("recent:$id:$pos") },
                clearSavedPlaylist = { pl -> events.add("playlist:$pl") },
                removeSavedQueue = { events.add("removeQueue") },
            )
            assertEquals(listOf("stop", "reset", "recent::0", "playlist:", "removeQueue"), events)
        }

    @Test
    fun resetTransitionCannotResurrectClearedSong() =
        runBlocking {
            var activeId: String? = "track1"
            var savedId = "track1"
            var savedPos = 42_000L
            var savedPlaylist = "Favorites"
            val savedQueue = mutableListOf("track1", "track2")
            stopAndClearPersistedPlayback(
                stopPlayerEvent = { activeId = null },
                resetQueue = {
                    if (activeId != null) {
                        savedId = activeId!!
                        savedPos = 45_000L
                    }
                },
                clearRecentSong = { id, pos ->
                    savedId = id
                    savedPos = pos
                },
                clearSavedPlaylist = { savedPlaylist = it },
                removeSavedQueue = { savedQueue.clear() },
            )
            assertEquals("", savedId)
            assertEquals(0L, savedPos)
            assertEquals("", savedPlaylist)
            assertTrue(savedQueue.isEmpty())
        }
}
