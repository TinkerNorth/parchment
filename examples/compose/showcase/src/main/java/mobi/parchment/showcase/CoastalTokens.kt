// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

private const val SHAPE_SHEET_TOP_DP: Int = 20
private const val SHAPE_THUMBNAIL_DP: Int = 10
private const val SHAPE_PILL_DP: Int = 20
private const val SHAPE_ATLAS_NOTE_DP: Int = 6
private const val SHAPE_BADGE_DP: Int = 8

private const val SCRIM_TOP_HEX: Long = 0x00060A12
private const val SCRIM_MID_HEX: Long = 0xC3060A12
private const val SCRIM_BOTTOM_HEX: Long = 0xF0060A12

private const val FALLBACK_SPACE_XS_DP: Int = 4
private const val FALLBACK_SPACE_SM_DP: Int = 8
private const val FALLBACK_SPACE_MD_DP: Int = 12
private const val FALLBACK_SPACE_LG_DP: Int = 16
private const val FALLBACK_SPACE_XL_DP: Int = 24
private const val FALLBACK_CARD_RADIUS_DP: Int = 16

@Immutable
internal data class CoastalSurfaceColors(
    val canvas: Color,
    val surface: Color,
    val raised: Color,
    val outline: Color,
    val focus: Color,
)

@Immutable
internal data class CoastalInkColors(
    val text: Color,
    val muted: Color,
    val accent: Color,
    val gold: Color,
    val onAccent: Color,
)

@Immutable
internal data class CoastalAtlasColors(
    val ink: Color,
    val paper: Color,
    val red: Color,
    val legend: Color,
)

@Immutable
internal data class CoastalSemanticColors(
    val errorSurface: Color,
    val errorInk: Color,
    val likeSurface: Color,
    val likeInk: Color,
    val nopeSurface: Color,
    val nopeInk: Color,
    val superLikeSurface: Color,
    val superLikeInk: Color,
    val scrimBrush: Brush,
    val placeholderBrush: Brush,
)

@Immutable
internal data class CoastalColors(
    val surfaces: CoastalSurfaceColors,
    val ink: CoastalInkColors,
    val atlas: CoastalAtlasColors,
    val semantic: CoastalSemanticColors,
)

@Immutable
internal data class CoastalSpacing(
    val xs: Dp,
    val sm: Dp,
    val md: Dp,
    val lg: Dp,
    val xl: Dp,
    val cardRadius: Dp,
)

@Immutable
internal data class CoastalFonts(
    val body: FontFamily,
    val mono: FontFamily,
)

@Immutable
internal data class CoastalAtlasPrints(
    val light: Int,
    val arch: Int,
    val spruce: Int,
    val wharf: Int,
    val stacks: Int,
    val pool: Int,
)

@Immutable
internal data class CoastalTypography(
    val heroDisplay: TextStyle,
    val brandTitle: TextStyle,
    val stageTitle: TextStyle,
    val eyebrow: TextStyle,
    val cardTitle: TextStyle,
    val body: TextStyle,
    val subtitle: TextStyle,
    val caption: TextStyle,
    val monoBadge: TextStyle,
    val atlasStation: TextStyle,
    val atlasPlace: TextStyle,
    val atlasObservation: TextStyle,
)

@Immutable
internal data class CoastalShapes(
    val card: RoundedCornerShape,
    val sheetTop: RoundedCornerShape,
    val thumbnail: RoundedCornerShape,
    val pill: RoundedCornerShape,
    val atlasNote: RoundedCornerShape,
    val badge: RoundedCornerShape,
)

@Immutable
internal data class CoastalTokens(
    val colors: CoastalColors,
    val spacing: CoastalSpacing,
    val fonts: CoastalFonts,
    val markDrawableRes: Int,
    val atlasPrints: CoastalAtlasPrints,
)

private val defaultCoastalFonts: CoastalFonts =
    CoastalFonts(
        body =
            FontFamily(
                Font(R.font.inter_regular, FontWeight.Normal),
                Font(R.font.inter_semibold, FontWeight.SemiBold),
            ),
        mono = FontFamily(Font(R.font.roboto_mono_semibold, FontWeight.SemiBold)),
    )

private val defaultCoastalAtlasPrints: CoastalAtlasPrints =
    CoastalAtlasPrints(
        light = R.drawable.atlas_light,
        arch = R.drawable.atlas_arch,
        spruce = R.drawable.atlas_spruce,
        wharf = R.drawable.atlas_wharf,
        stacks = R.drawable.atlas_stacks,
        pool = R.drawable.atlas_pool,
    )

