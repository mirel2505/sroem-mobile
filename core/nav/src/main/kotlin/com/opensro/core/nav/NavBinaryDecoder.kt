package com.opensro.core.nav

import java.nio.ByteBuffer
import java.nio.ByteOrder

object NavBinaryDecoder {
    fun decode(name: String, bytes: ByteArray): NavGraph {
        require(bytes.size >= 24) { "NVL1 navdata too short: ${bytes.size}" }
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        require(magic == "NVL1") { "Invalid NVL1 magic: $magic" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = buf.get(4).toInt() and 0xFF
        require(version == 1) { "Unsupported NVL1 version: $version" }
        val flags = buf.get(5).toInt() and 0xFF
        val originX = buf.getInt(8)
        val originZ = buf.getInt(12)
        val count = buf.getInt(16)
        val arcs = buf.getInt(20)

        val nodesAt = 24
        val offsetsAt = nodesAt + count * 6
        val arcsAt = offsetsAt + (count + 1) * 4
        require(count > 0 && arcsAt + arcs * 2 == bytes.size) {
            "NVL1 size mismatch: count=$count arcs=$arcs expected=${arcsAt + arcs * 2} actual=${bytes.size}"
        }

        val xs = IntArray(count)
        val zs = IntArray(count)
        val ys = ShortArray(count)
        for (i in 0 until count) {
            val base = nodesAt + i * 6
            xs[i] = originX + buf.getShort(base).toInt() * 10
            zs[i] = originZ + buf.getShort(base + 2).toInt() * 10
            ys[i] = buf.getShort(base + 4)
        }

        val offsets = IntArray(count + 1)
        for (i in 0..count) {
            offsets[i] = buf.getInt(offsetsAt + i * 4)
        }
        require(offsets[0] == 0 && offsets[count] == arcs) { "Invalid NVL1 CSR offsets" }

        val neighbours = IntArray(arcs)
        for (i in 0 until arcs) {
            val value = buf.getShort(arcsAt + i * 2).toInt() and 0xFFFF
            require(value < count) { "NVL1 neighbour out of range: $value >= $count" }
            neighbours[i] = value
        }

        return NavGraph(
            name = name,
            dungeon = (flags and 1) != 0,
            count = count,
            x = xs,
            z = zs,
            y = ys,
            offsets = offsets,
            neighbours = neighbours,
        )
    }
}
