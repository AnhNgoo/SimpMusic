/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Nhạc Nhẽo by baotrq (language-first lyrics selection, 3d40725).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.viewModel

import com.maxrave.domain.data.model.metadata.Line

/**
 * Ranks how well a lyrics candidate matches the script/language suggested by the song title:
 * - `2`: title has Vietnamese diacritics and lyrics also carry Vietnamese diacritics
 * - `1`: neutral / consistent script (Latin title with Latin lyrics, or CJK title with CJK lyrics)
 * - `0`: script mismatch (e.g. Vietnamese/Latin title receiving mostly CJK/Hangul/Kana lyrics,
 *        or Vietnamese-diacritic title receiving unaccented lyrics while another source has accents)
 */
internal fun lyricsLanguageScore(
    title: String,
    lines: List<Line>?,
): Int {
    val sample = lines.orEmpty().take(24).joinToString(" ") { it.words }
    if (sample.isBlank()) return 1
    val titleHasVi = hasVietnameseDiacritics(title)
    val titleHasCjk = cjkCharRatio(title) > 0.1f
    val sampleHasVi = hasVietnameseDiacritics(sample)
    val sampleCjkRatio = cjkCharRatio(sample)
    return when {
        titleHasVi && sampleHasVi -> 2
        titleHasVi && sampleCjkRatio > 0.35f -> 0
        titleHasVi -> 1
        !titleHasCjk && sampleCjkRatio > 0.45f -> 0
        else -> 1
    }
}

/** True when [candidate] should replace [current] using language-first, then sync rank. */
internal fun isBetterLyricsCandidate(
    title: String,
    candidateLines: List<Line>?,
    candidateSyncRank: Int,
    currentLines: List<Line>?,
    currentSyncRank: Int,
): Boolean {
    val candidateLang = lyricsLanguageScore(title, candidateLines)
    val currentLang = lyricsLanguageScore(title, currentLines)
    return if (candidateLang != currentLang) {
        candidateLang > currentLang
    } else {
        candidateSyncRank > currentSyncRank
    }
}

private const val VIETNAMESE_CHARS =
    "àáảãạăằắẳẵặâầấẩẫậđèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ"

internal fun titleNeedsVi(title: String): Boolean = hasVietnameseDiacritics(title)

private fun hasVietnameseDiacritics(text: String): Boolean =
    text.any { it.lowercaseChar() in VIETNAMESE_CHARS }

private fun cjkCharRatio(text: String): Float {
    var letters = 0
    var cjk = 0
    for (ch in text) {
        if (!ch.isLetter()) continue
        letters++
        val code = ch.code
        if (code in 0x3040..0x30FF || code in 0x3400..0x9FFF || code in 0xAC00..0xD7AF) {
            cjk++
        }
    }
    return if (letters == 0) 0f else cjk.toFloat() / letters
}
