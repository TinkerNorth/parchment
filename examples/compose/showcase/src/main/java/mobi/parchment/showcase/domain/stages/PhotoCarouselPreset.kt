// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

internal enum class PhotoCarouselPreset(
    val label: String,
) {
    CENTERED_HERO("Centered Hero"),
    HERO("Hero"),
    MULTI_BROWSE("Multi-Browse"),
    UNCONTAINED("Uncontained"),
    FULL_SCREEN("Full Screen"),
    ;

    val code: String
        get() = name.lowercase()

    val testTag: String
        get() = "g2:preset_$code"

    fun next(): PhotoCarouselPreset =
        when (this) {
            HERO -> MULTI_BROWSE
            MULTI_BROWSE -> CENTERED_HERO
            CENTERED_HERO -> UNCONTAINED
            UNCONTAINED -> FULL_SCREEN
            FULL_SCREEN -> HERO
        }

    fun previous(): PhotoCarouselPreset =
        when (this) {
            HERO -> FULL_SCREEN
            MULTI_BROWSE -> HERO
            CENTERED_HERO -> MULTI_BROWSE
            UNCONTAINED -> CENTERED_HERO
            FULL_SCREEN -> UNCONTAINED
        }

    companion object {
        fun fromCode(raw: String?): PhotoCarouselPreset {
            val code =
                raw
                    ?.trim()
                    ?.lowercase()
                    ?.replace("-", "")
                    ?.replace(" ", "")
                    ?.replace("_", "")
            return entries.firstOrNull { it.code.replace("_", "") == code } ?: CENTERED_HERO
        }
    }
}
