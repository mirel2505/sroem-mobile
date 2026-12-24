package com.opensro.core.nav

import java.util.LinkedHashMap

fun interface NavBytesLoader {
    fun load(fileName: String): ByteArray?
}

class NavRepository(
    val catalog: WorldDataCatalog,
    private val loader: NavBytesLoader,
    private val maxCachedGraphs: Int = 6,
) {
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, NavGraph>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, NavGraph>?): Boolean =
            size > maxCachedGraphs
    }

    private val bannedEdges = HashMap<String, MutableSet<Long>>()

    fun getGraph(area: NavAreaMeta): NavGraph? {
        synchronized(cacheLock) {
            cache[area.name]?.let { return it }
        }
        val bytes = loader.load(area.file) ?: return null
        val decoded = runCatching { NavBinaryDecoder.decode(area.name, bytes) }.getOrNull() ?: return null
        synchronized(cacheLock) {
            cache[area.name] = decoded
        }
        return decoded
    }

    fun banEdge(areaName: String, nodeA: Int, nodeB: Int) {
        synchronized(cacheLock) {
            bannedEdges.getOrPut(areaName) { HashSet() }.add(NavAStar.edgeKey(nodeA, nodeB))
        }
    }

    fun bannedEdgesFor(areaName: String): Set<Long> = synchronized(cacheLock) {
        bannedEdges[areaName]?.toSet() ?: emptySet()
    }

    fun clearBans() {
        synchronized(cacheLock) {
            bannedEdges.clear()
        }
    }
}
