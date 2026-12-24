package com.opensro.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opensro.mobile.session.BotTelemetry

/**
 * Slim grip on the left edge: the only thing permanently drawn over the game.
 * Tap or swipe right to open the panel; drag vertically to move it.
 * Excluded from the system back gesture so swiping it doesn't leave the game.
 */
@Composable
fun EdgeGrip(
    running: () -> Boolean,
    onOpen: () -> Unit,
    onMove: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    Box(
        modifier = modifier
            .width(22.dp)
            .height(72.dp)
            .systemGestureExclusion()
            .pointerInput(Unit) {
                var dx = 0f
                var opened = false
                detectDragGestures(
                    onDragStart = {
                        dx = 0f
                        opened = false
                    },
                ) { change, drag ->
                    change.consume()
                    dx += drag.x
                    if (!opened && dx > 36f) {
                        opened = true
                        haptics.tap()
                        onOpen()
                    } else {
                        onMove(drag.y)
                    }
                }
            }
            .clickable(interactionSource = null, indication = null) {
                haptics.tap()
                onOpen()
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = 4.dp)
                .width(5.dp)
                .height(52.dp)
                .clip(CircleShape)
                .background(
                    if (running()) SroColors.Success.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.38f),
                ),
        )
    }
}

/** Optional, unobtrusive status at the top edge while the bot runs. */
@Composable
fun StatusPill(t: BotTelemetry, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusDot(if (t.isDead) SroColors.Danger else SroColors.Success)
            Text(
                t.stateText,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
            t.perHour(t.sessionGold)?.let {
                Text("${Format.compact(it)}/h", color = SroColors.GoldPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Shown only until the game page has loaded the first time. */
@Composable
fun BootScreen(progress: Int, botVersion: String?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF1A2431), SroColors.Background), radius = 1400f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 320.dp)) {
            Text(
                "SILKROAD",
                style = MaterialTheme.typography.labelMedium,
                color = SroColors.GoldPrimary.copy(alpha = 0.8f),
                letterSpacing = 6.sp,
            )
            Text(
                "SroEM",
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                color = SroColors.TextPrimary,
            )
            Text(
                "Thank you, OpenSRO, for the open-source engine!",
                style = MaterialTheme.typography.bodySmall,
                color = SroColors.GoldPrimary,
            )
            Spacer(Modifier.height(28.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0, 100) / 100f },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = SroColors.GoldPrimary,
                trackColor = Color.White.copy(alpha = 0.08f),
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(12.dp))
            Text(
                if (botVersion != null) "Loading game · NIX $botVersion ready" else "Loading game",
                style = MaterialTheme.typography.bodySmall,
                color = SroColors.TextMuted,
            )
        }
    }
}

/** Full-screen recovery card for load failures and crash loops. */
@Composable
fun RecoveryScreen(
    title: String,
    detail: String,
    retryInSeconds: Int?,
    onRetry: () -> Unit,
    onOpenPanel: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SroColors.Background.copy(alpha = 0.94f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = SroColors.Surface,
            modifier = Modifier.widthIn(max = 440.dp).padding(24.dp),
        ) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = SroColors.TextPrimary)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = SroColors.TextMuted)
                if (retryInSeconds != null) {
                    Text("Retrying in ${retryInSeconds}s…", style = MaterialTheme.typography.bodySmall, color = SroColors.GoldPrimary)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(onClick = onOpenPanel) { Text("Settings", color = SroColors.TextPrimary) }
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = SroColors.GoldPrimary, contentColor = Color(0xFF1B1405)),
                    ) { Text("Retry now") }
                }
            }
        }
    }
}
