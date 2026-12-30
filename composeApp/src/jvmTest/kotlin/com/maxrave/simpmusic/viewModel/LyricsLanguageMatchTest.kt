package com.maxrave.simpmusic.viewModel

import com.maxrave.domain.data.model.metadata.Line
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricsLanguageMatchTest {
    private fun lines(vararg texts: String) = texts.map { Line(endTimeMs = "0", startTimeMs = "0", words = it) }

    @Test
    fun vietnameseTitlePrefersVietnameseDiacriticsOverUnaccentedOrCjk() {
        val title = "Chúng Ta Của Hiện Tại"
        val vi = lines("Em ơi đừng khóc nữa", "Chuyện mình đã qua rồi")
        val plain = lines("Em oi dung khoc nua", "Chuyen minh da qua roi")
        val cjk = lines("我们现在的故事", "不要再哭泣")
        assertEquals(2, lyricsLanguageScore(title, vi))
        assertEquals(1, lyricsLanguageScore(title, plain))
        assertEquals(0, lyricsLanguageScore(title, cjk))
        assertTrue(isBetterLyricsCandidate(title, vi, 1, cjk, 2))
        assertFalse(isBetterLyricsCandidate(title, cjk, 2, vi, 1))
    }

    @Test
    fun sameLanguageFallsBackToSyncRank() {
        val title = "Shape of You"
        val a = lines("The club isn't the best place")
        val b = lines("The club isn't the best place")
        assertTrue(isBetterLyricsCandidate(title, b, 2, a, 1))
        assertFalse(isBetterLyricsCandidate(title, a, 1, b, 2))
    }

    @Test
    fun latinTitlePenalizesCjkTranslation() {
        val title = "Blinding Lights"
        val en = lines("I've been tryna call", "I've been on my own for long enough")
        val zh = lines("我一直在打电话", "我已经独自待了很久")
        assertEquals(1, lyricsLanguageScore(title, en))
        assertEquals(0, lyricsLanguageScore(title, zh))
        assertTrue(isBetterLyricsCandidate(title, en, 1, zh, 2))
    }
}
