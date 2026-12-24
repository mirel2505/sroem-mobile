package com.opensro.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opensro.mobile.model.BotActionFeedback
import com.opensro.mobile.model.BotLiveStatus
import com.opensro.mobile.model.FarmSpotInfo
import com.opensro.mobile.model.FarmTownOption
import com.opensro.mobile.model.MonsterArea
import com.opensro.mobile.model.MonsterAtlasState
import com.opensro.mobile.model.MonsterInfo
import com.opensro.mobile.model.NearbyMobInfo
import kotlin.math.roundToInt

/** Gold Farm page content (spot finder + nearby monster picker), hosted inside the control panel. */
@Composable
fun GoldFarmContent(
    status: BotLiveStatus?,
    nearbyMobs: List<NearbyMobInfo>,
    spots: List<FarmSpotInfo>,
    targetLevel: Int,
    selectedTown: FarmTownOption,
    mobFilterDraft: String,
    sellGear: Boolean,
    limitLevelBand: Boolean,
    feedback: BotActionFeedback?,
    onTargetLevelChange: (Int) -> Unit,
    onTownSelected: (FarmTownOption) -> Unit,
    onMobFilterDraftChange: (String) -> Unit,
    onSellGearChange: (Boolean) -> Unit,
    onLimitLevelBandChange: (Boolean) -> Unit,
    onWalkAndFarmSpot: (FarmSpotInfo) -> Unit,
    onToggleIncludeMob: (String) -> Unit,
    onToggleExcludeMob: (String) -> Unit,
    onFarmHereForMob: (String) -> Unit,
    onClearMobFilter: () -> Unit,
    onRefresh: () -> Unit,
    monsterAtlas: MonsterAtlasState = MonsterAtlasState(),
    monsterQuery: String = "",
    monsters: List<MonsterInfo> = emptyList(),
    selectedMonster: MonsterInfo? = null,
    monsterAreas: List<MonsterArea> = emptyList(),
    onMonsterTabOpen: () -> Unit = {},
    onMonsterQueryChange: (String) -> Unit = {},
    onSelectMonster: (MonsterInfo) -> Unit = {},
    onClearMonster: () -> Unit = {},
    onHuntMonster: (MonsterArea) -> Unit = {},
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) { onMonsterTabOpen() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (status != null && !status.inWorld) {
            Text(
                text = "Log into a character to find spots and monsters.",
                style = MaterialTheme.typography.bodyMedium,
                color = SroColors.TextMuted,
            )
        }

        if (feedback != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (feedback.ok) SroColors.GoldPrimary.copy(alpha = 0.14f) else SroColors.Danger.copy(alpha = 0.16f),
            ) {
                Text(
                    text = feedback.message,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (feedback.ok) SroColors.TextPrimary else SroColors.Danger,
                )
            }
        }

        val tabs = listOf("Monster", "Spots", if (nearbyMobs.isNotEmpty()) "Nearby (${nearbyMobs.size})" else "Nearby")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { index, label ->
                SegmentedButton(
                    selected = selectedTab == index,
                    onClick = {
                        selectedTab = index
                        if (index == 0) onMonsterTabOpen()
                        if (index == 2) onRefresh()
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = SroColors.GoldPrimary.copy(alpha = 0.20f),
                        activeContentColor = SroColors.GoldPrimary,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = SroColors.TextMuted,
                        activeBorderColor = SroColors.Outline,
                        inactiveBorderColor = SroColors.Outline,
                    ),
                    label = { Text(label, fontSize = 13.sp) },
                )
            }
        }

        if (selectedTab == 0) {
            MonsterHuntTab(
                status = status,
                atlas = monsterAtlas,
                query = monsterQuery,
                monsters = monsters,
                selected = selectedMonster,
                areas = monsterAreas,
                onQueryChange = onMonsterQueryChange,
                onSelect = onSelectMonster,
                onClear = onClearMonster,
                onHunt = onHuntMonster,
                onRetry = onMonsterTabOpen,
            )
        } else if (selectedTab == 1) {
            SpotsFarmTab(
                status = status,
                spots = spots,
                targetLevel = targetLevel,
                selectedTown = selectedTown,
                mobFilterDraft = mobFilterDraft,
                sellGear = sellGear,
                limitLevelBand = limitLevelBand,
                onTargetLevelChange = onTargetLevelChange,
                onTownSelected = onTownSelected,
                onMobFilterDraftChange = onMobFilterDraftChange,
                onSellGearChange = onSellGearChange,
                onLimitLevelBandChange = onLimitLevelBandChange,
                onWalkAndFarmSpot = onWalkAndFarmSpot,
            )
        } else {
            NearbyMobsTab(
                status = status,
                nearbyMobs = nearbyMobs,
                onToggleIncludeMob = onToggleIncludeMob,
                onToggleExcludeMob = onToggleExcludeMob,
                onFarmHereForMob = onFarmHereForMob,
                onClearMobFilter = onClearMobFilter,
            )
        }
    }
}

