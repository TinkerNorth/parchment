// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.SHOWCASE_BORDER_DP
import mobi.parchment.showcase.ui.kit.coastalTvFocusable
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

private const val HOME_MARK_SIZE_DP: Int = 40
private const val HOME_ENGINE_MIN_DP: Int = 48
private const val HOME_PILL_CORNER_DP: Int = 20

@Composable
internal fun CoastalHomeHeader(
    engine: ShowcaseEngine,
    onCycleEngine: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current

    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = tokens.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        Row(
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { testTag = "home:header" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
        ) {
            Image(
                painter = painterResource(tokens.markDrawableRes),
                contentDescription = null,
                modifier = Modifier.size(HOME_MARK_SIZE_DP.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText("Parchment", style = typography.brandTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(
                    text = "Coastal Compose Showcase",
                    style = typography.caption,
                )
            }
        }
        HomeEnginePill(engine = engine, onClick = onCycleEngine)
    }
}

@Composable
private fun HomeEnginePill(
    engine: ShowcaseEngine,
    onClick: () -> Unit,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val audio = LocalShowcaseTvAudio.current
    val view = LocalView.current

    Box(
        modifier =
            Modifier
                .widthIn(min = HOME_ENGINE_MIN_DP.dp)
                .heightIn(min = HOME_ENGINE_MIN_DP.dp)
                .coastalTvFocusable(cornerRadius = HOME_PILL_CORNER_DP.dp)
                .clip(shapes.pill)
                .background(tokens.colors.surfaces.raised)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.pill)
                .semantics {
                    testTag = "home:engine_pill"
                    contentDescription = "Engine ${engine.label}. Tap to switch"
                }.clickable(role = Role.Button) {
                    audio.playClick(view)
                    onClick()
                }.padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = engine.label, style = typography.monoBadge, maxLines = 1, softWrap = false)
    }
}
