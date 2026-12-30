package com.maxrave.simpmusic.ui.screen.other

import com.maxrave.domain.data.model.searchResult.artists.ArtistsResult
import com.maxrave.domain.data.model.searchResult.songs.SongsResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SearchOverviewTest {
    private fun song(id: String) =
        SongsResult(null, emptyList(), null, null, null, null, null, null, emptyList(), id, id, null, "")

    private fun artist(id: String) = ArtistsResult(id, id, "", "", "", "", emptyList())

    @Test
    fun topResultIsNotRepeatedInRemainingList() {
        val a = song("a")
        val b = song("b")
        val (top, rest) = splitSearchTopResult(listOf(a, b))
        assertEquals(a, top)
        assertEquals(listOf(b), rest)
    }

    @Test
    fun emptyResultsReturnNullTop() {
        val (top, rest) = splitSearchTopResult(emptyList())
        assertNull(top)
        assertEquals(emptyList(), rest)
    }

    @Test
    fun artistCanBeTopResult() {
        val x = artist("x")
        val a = song("a")
        val (top, rest) = splitSearchTopResult(listOf(x, a))
        assertEquals(x, top)
        assertEquals(listOf(a), rest)
    }
}
