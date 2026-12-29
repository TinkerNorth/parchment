// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.studio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import mobi.parchment.showcase.domain.CUSTOM_STUDIO_DEFAULT_COLUMNS
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioSnap
import mobi.parchment.showcase.ui.kit.CoastalBadgePill
import mobi.parchment.showcase.ui.kit.CoastalChip
import mobi.parchment.showcase.ui.kit.CoastalWrapRow
import mobi.parchment.showcase.ui.kit.StudioPresentation
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography

@Immutable
internal data class StudioControlCallbacks(
    val onSelectLayout: (CustomStudioLayout) -> Unit,
    val onToggleAxis: () -> Unit,
    val onToggleCircular: () -> Unit,
    val onToggleSnap: () -> Unit,
    val onSelectSnap: (CustomStudioSnap) -> Unit,
    val onCycleColumns: () -> Unit,
    val onCycleSpacing: () -> Unit,
    val onToggleReverse: () -> Unit,
    val onToggleDividers: () -> Unit,
    val onToggleReducedMotion: () -> Unit,
)

@Immutable
internal object StudioControlsParts {
    @Composable
    fun LayoutBar(
        activeLayout: CustomStudioLayout,
        useCanonicalTags: Boolean,
        onSelectLayout: (CustomStudioLayout) -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LayoutChips(activeLayout, useCanonicalTags, onSelectLayout)
        }
    }

    @Composable
    fun ConfigSummaryStrip(config: StudioPresentation) {
        val tokens = LocalCoastalTokens.current
        val snapLabel =
            when (config.snap) {
                CustomStudioSnap.NONE -> "FREE SCROLL"
                CustomStudioSnap.START -> "START SNAP"
                CustomStudioSnap.CENTER -> "CENTER SNAP"
                CustomStudioSnap.END -> "END SNAP"
            }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = tokens.spacing.lg, vertical = tokens.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            CoastalBadgePill(label = config.orientation.label.uppercase())
            CoastalBadgePill(label = if (config.circular) "CIRCULAR" else "FINITE")
            CoastalBadgePill(label = snapLabel)
            CoastalBadgePill(label = "${config.columns} COLS")
            CoastalBadgePill(label = "${config.spacingDp}DP GAP")
            if (config.reverseLayout) CoastalBadgePill(label = "REVERSED")
            if (config.showDividers) CoastalBadgePill(label = "DIVIDERS")
            if (config.reducedMotion) CoastalBadgePill(label = "REDUCED MOTION")
        }
    }

    @Composable
    fun ControlsContent(
        config: StudioPresentation,
        callbacks: StudioControlCallbacks,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current

        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
                BasicText(text = "LAYOUT", style = typography.eyebrow)
                CoastalWrapRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                ) {
                    LayoutChips(config.layout, useCanonicalTags = true, onSelectLayout = callbacks.onSelectLayout)
                }
            }
            BehaviorChips(config, callbacks)
        }
    }

    @Composable
    private fun LayoutChips(
        activeLayout: CustomStudioLayout,
        useCanonicalTags: Boolean,
        onSelectLayout: (CustomStudioLayout) -> Unit,
    ) {
        val prefix = if (useCanonicalTags) "custom:layout_" else "custom:stage_layout_"
        for (candidate in CustomStudioLayout.entries) {
            CoastalChip(
                label = candidate.label,
                selected = activeLayout == candidate,
                tag = "$prefix${candidate.code}",
                onClick = { onSelectLayout(candidate) },
            )
        }
    }

    @Composable
    private fun BehaviorChips(
        config: StudioPresentation,
        callbacks: StudioControlCallbacks,
    ) {
        val tokens = LocalCoastalTokens.current
        val typography = LocalCoastalTypography.current

        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm)) {
            BasicText(text = "BEHAVIOR & SPACING", style = typography.eyebrow)
            CoastalWrapRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
            ) {
                AxisAndSnapChips(config, callbacks)
                OptionToggleChips(config, callbacks)
            }
        }
    }

    @Composable
    private fun AxisAndSnapChips(
        config: StudioPresentation,
        callbacks: StudioControlCallbacks,
    ) {
        val isHorizontal = config.horizontal
        CoastalChip(
            label = if (isHorizontal) "Axis: Horizontal" else "Axis: Vertical",
            selected = isHorizontal,
            tag = "custom:axis_toggle",
            onClick = callbacks.onToggleAxis,
        )
        CoastalChip(
            label = if (config.circular) "Wrap: Circular" else "Wrap: Finite",
            selected = config.circular,
            tag = "custom:circular_toggle",
            onClick = callbacks.onToggleCircular,
        )
        CoastalChip(
            label = "Snap: ${config.snap.label}",
            selected = config.snap == CustomStudioSnap.CENTER,
            tag = "custom:snap_toggle",
            onClick = callbacks.onToggleSnap,
        )
        CoastalChip(
            label = "Snap: Start",
            selected = config.snap == CustomStudioSnap.START,
            tag = "custom:snap_start",
            onClick = { callbacks.onSelectSnap(CustomStudioSnap.START) },
        )
        CoastalChip(
            label = "Snap: End",
            selected = config.snap == CustomStudioSnap.END,
            tag = "custom:snap_end",
            onClick = { callbacks.onSelectSnap(CustomStudioSnap.END) },
        )
    }

    @Composable
    private fun OptionToggleChips(
        config: StudioPresentation,
        callbacks: StudioControlCallbacks,
    ) {
        CoastalChip(
            label = "Cols: ${config.columns}",
            selected = config.columns != CUSTOM_STUDIO_DEFAULT_COLUMNS,
            tag = "custom:columns_toggle",
            onClick = callbacks.onCycleColumns,
        )
        CoastalChip(
            label = "Spacing: ${config.spacingDp}dp",
            selected = config.spacingDp > 0,
            tag = "custom:spacing_toggle",
            onClick = callbacks.onCycleSpacing,
        )
        CoastalChip(
            label = "Reverse",
            selected = config.reverseLayout,
            tag = "custom:reverse_toggle",
            onClick = callbacks.onToggleReverse,
        )
        CoastalChip(
            label = "Dividers",
            selected = config.showDividers,
            tag = "custom:dividers_toggle",
            onClick = callbacks.onToggleDividers,
        )
        CoastalChip(
            label = "Reduced Motion",
            selected = config.reducedMotion,
            tag = "custom:reduced_motion_toggle",
            onClick = callbacks.onToggleReducedMotion,
        )
    }
}
