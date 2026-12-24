package com.opensro.core.bot

import com.opensro.core.nav.TravelPlan
import com.opensro.core.nav.TravelPlanner
import com.opensro.core.nav.TravelStep
import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.EntityKind
import com.opensro.core.world.WorldCoordinateMath
import com.opensro.core.world.WorldState
import kotlin.math.cos
import kotlin.math.sin

class NavigationController(
    private val planner: TravelPlanner,
) {
    private var activePlan: TravelPlan? = null
    private var stepIdx = 0
    private var wpIdx = 0
    private var lastMoveSentAtMs = 0L
    private var gateActionSentAtMs = 0L
    private var lastProgressCheckAtMs = 0L
    private var lastProgressPoint: WorldPoint? = null
    private var detourCount = 0

    fun isActive(): Boolean = activePlan != null

    fun currentRouteWaypoints(): List<WorldPoint> {
        val plan = activePlan ?: return emptyList()
        val out = ArrayList<WorldPoint>()
        for (i in stepIdx until plan.steps.size) {
            when (val step = plan.steps[i]) {
                is TravelStep.WalkWaypoints -> {
                    val startAt = if (i == stepIdx) wpIdx else 0
                    for (j in startAt until step.waypoints.size) out += step.waypoints[j]
                }
                is TravelStep.UseGate -> out += step.gatePoint
            }
        }
        return out
    }

    fun startPlan(plan: TravelPlan) {
        activePlan = plan
        stepIdx = 0
        wpIdx = 0
        lastMoveSentAtMs = 0L
        gateActionSentAtMs = 0L
        lastProgressCheckAtMs = 0L
        lastProgressPoint = null
        detourCount = 0
    }

    fun clear() {
        activePlan = null
        stepIdx = 0
        wpIdx = 0
    }

    /**
     * Returns true when the destination plan is completed!
     */
    fun tick(
        state: WorldState,
        dispatcher: CommandDispatcher,
        nowMs: Long,
    ): Boolean {
        val plan = activePlan ?: return false
        if (!state.local.alive || !state.inWorld) return false

        val me = state.local.currentPoint(nowMs)
        val overallDistM = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, plan.destination))
        if (overallDistM.isFinite() && overallDistM <= 8.0 && stepIdx >= plan.steps.lastIndex) {
            clear()
            return true
        }

        if (stepIdx >= plan.steps.size) {
            clear()
            return true
        }

        when (val step = plan.steps[stepIdx]) {
            is TravelStep.WalkWaypoints -> {
                if (wpIdx >= step.waypoints.size) {
                    stepIdx++
                    wpIdx = 0
                    return stepIdx >= plan.steps.size
                }
                // Advance past reached waypoints
                while (wpIdx < step.waypoints.size) {
                    val wp = step.waypoints[wpIdx]
                    val distM = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, wp))
                    if (!distM.isFinite()) {
                        // Crossed plane unexpectedly -> replan from current position
                        val replanned = planner.planRoute(me, plan.destination, state.local.gold)
                        startPlan(replanned)
                        return false
                    }
                    if (distM <= 4.5) {
                        wpIdx++
                    } else {
                        break
                    }
                }
                if (wpIdx >= step.waypoints.size) {
                    stepIdx++
                    wpIdx = 0
                    lastProgressPoint = null
                    return stepIdx >= plan.steps.size
                }

                // Check stuck recovery
                if (lastProgressPoint == null) {
                    lastProgressPoint = me
                    lastProgressCheckAtMs = nowMs
                } else if (nowMs - lastProgressCheckAtMs >= 3_800L) {
                    val movedM = WorldCoordinateMath.toMeters(
                        WorldCoordinateMath.planarDistance(lastProgressPoint!!, me),
                    )
                    if (movedM < 1.5 && nowMs - lastMoveSentAtMs >= 550L) {
                        detourCount++
                        val angle = ((detourCount % 4) * (Math.PI / 2.0)) + 0.6
                        val nudgeX = (me.x + cos(angle) * 140.0).coerceIn(5.0, 1915.0).toFloat()
                        val nudgeZ = (me.z + sin(angle) * 140.0).coerceIn(5.0, 1915.0).toFloat()
                        dispatcher.sendMove(me.regionId, nudgeX, me.y, nudgeZ)
                        lastMoveSentAtMs = nowMs
                        lastProgressPoint = me
                        lastProgressCheckAtMs = nowMs
                        return false
                    }
                    lastProgressPoint = me
                    lastProgressCheckAtMs = nowMs
                }

                if (nowMs - lastMoveSentAtMs >= 550L) {
                    val targetWp = step.waypoints[wpIdx]
                    if (dispatcher.sendMove(targetWp.regionId, targetWp.x, targetWp.y, targetWp.z)) {
                        lastMoveSentAtMs = nowMs
                    }
                }
            }
            is TravelStep.UseGate -> {
                val distToGateM = WorldCoordinateMath.toMeters(
                    WorldCoordinateMath.planarDistance(me, step.gatePoint),
                )
                // If we already warped far away from gatePoint toward the next step, advance step!
                if (!distToGateM.isFinite() || distToGateM > 140.0) {
                    val nextAnchor = when (val next = plan.steps.getOrNull(stepIdx + 1)) {
                        is TravelStep.WalkWaypoints -> next.waypoints.firstOrNull()
                        is TravelStep.UseGate -> next.gatePoint
                        null -> plan.destination
                    }
                    val nextStepDist = nextAnchor?.let {
                        WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, it))
                    }
                    if (nextStepDist != null && nextStepDist < distToGateM) {
                        stepIdx++
                        wpIdx = 0
                        return false
                    }
                }

                if (distToGateM > 8.0) {
                    if (nowMs - lastMoveSentAtMs >= 650L) {
                        dispatcher.sendMove(step.gatePoint.regionId, step.gatePoint.x, step.gatePoint.y, step.gatePoint.z)
                        lastMoveSentAtMs = nowMs
                    }
                    return false
                }

                if (nowMs - gateActionSentAtMs >= 2_500L) {
                    val gateEntity = state.entities.values
                        .filter { it.kind == EntityKind.TELEPORT || it.refObjId == step.gateRefObjId }
                        .minByOrNull { WorldCoordinateMath.planarDistance(me, it.point) }
                    if (gateEntity != null) {
                        dispatcher.sendSelect(gateEntity.gid)
                        dispatcher.sendPortalUse(gateEntity.gid, step.targetNodeId.toLong())
                        gateActionSentAtMs = nowMs
                    }
                }
            }
        }
        return false
    }
}
