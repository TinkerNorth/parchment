// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp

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
internal data class CoastalColors(
    val surfaces: CoastalSurfaceColors,
    val ink: CoastalInkColors,
    val atlas: CoastalAtlasColors,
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

internal val LocalCoastalTokens: ProvidableCompositionLocal<CoastalTokens?> =
    compositionLocalOf { null }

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
    return remember(surfaces, ink, atlas) {
        CoastalColors(
            surfaces = surfaces,
            ink = ink,
            atlas = atlas,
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
