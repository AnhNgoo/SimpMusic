/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.utils

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsProfileCodecTest {
    @Test
    fun `round-trips appearance and car settings profile cleanly`() {
        val original =
            SettingsProfile(
                titleMarquee = false,
                systemFont = true,
                textSize = "large",
                liquidGlassTint = "ocean",
                carAccentTheme = "red",
                desktopOwnVolume = true,
            )
        val encoded = SettingsProfileCodec.encode(original)
        val decoded = SettingsProfileCodec.decode(encoded)
        assertTrue(decoded.isSuccess)
        assertEquals(original, decoded.getOrThrow())
    }

    @Test
    fun `rejects unsupported schema version`() {
        val bad = """{"schema":99,"titleMarquee":true}"""
        assertTrue(SettingsProfileCodec.decode(bad).isFailure)
    }
}
