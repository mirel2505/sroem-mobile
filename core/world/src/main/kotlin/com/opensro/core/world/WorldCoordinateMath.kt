package com.opensro.core.world

import com.opensro.core.protocol.WorldPoint
import kotlin.math.floor
import kotlin.math.hypot

object WorldCoordinateMath {
    const val SECTOR_SIZE = 1920.0
    const val DUNGEON_BIT = 0x8000

    fun isDungeon(regionId: Int): Boolean = (regionId and DUNGEON_BIT) != 0

    fun sectorX(regionId: Int): Int = regionId and 0xFF

    fun sectorY(regionId: Int): Int = (regionId ushr 8) and 0x7F

    fun sameCoordinateSpace(regionA: Int, regionB: Int): Boolean {
        val dungeonA = isDungeon(regionA)
        val dungeonB = isDungeon(regionB)
        return (!dungeonA && !dungeonB) || regionA == regionB
    }

    fun toWorldX(regionId: Int, localX: Float): Double =
        if (isDungeon(regionId)) localX.toDouble() else sectorX(regionId) * SECTOR_SIZE + localX

    fun toWorldZ(regionId: Int, localZ: Float): Double =
        if (isDungeon(regionId)) localZ.toDouble() else sectorY(regionId) * SECTOR_SIZE + localZ

    fun worldDelta(fromRegion: Int, fromX: Float, fromZ: Float, toRegion: Int, toX: Float, toZ: Float): Pair<Double, Double> {
        if (!sameCoordinateSpace(fromRegion, toRegion)) {
            return Double.NaN to Double.NaN
        }
        val dx = toWorldX(toRegion, toX) - toWorldX(fromRegion, fromX)
        val dz = toWorldZ(toRegion, toZ) - toWorldZ(fromRegion, fromZ)
        return dx to dz
    }

    fun worldDelta(from: WorldPoint, to: WorldPoint): Pair<Double, Double> =
        worldDelta(from.regionId, from.x, from.z, to.regionId, to.x, to.z)

    fun planarDistance(fromRegion: Int, fromX: Float, fromZ: Float, toRegion: Int, toX: Float, toZ: Float): Double {
        val (dx, dz) = worldDelta(fromRegion, fromX, fromZ, toRegion, toX, toZ)
        return if (dx.isNaN() || dz.isNaN()) Double.POSITIVE_INFINITY else hypot(dx, dz)
    }

    fun planarDistance(from: WorldPoint, to: WorldPoint): Double =
        planarDistance(from.regionId, from.x, from.z, to.regionId, to.x, to.z)

    /**
     * Converts game internal distance units (approx. 10 units = 1m in classic SRO heuristics,
     * though OpenSRO maps 1920 units per 192m sector -> 10 units per meter).
     */
    fun toMeters(worldUnits: Double): Double =
        if (worldUnits.isFinite()) worldUnits / 10.0 else Double.POSITIVE_INFINITY

    fun toWorldPoint(worldX: Double, worldZ: Double, y: Float = 0f, heading: Int = 0): WorldPoint {
        val rx = floor(worldX / SECTOR_SIZE).toInt().coerceIn(0, 255)
        val rz = floor(worldZ / SECTOR_SIZE).toInt().coerceIn(0, 127)
        val regionId = rx or (rz shl 8)
        val localX = (worldX - rx * SECTOR_SIZE).toFloat()
        val localZ = (worldZ - rz * SECTOR_SIZE).toFloat()
        return WorldPoint(regionId = regionId, x = localX, y = y, z = localZ, heading = heading)
    }

    fun interpolatePoint(
        start: WorldPoint,
        end: WorldPoint,
        speedPerSec: Float,
        startedAtMs: Long,
        nowMs: Long,
    ): WorldPoint {
        if (speedPerSec <= 0f || !sameCoordinateSpace(start.regionId, end.regionId)) return start
        val elapsedSec = ((nowMs - startedAtMs).coerceAtLeast(0L)) / 1000.0
        if (elapsedSec <= 0.0) return start
        val (dx, dz) = worldDelta(start, end)
        val totalDist = hypot(dx, dz)
        if (totalDist < 0.01) return end
        val traveled = speedPerSec * elapsedSec
        if (traveled >= totalDist) return end
        val t = traveled / totalDist
        val wx = toWorldX(start.regionId, start.x) + dx * t
        val wz = toWorldZ(start.regionId, start.z) + dz * t
        return if (isDungeon(start.regionId)) {
            start.copy(
                x = wx.toFloat(),
                y = (start.y + (end.y - start.y) * t).toFloat(),
                z = wz.toFloat(),
            )
        } else {
            toWorldPoint(
                worldX = wx,
                worldZ = wz,
                y = (start.y + (end.y - start.y) * t).toFloat(),
                heading = start.heading,
            )
        }
    }
}