private fun distanceText(distM: Int): String = when {
    distM < 0 -> "another area"
    distM >= 1000 -> "%.1f km".format(distM / 1000f)
    else -> "$distM m"
}

/** Pick a monster from the server's spawn atlas, then one of its best areas; the bot gets there and hunts only it. */
@Composable
private fun MonsterHuntTab(
    status: BotLiveStatus?,
    atlas: MonsterAtlasState,
    query: String,
    monsters: List<MonsterInfo>,
    selected: MonsterInfo?,
    areas: List<MonsterArea>,
    onQueryChange: (String) -> Unit,
    onSelect: (MonsterInfo) -> Unit,
    onClear: () -> Unit,
    onHunt: (MonsterArea) -> Unit,
    onRetry: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (atlas.hunting.isNotBlank()) {
            Text(
                text = "Hunting: ${atlas.hunting}" + (status?.stateText?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = SroColors.GoldPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!atlas.ready) {
            Text(
                text = when {
                    atlas.error.isNotBlank() -> atlas.error
                    else -> "Loading the monster list from the server…"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (atlas.error.isNotBlank()) SroColors.Danger else SroColors.TextMuted,
            )
            FarmCompactButton("Try again", onClick = onRetry)
            return@Column
        }
        if (selected == null) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search ${atlas.count} monsters") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SroColors.GoldPrimary,
                    unfocusedBorderColor = SroColors.GoldDim,
                    focusedTextColor = SroColors.TextPrimary,
                    unfocusedTextColor = SroColors.TextPrimary,
                ),
            )
            Text(
                text = if (query.isBlank()) "Closest to your level first. Tap one to see where it spawns." else "Tap a monster to see where it spawns.",
                style = MaterialTheme.typography.labelSmall,
                color = SroColors.TextMuted,
            )
            if (monsters.isEmpty()) {
                Text("No monster matches.", style = MaterialTheme.typography.bodySmall, color = SroColors.TextMuted)
            }
            monsters.forEach { m ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SroColors.SurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth().clickable { onSelect(m) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = m.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SroColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val lvGap = (status?.level ?: 0).let { if (it > 0) m.level - it else 0 }
                        Text(
                            text = "Lv.${m.level} · ${m.spawns} spawns",
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                lvGap >= 8 -> SroColors.Danger
                                lvGap <= -10 -> SroColors.TextMuted
                                else -> SroColors.IceSecondary
                            },
                        )
                    }
                }
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${selected.name} · Lv.${selected.level}",
                style = MaterialTheme.typography.titleSmall,
                color = SroColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            FarmCompactButton("Change", onClick = onClear)
        }
        Text(
            text = "BEST SPAWN AREAS",
            style = MaterialTheme.typography.labelMedium,
            color = SroColors.GoldPrimary,
            fontWeight = FontWeight.Bold,
        )
        if (areas.isEmpty()) {
            Text("Working out the spawn areas…", style = MaterialTheme.typography.bodySmall, color = SroColors.TextMuted)
        }
        areas.forEach { area ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SroColors.SurfaceVariant.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, if (area.index == 0) SroColors.GoldPrimary else SroColors.GoldDim.copy(alpha = 0.45f)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = (if (area.index == 0) "Best · " else "Area ${area.index + 1} · ") + "${area.spawns} spawns" +
                                (if (area.town.isNotBlank()) " · near ${area.town}" else ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SroColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${area.purityPct}% this monster · ${distanceText(area.distM)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SroColors.TextMuted,
                        )
                        if (area.danger > 0) {
                            Text(
                                text = "${area.danger} much stronger spawns nearby",
                                style = MaterialTheme.typography.labelSmall,
                                color = SroColors.Danger,
                            )
                        }
                        Text(
                            text = if (area.teleport.isNotBlank()) "⚡ ${area.teleport}" else "Walks there",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (area.teleport.isNotBlank()) SroColors.GoldPrimary else SroColors.IceSecondary,
                        )
                    }
                    Button(
                        onClick = { onHunt(area) },
                        colors = ButtonDefaults.buttonColors(containerColor = SroColors.GoldPrimary, contentColor = SroColors.Background),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text("Hunt", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Text(
            text = "The bot hunts only ${selected.name} there, with town trips on. On arrival it saves the spot to your reverse scroll, so later returns go straight back.",
            style = MaterialTheme.typography.labelSmall,
            color = SroColors.TextMuted,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpotsFarmTab(
    status: BotLiveStatus?,
    spots: List<FarmSpotInfo>,
    targetLevel: Int,
    selectedTown: FarmTownOption,
    mobFilterDraft: String,
    sellGear: Boolean,
    limitLevelBand: Boolean,
    onTargetLevelChange: (Int) -> Unit,
    onTownSelected: (FarmTownOption) -> Unit,
    onMobFilterDraftChange: (String) -> Unit,
    onSellGearChange: (Boolean) -> Unit,
    onLimitLevelBandChange: (Boolean) -> Unit,
    onWalkAndFarmSpot: (FarmSpotInfo) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = SroColors.SurfaceVariant.copy(alpha = 0.55f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Saved Spot: ${status?.spotSummary ?: "Unknown"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SroColors.TextPrimary,
                    fontWeight = FontWeight.Medium,
                )
                val includeText = status?.huntInclude
                if (!includeText.isNullOrBlank()) {
                    Text(
                        text = "Only hunting: $includeText",
                        style = MaterialTheme.typography.labelSmall,
                        color = SroColors.GoldPrimary,
                    )
                }
            }
        }

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Target Monster Level",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SroColors.TextPrimary,
                )
                Text(
                    text = "Lv.$targetLevel",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SroColors.GoldPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Slider(
                value = targetLevel.coerceIn(1, 88).toFloat(),
                onValueChange = { onTargetLevelChange(it.roundToInt().coerceIn(1, 88)) },
                valueRange = 1f..88f,
                colors = SliderDefaults.colors(
                    thumbColor = SroColors.GoldPrimary,
                    activeTrackColor = SroColors.GoldPrimary,
                    inactiveTrackColor = SroColors.SurfaceVariant,
                ),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val charLv = status?.level ?: 0
                if (charLv > 5) {
                    listOf(10, 20, 30).forEach { delta ->
                        val lv = (charLv - delta).coerceIn(1, 88)
                        FarmCompactButton("-$delta (Lv.$lv)") { onTargetLevelChange(lv) }
                    }
                }
                listOf(15, 25, 35, 45, 55, 65).forEach { lv ->
                    FarmCompactButton("Lv $lv", highlight = targetLevel == lv) {
                        onTargetLevelChange(lv)
                    }
                }
            }
        }

        Text(
            text = "TOWN AREA",
            style = MaterialTheme.typography.labelMedium,
            color = SroColors.GoldPrimary,
            fontWeight = FontWeight.Bold,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FarmTownOption.entries.forEach { town ->
                FilterChip(
                    selected = selectedTown == town,
                    onClick = { onTownSelected(town) },
                    label = { Text(town.label, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SroColors.GoldPrimary.copy(alpha = 0.22f),
                        selectedLabelColor = SroColors.GoldPrimary,
                        labelColor = SroColors.TextMuted,
                    ),
                )
            }
        }

        OutlinedTextField(
            value = mobFilterDraft,
            onValueChange = onMobFilterDraftChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Only hunt mob name (optional)") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SroColors.GoldPrimary,
                unfocusedBorderColor = SroColors.GoldDim,
                focusedTextColor = SroColors.TextPrimary,
                unfocusedTextColor = SroColors.TextPrimary,
            ),
        )

        FarmToggleRow(
            title = "Auto-sell ordinary gear for gold",
            subtitle = "Sells normal/magic drops in town; keeps SoX & stones",
            checked = sellGear,
            onCheckedChange = onSellGearChange,
        )
        FarmToggleRow(
            title = "Stay within ±4 mob levels",
            subtitle = "Avoids accidentally pulling much higher mobs nearby",
            checked = limitLevelBand,
            onCheckedChange = onLimitLevelBandChange,
        )

        Text(
            text = "BEST FARMING SPOTS",
            style = MaterialTheme.typography.labelMedium,
            color = SroColors.GoldPrimary,
            fontWeight = FontWeight.Bold,
        )

        if (spots.isEmpty()) {
            Text(
                text = "No spots loaded yet. Make sure you are logged into a character and tap ↻ to refresh.",
                style = MaterialTheme.typography.bodySmall,
                color = SroColors.TextMuted,
            )
        } else {
            spots.forEach { spot ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SroColors.SurfaceVariant.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, SroColors.GoldDim.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Lv.${spot.level} (${spot.minLevel}–${spot.maxLevel}) · ${spot.townName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SroColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val distText = if (spot.distM >= 0) " · ${spot.distM}m away" else ""
                            Text(
                                text = "${spot.spawns} spawn points$distText",
                                style = MaterialTheme.typography.bodySmall,
                                color = SroColors.TextMuted,
                            )
                        }
                        Button(
                            onClick = { onWalkAndFarmSpot(spot) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SroColors.GoldPrimary,
                                contentColor = SroColors.Background,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("Walk & Farm", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NearbyMobsTab(
    status: BotLiveStatus?,
    nearbyMobs: List<NearbyMobInfo>,
    onToggleIncludeMob: (String) -> Unit,
    onToggleExcludeMob: (String) -> Unit,
    onFarmHereForMob: (String) -> Unit,
    onClearMobFilter: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = SroColors.SurfaceVariant.copy(alpha = 0.55f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    val onlyText = status?.huntInclude?.takeIf { it.isNotBlank() } ?: "Any mob"
                    val skipText = status?.huntExclude?.takeIf { it.isNotBlank() } ?: "None"
                    Text(
                        text = "Only: $onlyText",
                        style = MaterialTheme.typography.bodySmall,
                        color = SroColors.GoldPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Skip: $skipText",
                        style = MaterialTheme.typography.labelSmall,
                        color = SroColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onClearMobFilter,
                    border = BorderStroke(1.dp, SroColors.IceSecondary.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Clear", color = SroColors.IceSecondary, fontSize = 11.sp)
                }
            }
        }

        if (nearbyMobs.isEmpty()) {
            Text(
                text = "No monsters in range right now. Switch to Lower-Level Spots to walk out of town to a monster spawn.",
                style = MaterialTheme.typography.bodySmall,
                color = SroColors.TextMuted,
            )
        } else {
            nearbyMobs.forEach { mob ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SroColors.SurfaceVariant.copy(alpha = 0.72f),
                    border = BorderStroke(
                        1.dp,
                        when {
                            mob.included -> SroColors.GoldPrimary
                            mob.excluded -> SroColors.Danger
                            else -> SroColors.GoldDim.copy(alpha = 0.45f)
                        },
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${mob.name} · Lv.${mob.level}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SroColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${mob.count}x · ${mob.minDistM}m",
                                style = MaterialTheme.typography.bodySmall,
                                color = SroColors.IceSecondary,
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FarmCompactButton(
                                label = if (mob.included) "Only ✓" else "Only",
                                highlight = mob.included,
                                onClick = { onToggleIncludeMob(mob.name) },
                            )
                            FarmCompactButton(
                                label = if (mob.excluded) "Skip ✓" else "Skip",
                                danger = mob.excluded,
                                onClick = { onToggleExcludeMob(mob.name) },
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Button(
                                onClick = { onFarmHereForMob(mob.name) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SroColors.GoldPrimary,
                                    contentColor = SroColors.Background,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("Farm Here", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FarmCompactButton(
    label: String,
    highlight: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val borderColor = when {
        danger -> SroColors.Danger
        highlight -> SroColors.GoldPrimary
        else -> SroColors.GoldDim.copy(alpha = 0.7f)
    }
    val textColor = when {
        danger -> SroColors.Danger
        highlight -> SroColors.GoldPrimary
        else -> SroColors.TextPrimary
    }
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, borderColor),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(text = label, color = textColor, fontSize = 11.sp)
    }
}

@Composable
private fun FarmToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = SroColors.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SroColors.TextMuted,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SroColors.Background,
                checkedTrackColor = SroColors.GoldPrimary,
                uncheckedThumbColor = SroColors.TextMuted,
                uncheckedTrackColor = SroColors.SurfaceVariant,
            ),
        )
    }
}
