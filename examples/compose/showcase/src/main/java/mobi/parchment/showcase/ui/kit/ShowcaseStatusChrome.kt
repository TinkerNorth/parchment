// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

@Composable
internal fun CoastalEmptyState(
    message: String,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Nothing to display",
    actionLabel: String = "Load Demo Data",
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(tokens.spacing.lg)
                .clip(shapes.card)
                .background(tokens.colors.surfaces.surface)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.card)
                .padding(tokens.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        BasicText(text = title, style = typography.cardTitle)
        BasicText(text = message, style = typography.body)
        CoastalChip(label = actionLabel, selected = true, tag = "action:restore", onClick = onRestore)
    }
}

@Composable
internal fun CoastalErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Unable to load content",
    actionLabel: String = "Retry",
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val semantic = tokens.colors.semantic

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(tokens.spacing.lg)
                .clip(shapes.card)
                .background(semantic.errorSurface)
                .border(SHOWCASE_BORDER_DP.dp, semantic.errorInk, shapes.card)
                .padding(tokens.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.md),
    ) {
        BasicText(text = title, style = typography.cardTitle.copy(color = semantic.errorInk))
        BasicText(text = message, style = typography.body)
        CoastalChip(label = actionLabel, selected = true, tag = "action:retry", onClick = onRetry)
    }
}

@Composable
internal fun CoastalTelemetryStatusLeaf(
    statusTag: String,
    statusProvider: () -> String,
) {
    val tokens = LocalCoastalTokens.current
    val typography = LocalCoastalTypography.current
    val shapes = LocalCoastalShapes.current
    val status by remember(statusProvider) { derivedStateOf { statusProvider() } }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shapes.badge)
                .background(tokens.colors.surfaces.canvas)
                .border(SHOWCASE_BORDER_DP.dp, tokens.colors.surfaces.outline, shapes.badge)
                .semantics(mergeDescendants = true) { testTag = statusTag }
                .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.sm),
    ) {
        BasicText(
            text = status,
            style = typography.monoBadge.copy(color = tokens.colors.ink.muted),
        )
    }
}
