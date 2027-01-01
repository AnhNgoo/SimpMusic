package com.maxrave.simpmusic.ui.screen.player.content

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CrossfadeEffectsTest {
    private val songA = DeckSong(key = "a", coverUrl = "https://img/a.jpg")
    private val songB = DeckSong(key = "b", coverUrl = "https://img/b.jpg")
    private val songB2 = DeckSong(key = "b", coverUrl = "https://img/b.jpg")
    private val songDupUrl = DeckSong(key = "c", coverUrl = "https://img/b.jpg")
    private val songNoCover = DeckSong(key = "d", coverUrl = null)

    @Test
    fun `pairs previous and current right after track switch`() {
        val pair =
            selectDistinctCrossfadePair(
                current = songB,
                previous = songA,
                fallbackPrev = null,
                fallbackNext = null,
                justChanged = true,
            )
        assertEquals(songA to songB, pair)
    }

    @Test
    fun `pairs current and next when announcement arrives before switch`() {
        val pair =
            selectDistinctCrossfadePair(
                current = songA,
                previous = null,
                fallbackPrev = null,
                fallbackNext = songB,
                justChanged = false,
            )
        assertEquals(songA to songB, pair)
    }

    @Test
    fun `never emits duplicate same song or duplicate cover url`() {
        assertNull(
            selectDistinctCrossfadePair(
                current = songB,
                previous = songB2,
                fallbackPrev = songB2,
                fallbackNext = songB2,
                justChanged = true,
            ),
        )
        assertNull(
            selectDistinctCrossfadePair(
                current = songB,
                previous = songDupUrl,
                fallbackPrev = null,
                fallbackNext = songDupUrl,
                justChanged = true,
            ),
        )
    }

    @Test
    fun `skips tracks with missing cover url`() {
        assertNull(
            selectDistinctCrossfadePair(
                current = songA,
                previous = null,
                fallbackPrev = null,
                fallbackNext = songNoCover,
                justChanged = false,
            ),
        )
    }

    @Test
    fun `falls back to queue previous when justChanged and previous state was empty`() {
        val pair =
            selectDistinctCrossfadePair(
                current = songB,
                previous = null,
                fallbackPrev = songA,
                fallbackNext = null,
                justChanged = true,
            )
        assertEquals(songA to songB, pair)
    }

    @Test
    fun `does not jump ahead to track C when track just switched to B with stale cover A`() {
        val staleB = DeckSong(key = "b", coverUrl = songA.coverUrl)
        val songC = DeckSong(key = "c", coverUrl = "https://img/c.jpg")
        assertNull(
            selectDistinctCrossfadePair(
                current = staleB,
                previous = songA,
                fallbackPrev = null,
                fallbackNext = songC,
                justChanged = true,
            ),
        )
    }
}