private val fallbackCoastalColors: CoastalColors =
    CoastalColors(
        surfaces =
            CoastalSurfaceColors(
                canvas = Color(COASTAL_CANVAS_HEX),
                surface = Color(COASTAL_SURFACE_HEX),
                raised = Color(COASTAL_RAISED_HEX),
                outline = Color(COASTAL_OUTLINE_HEX),
                focus = Color(COASTAL_FOCUS_HEX),
            ),
        ink =
            CoastalInkColors(
                text = Color(COASTAL_TEXT_HEX),
                muted = Color(COASTAL_MUTED_HEX),
                accent = Color(COASTAL_ACCENT_HEX),
                gold = Color(COASTAL_GOLD_HEX),
                onAccent = Color(COASTAL_CANVAS_HEX),
            ),
        atlas =
            CoastalAtlasColors(
                ink = Color(COASTAL_ATLAS_INK_HEX),
                paper = Color(COASTAL_ATLAS_PAPER_HEX),
                red = Color(COASTAL_ATLAS_RED_HEX),
                legend = Color(COASTAL_ATLAS_LEGEND_HEX),
            ),
        semantic = buildCoastalSemanticColors(Color(COASTAL_OUTLINE_HEX), Color(COASTAL_ATLAS_INK_HEX)),
    )

private val fallbackCoastalTokens: CoastalTokens =
    CoastalTokens(
        colors = fallbackCoastalColors,
        spacing =
            CoastalSpacing(
                xs = FALLBACK_SPACE_XS_DP.dp,
                sm = FALLBACK_SPACE_SM_DP.dp,
                md = FALLBACK_SPACE_MD_DP.dp,
                lg = FALLBACK_SPACE_LG_DP.dp,
                xl = FALLBACK_SPACE_XL_DP.dp,
                cardRadius = FALLBACK_CARD_RADIUS_DP.dp,
            ),
        fonts = defaultCoastalFonts,
        markDrawableRes = R.drawable.parchment_mark,
        atlasPrints = defaultCoastalAtlasPrints,
    )

private val fallbackCoastalTypography: CoastalTypography =
    buildCoastalTypography(fallbackCoastalColors, defaultCoastalFonts)

private val fallbackCoastalShapes: CoastalShapes =
    buildCoastalShapes(FALLBACK_CARD_RADIUS_DP.dp)

internal val LocalCoastalTokens: ProvidableCompositionLocal<CoastalTokens> =
    staticCompositionLocalOf { fallbackCoastalTokens }

internal val LocalCoastalTypography: ProvidableCompositionLocal<CoastalTypography> =
    staticCompositionLocalOf { fallbackCoastalTypography }

internal val LocalCoastalShapes: ProvidableCompositionLocal<CoastalShapes> =
    staticCompositionLocalOf { fallbackCoastalShapes }

@Composable
internal fun rememberCoastalTokens(): CoastalTokens {
    val colors = rememberCoastalColors()
    val spacing = rememberCoastalSpacing()
    return remember(colors, spacing) {
        CoastalTokens(
            colors = colors,
            spacing = spacing,
            fonts = defaultCoastalFonts,
            markDrawableRes = R.drawable.parchment_mark,
            atlasPrints = defaultCoastalAtlasPrints,
        )
    }
}

@Composable
internal fun rememberCoastalTypography(
    tokens: CoastalTokens,
    textScale: Float = 1f,
): CoastalTypography =
    remember(tokens.colors, tokens.fonts, textScale) {
        buildCoastalTypography(tokens.colors, tokens.fonts, textScale)
    }

@Composable
internal fun rememberCoastalShapes(tokens: CoastalTokens): CoastalShapes =
    remember(tokens.spacing.cardRadius) {
        buildCoastalShapes(tokens.spacing.cardRadius)
    }

