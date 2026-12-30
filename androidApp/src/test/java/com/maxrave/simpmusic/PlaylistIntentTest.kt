package com.maxrave.simpmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class PlaylistIntentTest {
    @Before
    fun setUp() {
        PlaylistIntentParser.resetForTest()
    }

    @Test
    fun parsesValidExplicitRequestAndRejectsDuplicateRequestId() {
        val first = PlaylistIntentParser.parse(ACTION_OPEN_PLAYLIST, " My Supermix ", "1700000001")
        assertNotNull(first)
        assertEquals("My Supermix", first?.playlistName)
        assertEquals("1700000001", first?.requestId)

        // Duplicate request ID must be rejected
        assertNull(PlaylistIntentParser.parse(ACTION_OPEN_PLAYLIST, "My Supermix", "1700000001"))

        // Fresh request ID succeeds
        assertNotNull(PlaylistIntentParser.parse(ACTION_OPEN_PLAYLIST, "My Supermix", "1700000002"))
    }

    @Test
    fun rejectsWrongActionOrBlankExtras() {
        assertNull(PlaylistIntentParser.parse("android.intent.action.VIEW", "Roadtrip", "1"))
        assertNull(PlaylistIntentParser.parse(ACTION_OPEN_PLAYLIST, "   ", "2"))
        assertNull(PlaylistIntentParser.parse(ACTION_OPEN_PLAYLIST, "Roadtrip", ""))
        assertNull(PlaylistIntentParser.parse(ACTION_OPEN_PLAYLIST, null, "3"))
    }
}
