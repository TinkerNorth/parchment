// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

private const val HERO_DISPLAY_SP: Int = 34
private const val BRAND_TITLE_SP: Int = 24
private const val STAGE_TITLE_SP: Int = 17
private const val EYEBROW_SP: Int = 12
private const val EYEBROW_LETTER_SPACING_EM: Float = 0.12f
private const val CARD_TITLE_SP: Int = 17
private const val BODY_SP: Int = 15
private const val SUBTITLE_SP: Int = 14
private const val CAPTION_SP: Int = 13
private const val MONO_BADGE_SP: Int = 11
private const val ATLAS_STATION_SP: Int = 11
private const val ATLAS_PLACE_SP: Int = 21
private const val ATLAS_OBSERVATION_SP: Int = 14

internal fun buildCoastalTypography(
    colors: CoastalColors,
    fonts: CoastalFonts,
    textScale: Float = 1f,
): CoastalTypography =
    CoastalTypography(
        heroDisplay = coastalStyle(Color.White, HERO_DISPLAY_SP, FontFamily.Serif, FontWeight.Normal, textScale),
        brandTitle = coastalStyle(colors.ink.text, BRAND_TITLE_SP, fonts.mono, FontWeight.SemiBold, textScale),
        stageTitle = coastalStyle(colors.ink.text, STAGE_TITLE_SP, fonts.body, FontWeight.SemiBold, textScale),
        eyebrow = coastalMonoSpacedStyle(colors.ink.accent, EYEBROW_SP, fonts.mono, textScale),
        cardTitle = coastalStyle(colors.ink.text, CARD_TITLE_SP, fonts.body, FontWeight.SemiBold, textScale),
        body = coastalStyle(colors.ink.text, BODY_SP, fonts.body, FontWeight.Normal, textScale),
        subtitle = coastalStyle(colors.ink.muted, SUBTITLE_SP, fonts.body, FontWeight.Normal, textScale),
        caption = coastalStyle(colors.ink.muted, CAPTION_SP, fonts.body, FontWeight.Normal, textScale),
        monoBadge = coastalStyle(colors.ink.accent, MONO_BADGE_SP, fonts.mono, FontWeight.SemiBold, textScale),
        atlasStation = coastalMonoSpacedStyle(colors.atlas.red, ATLAS_STATION_SP, fonts.mono, textScale),
        atlasPlace = coastalStyle(colors.atlas.ink, ATLAS_PLACE_SP, fonts.mono, FontWeight.SemiBold, textScale),
        atlasObservation =
            coastalStyle(colors.atlas.ink, ATLAS_OBSERVATION_SP, fonts.body, FontWeight.Normal, textScale),
    )

private fun coastalStyle(
    color: Color,
    sizeSp: Int,
    family: FontFamily,
    weight: FontWeight,
    textScale: Float = 1f,
): TextStyle =
    TextStyle(
        color = color,
        fontSize = (sizeSp * textScale).sp,
        fontFamily = family,
        fontWeight = weight,
    )

private fun coastalMonoSpacedStyle(
    color: Color,
    sizeSp: Int,
    monoFamily: FontFamily,
    textScale: Float = 1f,
): TextStyle =
    TextStyle(
        color = color,
        fontSize = (sizeSp * textScale).sp,
        fontFamily = monoFamily,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = EYEBROW_LETTER_SPACING_EM.em,
    )