@Composable
private fun rememberCoastalColors(): CoastalColors {
    val surfaces =
        CoastalSurfaceColors(
            canvas = colorResource(R.color.coastal_canvas),
            surface = colorResource(R.color.coastal_surface),
            raised = colorResource(R.color.coastal_raised),
            outline = colorResource(R.color.coastal_outline),
            focus = colorResource(R.color.coastal_focus),
        )
    val ink =
        CoastalInkColors(
            text = colorResource(R.color.coastal_text),
            muted = colorResource(R.color.coastal_muted),
            accent = colorResource(R.color.coastal_accent),
            gold = colorResource(R.color.coastal_gold),
            onAccent = colorResource(R.color.coastal_on_accent),
        )
    val atlas =
        CoastalAtlasColors(
            ink = colorResource(R.color.coastal_atlas_ink),
            paper = colorResource(R.color.coastal_atlas_paper),
            red = colorResource(R.color.coastal_atlas_red),
            legend = colorResource(R.color.coastal_atlas_legend),
        )
    val semantic =
        CoastalSemanticColors(
            errorSurface = colorResource(R.color.coastal_error_surface),
            errorInk = colorResource(R.color.coastal_error_ink),
            likeSurface = colorResource(R.color.coastal_like_surface),
            likeInk = colorResource(R.color.coastal_like_ink),
            nopeSurface = colorResource(R.color.coastal_nope_surface),
            nopeInk = colorResource(R.color.coastal_nope_ink),
            superLikeSurface = colorResource(R.color.coastal_super_surface),
            superLikeInk = colorResource(R.color.coastal_super_ink),
            scrimBrush =
                Brush.verticalGradient(
                    colors =
                        listOf(
                            colorResource(R.color.coastal_scrim_top),
                            colorResource(R.color.coastal_scrim_mid),
                            colorResource(R.color.coastal_scrim_bottom),
                        ),
                ),
            placeholderBrush = Brush.verticalGradient(colors = listOf(surfaces.outline, atlas.ink)),
        )
    return remember(surfaces, ink, atlas, semantic) {
        CoastalColors(
            surfaces = surfaces,
            ink = ink,
            atlas = atlas,
            semantic = semantic,
        )
    }
}

@Composable
private fun rememberCoastalSpacing(): CoastalSpacing {
    val xs = dimensionResource(R.dimen.coastal_space_xs)
    val sm = dimensionResource(R.dimen.coastal_space_sm)
    val md = dimensionResource(R.dimen.coastal_space_md)
    val lg = dimensionResource(R.dimen.coastal_space_lg)
    val xl = dimensionResource(R.dimen.coastal_space_xl)
    val cardRadius = dimensionResource(R.dimen.coastal_radius_card)
    return remember(xs, sm, md, lg, xl, cardRadius) {
        CoastalSpacing(
            xs = xs,
            sm = sm,
            md = md,
            lg = lg,
            xl = xl,
            cardRadius = cardRadius,
        )
    }
}

private fun buildCoastalSemanticColors(
    outline: Color,
    atlasInk: Color,
): CoastalSemanticColors =
    CoastalSemanticColors(
        errorSurface = Color(COASTAL_ERROR_SURFACE_HEX),
        errorInk = Color(COASTAL_ERROR_INK_HEX),
        likeSurface = Color(COASTAL_LIKE_SURFACE_HEX),
        likeInk = Color(COASTAL_LIKE_INK_HEX),
        nopeSurface = Color(COASTAL_NOPE_SURFACE_HEX),
        nopeInk = Color(COASTAL_NOPE_INK_HEX),
        superLikeSurface = Color(COASTAL_SUPER_SURFACE_HEX),
        superLikeInk = Color(COASTAL_SUPER_INK_HEX),
        scrimBrush =
            Brush.verticalGradient(
                colors = listOf(Color(SCRIM_TOP_HEX), Color(SCRIM_MID_HEX), Color(SCRIM_BOTTOM_HEX)),
            ),
        placeholderBrush = Brush.verticalGradient(colors = listOf(outline, atlasInk)),
    )

private fun buildCoastalTypography(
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

private fun buildCoastalShapes(cardRadius: Dp): CoastalShapes =
    CoastalShapes(
        card = RoundedCornerShape(cardRadius),
        sheetTop = RoundedCornerShape(topStart = SHAPE_SHEET_TOP_DP.dp, topEnd = SHAPE_SHEET_TOP_DP.dp),
        thumbnail = RoundedCornerShape(SHAPE_THUMBNAIL_DP.dp),
        pill = RoundedCornerShape(SHAPE_PILL_DP.dp),
        atlasNote = RoundedCornerShape(SHAPE_ATLAS_NOTE_DP.dp),
        badge = RoundedCornerShape(SHAPE_BADGE_DP.dp),
    )
