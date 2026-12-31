/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.server.route.page

import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseRoutesTest {
    @Test
    fun `maps YouTube 401 JSON to friendly unauthorized error`() {
        val raw = """Client request(POST https://music.youtube.com/youtubei/v1/browse) invalid: 401 . Text: "UNAUTHENTICATED""""
        val mapped = friendlyMixError(raw)
        assertNotNull(mapped)
        assertEquals(HttpStatusCode.Unauthorized, mapped!!.status)
        assertTrue(mapped.message.contains("hết hạn"))
    }

    @Test
    fun `leaves non-auth errors untouched`() {
        assertNull(friendlyMixError("Network timeout"))
        assertNull(friendlyMixError(null))
    }
}
