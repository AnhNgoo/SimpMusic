/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on SimpMusic Tasker by david007co (c990950, FORK.md).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic

import android.content.Context
import android.content.Intent
import com.maxrave.logger.Logger

internal const val ACTION_OPEN_PLAYLIST = "io.github.anhngoo.agplayer.action.OPEN_PLAYLIST"
internal const val EXTRA_PLAYLIST_NAME = "playlist_name"
internal const val EXTRA_REQUEST_ID = "request_id"

internal data class PlaylistOpenRequest(
    val playlistName: String,
    val requestId: String,
)

/**
 * Parses an explicit Tasker / MacroDroid / Modes & Routines intent to open and play a playlist
 * by its displayed name. Rejects missing names or duplicate request IDs so repeated broadcasts
 * or configuration changes never restart playback unexpectedly.
 */
internal object PlaylistIntentParser {
    private val seenRequestIds = LinkedHashSet<String>()
    private const val MAX_SEEN = 64

    fun parse(
        action: String?,
        playlistName: String?,
        requestId: String?,
        deduplicate: Boolean = true,
    ): PlaylistOpenRequest? {
        if (action != ACTION_OPEN_PLAYLIST) return null
        val name = playlistName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val id = requestId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (deduplicate && !rememberRequest(id)) return null
        return PlaylistOpenRequest(name, id)
    }

    fun parseIntent(
        context: Context,
        intent: Intent?,
    ): PlaylistOpenRequest? {
        if (intent == null) return null
        val request =
            parse(
                action = intent.action,
                playlistName = intent.getStringExtra(EXTRA_PLAYLIST_NAME),
                requestId = intent.getStringExtra(EXTRA_REQUEST_ID),
                deduplicate = false,
            ) ?: return null
        if (!rememberPersistedRequest(context, request.requestId)) return null
        return request
    }

    @Synchronized
    private fun rememberPersistedRequest(
        context: Context,
        id: String,
    ): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored =
            prefs
                .getString(KEY_SEEN_IDS, "")
                .orEmpty()
                .split('\n')
                .filter { it.isNotEmpty() }
                .toCollection(LinkedHashSet())
        if (!stored.add(id)) return false
        while (stored.size > MAX_SEEN) {
            stored.remove(stored.first())
        }
        prefs.edit().putString(KEY_SEEN_IDS, stored.joinToString("\n")).apply()
        return true
    }

    private const val PREFS_NAME = "ag_player_automation"
    private const val KEY_SEEN_IDS = "seen_playlist_request_ids"

    @Synchronized
    private fun rememberRequest(id: String): Boolean {
        if (!seenRequestIds.add(id)) return false
        while (seenRequestIds.size > MAX_SEEN) {
            val oldest = seenRequestIds.first()
            seenRequestIds.remove(oldest)
        }
        return true
    }

    @Synchronized
    internal fun resetForTest() {
        seenRequestIds.clear()
    }
}

/**
 * Forwards an explicit `OPEN_PLAYLIST` automation intent (Tasker / MacroDroid / Routines) into
 * the same Media3 `setMediaFromSearch` playlist pipeline used by Android Auto and voice search.
 */
internal fun dispatchPlaylistIntent(
    context: Context,
    intent: Intent?,
): Boolean {
    val request = PlaylistIntentParser.parseIntent(context, intent) ?: return false
    Logger.d("PlaylistIntent", "Dispatching OPEN_PLAYLIST id=${request.requestId}")
    val searchIntent =
        Intent(ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(EXTRA_SEARCH_QUERY, request.playlistName)
            putExtra(EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/playlist")
            putExtra(EXTRA_MEDIA_PLAYLIST, request.playlistName)
        }
    return dispatchVoiceSearch(context, searchIntent)
}
