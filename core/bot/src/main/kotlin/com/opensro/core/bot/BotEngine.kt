package com.opensro.core.bot

import com.opensro.core.nav.SpotMatch
import com.opensro.core.nav.TravelPlanner
import com.opensro.core.nav.WorldDataCatalog
import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.WorldCoordinateMath
import com.opensro.core.world.WorldState
import com.opensro.core.world.WorldStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BotEngine(
    private val worldStore: WorldStateStore,
    private val catalog: WorldDataCatalog,
    private val planner: TravelPlanner,
    private var dispatcher: CommandDispatcher,
) {
    private val botExceptionHandler = CoroutineExceptionHandler { _, t ->
        worldStore.appendLog("WARN", "Bot loop error: ${t.message ?: t::class.simpleName}")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + botExceptionHandler)
    private var loopJob: Job? = null

    private val survival = SurvivalController(worldStore)
    private val loot = LootController()
    private val nav = NavigationController(planner)
    private val combat = CombatController(worldStore)
    private val townTrip = TownTripController(catalog, planner, nav, worldStore)

    private val _state = MutableStateFlow(BotRuntimeState())
    val state: StateFlow<BotRuntimeState> = _state.asStateFlow()

    private var resumeHuntingOnArrival = false
    private var lastAutoTownCheckAtMs = 0L

    fun setDispatcher(newDispatcher: CommandDispatcher) {
        dispatcher = newDispatcher
    }

    fun startLoop() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                try {
                    tickOnce(System.currentTimeMillis())
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    worldStore.appendLog("WARN", "Bot tick error: ${t.message ?: t::class.simpleName}")
                }
                delay(100L)
            }
        }
    }

    fun stopLoop() {
        loopJob?.cancel()
        loopJob = null
    }

    fun shutdown() {
        stopLoop()
        scope.cancel()
    }

    fun tickOnce(nowMs: Long = System.currentTimeMillis()) {
        val world = worldStore.state.value
        if (!world.inWorld) return
        val curBot = _state.value
        val config = curBot.config
        val botActive = curBot.mode != BotMode.IDLE

        // 1. Independent Survival & Potions (always runs when autoPotions enabled)
        survival.tick(world, config, botActive, dispatcher, nowMs)

        // 2. Independent Pickup Pet Looting (runs concurrently with combat/idle)
        if (botActive) {
            loot.tickPetLoot(world, config, dispatcher, nowMs)
        }

        when (curBot.mode) {
            BotMode.IDLE -> Unit
            BotMode.WALKING_TO_SPOT -> {
                val arrived = nav.tick(world, dispatcher, nowMs)
                if (arrived) {
                    if (resumeHuntingOnArrival) {
                        resumeHuntingOnArrival = false
                        worldStore.appendLog("BOT", "Arrived at farming spot — starting combat!")
                        _state.update {
                            it.copy(
                                mode = BotMode.HUNTING,
                                statusText = "Hunting at Spot",
                                activeRoutePreview = emptyList(),
                                resumeModeAfterReconnect = BotMode.HUNTING,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                mode = BotMode.IDLE,
                                statusText = "Arrived",
                                activeRoutePreview = emptyList(),
                                resumeModeAfterReconnect = null,
                            )
                        }
                    }
                } else {
                    _state.update { it.copy(activeRoutePreview = nav.currentRouteWaypoints()) }
                }
            }
            BotMode.TOWN_TRIP -> {
                val finished = townTrip.tick(world, config, dispatcher, nowMs)
                if (finished) {
                    val returnTarget = config.huntCenterPoint()
                    townTrip.reset()
                    if (returnTarget != null) {
                        val me = world.local.currentPoint(nowMs)
                        val plan = planner.planRoute(me, returnTarget, world.local.gold)
                        nav.startPlan(plan)
                        resumeHuntingOnArrival = true
                        worldStore.appendLog("BOT", "Town trip finished — returning to spot")
                        _state.update {
                            it.copy(
                                mode = BotMode.WALKING_TO_SPOT,
                                townStage = TownStage.NONE,
                                statusText = "Returning to Farming Spot",
                                activeRoutePreview = nav.currentRouteWaypoints(),
                                resumeModeAfterReconnect = BotMode.WALKING_TO_SPOT,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                mode = BotMode.IDLE,
                                townStage = TownStage.NONE,
                                statusText = "Town Trip Complete",
                                activeRoutePreview = emptyList(),
                            )
                        }
                    }
                } else {
                    _state.update {
                        it.copy(
                            townStage = townTrip.stage,
                            statusText = townTrip.stage.label,
                            activeRoutePreview = nav.currentRouteWaypoints(),
                        )
                    }
                }
            }
            BotMode.HUNTING -> {
                if (config.autoTownTrip && nowMs - lastAutoTownCheckAtMs >= 3_000L) {
                    lastAutoTownCheckAtMs = nowMs
                    if (shouldTriggerTownTrip(world, config)) {
                        startTownTripInternal(world, nowMs)
                        return
                    }
                }
                val targetGid = combat.tick(world, config, loot, dispatcher, nowMs)
                if (curBot.activeTargetGid != targetGid) {
                    _state.update { it.copy(activeTargetGid = targetGid) }
                }
            }
        }
    }

    fun startHunting(nowMs: Long = System.currentTimeMillis()): Boolean {
        val world = worldStore.state.value
        val cur = _state.value
        var cfg = cur.config

        val me = world.local.currentPoint(nowMs)
        val savedSpot = cfg.huntCenterPoint()

        // Town-spot safety guard: refuse to start or auto-save town as hunt area
        if (savedSpot == null) {
            val nearTown = catalog.nearestTown(me)
            if (nearTown != null && nearTown.second <= 110.0) {
                val msg = "Inside ${nearTown.first.name}: pick a Lower-Level Spot or walk outside town before starting!"
                worldStore.appendLog("WARN", msg)
                _state.update { it.copy(statusText = msg) }
                return false
            }
            cfg = cfg.withHuntCenter(me)
        }

        val spot = cfg.huntCenterPoint()!!
        val distToSpotM = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, spot))
        combat.reset()
        nav.clear()
        townTrip.reset()

        if (!distToSpotM.isFinite() || distToSpotM > 45.0) {
            val plan = planner.planRoute(me, spot, world.local.gold)
            nav.startPlan(plan)
            resumeHuntingOnArrival = true
            worldStore.appendLog("BOT", "Walking to saved hunting spot (~${distToSpotM.toInt()}m)")
            _state.update {
                it.copy(
                    config = cfg,
                    mode = BotMode.WALKING_TO_SPOT,
                    townStage = TownStage.NONE,
                    statusText = "Walking to Hunting Spot",
                    activeRoutePreview = nav.currentRouteWaypoints(),
                    resumeModeAfterReconnect = BotMode.WALKING_TO_SPOT,
                )
            }
        } else {
            resumeHuntingOnArrival = false
            worldStore.appendLog("BOT", "Started hunting at saved spot")
            _state.update {
                it.copy(
                    config = cfg,
                    mode = BotMode.HUNTING,
                    townStage = TownStage.NONE,
                    statusText = "Hunting",
                    activeRoutePreview = emptyList(),
                    resumeModeAfterReconnect = BotMode.HUNTING,
                )
            }
        }
        return true
    }

    fun stop() {
        nav.clear()
        townTrip.reset()
        combat.reset()
        resumeHuntingOnArrival = false
        worldStore.appendLog("BOT", "Bot stopped")
        _state.update {
            it.copy(
                mode = BotMode.IDLE,
                townStage = TownStage.NONE,
                statusText = "Idle",
                activeRoutePreview = emptyList(),
                activeTargetGid = null,
                resumeModeAfterReconnect = null,
            )
        }
    }

    fun setHuntCenterHere(nowMs: Long = System.currentTimeMillis()): Boolean {
        val me = worldStore.state.value.local.currentPoint(nowMs)
        val nearTown = catalog.nearestTown(me)
        if (nearTown != null && nearTown.second <= 110.0) {
            val msg = "Cannot save inside ${nearTown.first.name} as a hunting spot"
            worldStore.appendLog("WARN", msg)
            _state.update { it.copy(statusText = msg) }
            return false
        }
        _state.update {
            it.copy(
                config = it.config.withHuntCenter(me),
                statusText = "Saved spot at Region ${me.regionId} (${me.x.toInt()}, ${me.z.toInt()})",
            )
        }
        worldStore.appendLog("BOT", "Saved hunting center here")
        return true
    }

    fun startGoldFarm(
        spotMatch: SpotMatch,
        mobName: String? = null,
        sellGear: Boolean = true,
        limitLevelBand: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val spot = spotMatch.spot
        val dest = WorldPoint(spot.regionId, spot.x, spot.y, spot.z)
        val world = worldStore.state.value
        val me = world.local.currentPoint(nowMs)

        val cleanMob = mobName?.trim()?.takeIf { it.isNotEmpty() }
        val minLvl = if (limitLevelBand) (spot.level - 4).coerceAtLeast(1) else 1
        val maxLvl = if (limitLevelBand) (spot.level + 4).coerceAtMost(110) else 110

        val updatedConfig = _state.value.config.copy(
            targetFarmLevel = spot.level,
            huntCenterRegionId = spot.regionId,
            huntCenterX = spot.x,
            huntCenterY = spot.y,
            huntCenterZ = spot.z,
            monsterFilter = MonsterFilter(
                includeNames = if (cleanMob != null) setOf(cleanMob) else emptySet(),
                excludeNames = emptySet(),
                minLevel = minLvl,
                maxLevel = maxLvl,
            ),
            allowNormal = true,
            allowChampion = true,
            allowGiant = true,
            allowPartyMobs = false,
            allowUnique = false,
            autoLoot = true,
            autoPotions = true,
            autoTownTrip = true,
            sellOrdinaryGear = sellGear,
            storeSoxAndElixirs = true,
            homeTownKey = spotMatch.nearestTownKey,
        )

        combat.reset()
        townTrip.reset()
        val distM = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, dest))
        if (!distM.isFinite() || distM > 45.0) {
            val plan = planner.planRoute(me, dest, world.local.gold)
            nav.startPlan(plan)
            resumeHuntingOnArrival = true
            worldStore.appendLog(
                "BOT",
                "Gold Farm started: Lv.${spot.level} near ${spotMatch.nearestTownName} (${plan.steps.size} steps)",
            )
            _state.update {
                it.copy(
                    config = updatedConfig,
                    selectedSpot = spotMatch,
                    mode = BotMode.WALKING_TO_SPOT,
                    townStage = TownStage.NONE,
                    statusText = "Traveling to Lv.${spot.level} (${spotMatch.nearestTownName})",
                    activeRoutePreview = nav.currentRouteWaypoints(),
                    resumeModeAfterReconnect = BotMode.WALKING_TO_SPOT,
                )
            }
        } else {
            nav.clear()
            resumeHuntingOnArrival = false
            worldStore.appendLog("BOT", "Gold Farm hunting at Lv.${spot.level} spot")
            _state.update {
                it.copy(
                    config = updatedConfig,
                    selectedSpot = spotMatch,
                    mode = BotMode.HUNTING,
                    townStage = TownStage.NONE,
                    statusText = "Gold Farming Lv.${spot.level}",
                    activeRoutePreview = emptyList(),
                    resumeModeAfterReconnect = BotMode.HUNTING,
                )
            }
        }
    }

    fun farmHereForMonster(
        mobName: String,
        sellGear: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val clean = mobName.trim()
        if (clean.isEmpty()) return false
        val me = worldStore.state.value.local.currentPoint(nowMs)
        val nearTown = catalog.nearestTown(me)
        if (nearTown != null && nearTown.second <= 110.0) {
            worldStore.appendLog("WARN", "Move outside ${nearTown.first.name} to Farm Here")
            return false
        }
        val nextCfg = _state.value.config.withHuntCenter(me).copy(
            monsterFilter = MonsterFilter(includeNames = setOf(clean)),
            sellOrdinaryGear = sellGear,
            autoLoot = true,
            autoPotions = true,
        )
        combat.reset()
        nav.clear()
        townTrip.reset()
        resumeHuntingOnArrival = false
        worldStore.appendLog("BOT", "Farming '$clean' at current location")
        _state.update {
            it.copy(
                config = nextCfg,
                mode = BotMode.HUNTING,
                townStage = TownStage.NONE,
                statusText = "Farming $clean",
                activeRoutePreview = emptyList(),
                resumeModeAfterReconnect = BotMode.HUNTING,
            )
        }
        return true
    }

    fun startTownTrip(nowMs: Long = System.currentTimeMillis()) {
        val world = worldStore.state.value
        startTownTripInternal(world, nowMs)
    }

    fun walkToPoint(dest: WorldPoint, nowMs: Long = System.currentTimeMillis()) {
        val world = worldStore.state.value
        val me = world.local.currentPoint(nowMs)
        val plan = planner.planRoute(me, dest, world.local.gold)
        nav.startPlan(plan)
        townTrip.reset()
        resumeHuntingOnArrival = false
        _state.update {
            it.copy(
                mode = BotMode.WALKING_TO_SPOT,
                townStage = TownStage.NONE,
                statusText = "Walking to map tap",
                activeRoutePreview = nav.currentRouteWaypoints(),
            )
        }
    }

    fun onReconnectedToWorld(nowMs: Long = System.currentTimeMillis()) {
        val cur = _state.value
        val resumeMode = cur.resumeModeAfterReconnect ?: return
        worldStore.appendLog("BOT", "Session restored — resuming ${resumeMode.label}")
        when (resumeMode) {
            BotMode.HUNTING, BotMode.WALKING_TO_SPOT -> startHunting(nowMs)
            BotMode.TOWN_TRIP -> startTownTrip(nowMs)
            BotMode.IDLE -> Unit
        }
    }

    fun loadPersistedConfig(config: BotConfig) {
        _state.update { it.copy(config = config) }
    }

    fun toggleIncludeMonster(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _state.update { cur ->
            val filter = cur.config.monsterFilter
            val exists = filter.includeNames.any { it.equals(clean, ignoreCase = true) }
            val nextInclude = if (exists) {
                filter.includeNames.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
            } else {
                filter.includeNames + clean
            }
            val nextExclude = filter.excludeNames.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
            worldStore.appendLog("BOT", if (exists) "Removed '$clean' from Only" else "Targeting Only '$clean'")
            cur.copy(
                config = cur.config.copy(
                    monsterFilter = filter.copy(includeNames = nextInclude, excludeNames = nextExclude),
                ),
            )
        }
    }

    fun toggleExcludeMonster(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _state.update { cur ->
            val filter = cur.config.monsterFilter
            val exists = filter.excludeNames.any { it.equals(clean, ignoreCase = true) }
            val nextExclude = if (exists) {
                filter.excludeNames.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
            } else {
                filter.excludeNames + clean
            }
            val nextInclude = filter.includeNames.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
            worldStore.appendLog("BOT", if (exists) "Removed '$clean' from Skip" else "Skipping '$clean'")
            cur.copy(
                config = cur.config.copy(
                    monsterFilter = filter.copy(includeNames = nextInclude, excludeNames = nextExclude),
                ),
            )
        }
    }

    fun clearMonsterFilter() {
        _state.update { cur ->
            worldStore.appendLog("BOT", "Cleared monster Only/Skip filters")
            cur.copy(config = cur.config.copy(monsterFilter = MonsterFilter()))
        }
    }

    fun selectSpot(spot: SpotMatch?) {
        _state.update { cur ->
            if (spot != null) {
                worldStore.appendLog(
                    "BOT",
                    "Selected spot Lv.${spot.spot.level} near ${spot.nearestTownName} (${spot.spot.spawnCount} spawns)",
                )
            }
            cur.copy(
                selectedSpot = spot,
                statusText = if (spot != null) {
                    "Pinned: Lv.${spot.spot.level} (${spot.nearestTownName})"
                } else {
                    cur.statusText
                },
            )
        }
    }

    fun updateConfig(transform: (BotConfig) -> BotConfig) {
        _state.update { cur -> cur.copy(config = transform(cur.config)) }
    }

    private fun startTownTripInternal(world: WorldState, nowMs: Long) {
        combat.reset()
        nav.clear()
        resumeHuntingOnArrival = false
        townTrip.start(world, _state.value.config, nowMs)
        _state.update {
            it.copy(
                mode = BotMode.TOWN_TRIP,
                townStage = townTrip.stage,
                statusText = townTrip.stage.label,
                activeTargetGid = null,
                resumeModeAfterReconnect = BotMode.TOWN_TRIP,
            )
        }
    }

    private fun shouldTriggerTownTrip(world: WorldState, config: BotConfig): Boolean {
        val hasSellableOrStorable = world.inventory.any { item ->
            (config.sellOrdinaryGear && ItemClassifier.isSellableOrdinaryGear(item, world.equipmentCount)) ||
                (
                    config.storeSoxAndElixirs &&
                        item.slot >= world.equipmentCount &&
                        (ItemClassifier.isSealOrRare(item) || ItemClassifier.isElixirOrStone(item))
                    )
        }
        if (world.freeBagSlots <= config.minFreeBagSlots && hasSellableOrStorable) return true
        val hpCount = world.inventory.filter { ItemClassifier.isHpPotion(it) }.sumOf { it.quantity }
        val mpCount = world.inventory.filter { ItemClassifier.isMpPotion(it) }.sumOf { it.quantity }
        val lowPots = hpCount <= config.minHpPotions || mpCount <= config.minMpPotions
        return lowPots && (world.local.gold >= 2_500L || hasSellableOrStorable)
    }
}
