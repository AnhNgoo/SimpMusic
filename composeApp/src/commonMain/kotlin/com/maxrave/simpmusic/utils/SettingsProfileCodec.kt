/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on ShiroiKuma Ongaku Otsu (1cefa34 / af2f5a1 / 77d946c).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.utils

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Portable, non-sensitive appearance and car-mode settings profile (no cookies, tokens, or keys).
 */
@Serializable
data class SettingsProfile(
    val schema: Int = 1,
    val titleMarquee: Boolean = true,
    val systemFont: Boolean = false,
    val textSize: String = "default",
    val liquidGlassTint: String = "default",
    val carAccentTheme: String = "cyan",
    val desktopOwnVolume: Boolean = false,
)

object SettingsProfileCodec {
    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

    fun encode(profile: SettingsProfile): String = json.encodeToString(SettingsProfile.serializer(), profile)

    fun decode(raw: String): Result<SettingsProfile> =
        runCatching {
            val parsed = json.decodeFromString(SettingsProfile.serializer(), raw)
            require(parsed.schema == 1) { "Unsupported settings profile schema: ${parsed.schema}" }
            parsed
        }
}
