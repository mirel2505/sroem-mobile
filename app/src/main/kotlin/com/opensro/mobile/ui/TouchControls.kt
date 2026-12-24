package com.opensro.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opensro.mobile.input.SroKey
import com.opensro.mobile.input.SroKeys

// Optional touch controls (off by default). Moved unchanged from the v1.2 shell.

@Composable
internal fun QuickHotbarOverlay(
    opacity: Float,
    onTapKey: (SroKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeBarIndex by remember { mutableIntStateOf(0) }
    var secondHalfPage by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier) {
        val showAllTen = maxWidth >= 600.dp
        val visibleSlots = if (showAllTen) {
            SroKeys.HOTBAR_SLOTS
        } else if (secondHalfPage) {
            SroKeys.HOTBAR_SLOTS.subList(5, 10)
        } else {
            SroKeys.HOTBAR_SLOTS.subList(0, 5)
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SroColors.Surface.copy(alpha = opacity),
            border = BorderStroke(1.dp, SroColors.GoldDim.copy(alpha = 0.7f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SroKeys.HOTBAR_PAGES.forEachIndexed { index, pageKey ->
                    val selected = index == activeBarIndex
                    OverlayKeyChip(
                        label = pageKey.shortLabel,
                        selected = selected,
                        onTap = {
                            activeBarIndex = index
                            onTapKey(pageKey)
                        },
                    )
                }

                if (!showAllTen) {
                    OverlayKeyChip(
                        label = if (secondHalfPage) "6–0" else "1–5",
                        selected = true,
                        onTap = { secondHalfPage = !secondHalfPage },
                    )
                }

                Spacer(modifier = Modifier.width(2.dp))

                visibleSlots.forEach { slotKey ->
                    OverlayKeyChip(
                        label = slotKey.shortLabel,
                        selected = false,
                        onTap = { onTapKey(slotKey) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SideShortcutsOverlay(
    opacity: Float,
    onTapKey: (SroKey) -> Unit,
    onHoldKey: (SroKey, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tapRows: List<Pair<SroKey, SroKey>> = remember {
        listOf(
            SroKeys.PICKUP to SroKeys.BERSERK,
            SroKeys.SIT to SroKeys.INVENTORY,
            SroKeys.SKILLS to SroKeys.WORLD_MAP,
            SroKeys.CHAT to SroKeys.ESCAPE,
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SroColors.Surface.copy(alpha = opacity),
        border = BorderStroke(1.dp, SroColors.GoldDim.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tapRows.forEach { (left, right) ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OverlayActionPill(
                        title = left.label,
                        onTap = { onTapKey(left) },
                    )
                    OverlayActionPill(
                        title = right.label,
                        onTap = { onTapKey(right) },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HoldableActionPill(
                    key = SroKeys.DROP_NAMES,
                    onHoldChange = { down -> onHoldKey(SroKeys.DROP_NAMES, down) },
                )
                HoldableActionPill(
                    key = SroKeys.HIDE_PLAYERS,
                    onHoldChange = { down -> onHoldKey(SroKeys.HIDE_PLAYERS, down) },
                )
            }
        }
    }
}

@Composable
private fun OverlayKeyChip(
    label: String,
    selected: Boolean,
    onTap: () -> Unit,
) {
    Surface(
        modifier = Modifier.clickable(onClick = onTap),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) SroColors.GoldPrimary.copy(alpha = 0.25f) else SroColors.SurfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) SroColors.GoldPrimary else SroColors.GoldDim.copy(alpha = 0.55f),
        ),
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 34.dp)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (selected) SroColors.GoldPrimary else SroColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun OverlayActionPill(
    title: String,
    onTap: () -> Unit,
) {
    Surface(
        modifier = Modifier.clickable(onClick = onTap),
        shape = RoundedCornerShape(8.dp),
        color = SroColors.SurfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, SroColors.GoldDim.copy(alpha = 0.5f)),
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .padding(vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                color = SroColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun HoldableActionPill(
    key: SroKey,
    onHoldChange: (Boolean) -> Unit,
) {
    var held by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.pointerInput(key) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                held = true
                onHoldChange(true)
                waitForUpOrCancellation()
                held = false
                onHoldChange(false)
            }
        },
        shape = RoundedCornerShape(8.dp),
        color = if (held) SroColors.GoldPrimary.copy(alpha = 0.30f) else SroColors.SurfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(
            width = 1.dp,
            color = if (held) SroColors.GoldPrimary else SroColors.IceSecondary.copy(alpha = 0.5f),
        ),
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .padding(vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = key.label,
                color = if (held) SroColors.GoldPrimary else SroColors.IceSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

