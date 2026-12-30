package com.maxrave.simpmusic.ui.component.queue

import com.maxrave.domain.data.model.browse.album.Track
import com.maxrave.domain.mediaservice.handler.PlaylistType
import com.maxrave.domain.mediaservice.handler.QueueData
import kotlin.test.Test
import kotlin.test.assertEquals

class QueueListHistoryTest {
    private fun track(id: String, rowId: Long) =
        Track(
            album = null,
            artists = emptyList(),
            duration = null,
            durationSeconds = null,
            isAvailable = true,
            isExplicit = false,
            likeStatus = null,
            thumbnails = null,
            title = id,
            videoId = id,
            videoType = null,
            category = null,
            feedbackTokens = null,
            resultType = null,
            year = null,
            rowId = rowId,
        )

    @Test
    fun previousAtReturnsTracksBeforeCurrentWithoutDroppingThem() {
        val list = listOf(track("a", 1L), track("b", 2L), track("c", 3L), track("d", 4L))
        val data =
            QueueData.Data(
                listTracks = list,
                firstPlayedTrack = list[0],
                playlistId = "PL1",
                playlistName = "Test",
                playlistType = PlaylistType.PLAYLIST,
                playingRowId = 3L,
            )
        assertEquals(listOf("a", "b"), data.previousAt(0).map { it.videoId })
        assertEquals(listOf("d"), data.upcomingAt(0).map { it.videoId })
    }

    @Test
    fun previousAtReturnsEmptyAtFirstTrack() {
        val list = listOf(track("a", 1L), track("b", 2L))
        val data =
            QueueData.Data(
                listTracks = list,
                firstPlayedTrack = list[0],
                playlistId = "PL1",
                playlistName = "Test",
                playlistType = PlaylistType.PLAYLIST,
                playingRowId = 1L,
            )
        assertEquals(emptyList(), data.previousAt(0))
    }
}
