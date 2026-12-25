package com.opensro.mobile.delivery

import com.google.gson.JsonParser
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class Source(val archive: File, val pos: Long, val member: Member)
internal data class Block(val start: Long, val end: Long, val source: Source? = null)
internal data class Plan(val pack: Pack, val blocks: List<Block>, val partial: File) {
    fun remaining(offset: Long = partial.length()) = blocks.sumOf {
        if (it.source == null) (it.end - maxOf(it.start, offset)).coerceAtLeast(0L) else 0L
    }
}

private fun InputStream.directorySize(): Int {
    val bytes = ByteArray(12)
    DataInputStream(this).readFully(bytes)
    require(String(bytes, 0, 8, Charsets.US_ASCII) == "SROPACK2")
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(8).also { require(it in 1..16777204) }
}

// Each verified .bin doubles as a compressed content store. Index slices by
// decoded digest, never by the original path or an asset's display name.
internal class PackStore(val dir: File) {
    private val buf = ByteArray(65536)
    private val reusable = mutableMapOf<String, Source>()
    fun archive(pack: Pack) = File(dir, pack.hash + ".bin")

    private fun intact(file: File, hash: String): Boolean =
        file.inputStream().use { it.matches(file.length(), hash, buf) }

    fun valid(pack: Pack): Boolean {
        val file = archive(pack)
        if (!file.isFile) return false
        if (file.length() == pack.bytes && intact(file, pack.hash)) { verified.add(pack.hash); return true }
        // Recover intact slices of a damaged pack using the live index.
        for (f in pack.files) {
            val pos = pack.header + f.offset
            if (pos + f.stored > file.length()) break
            val ok = runCatching {
                file.slice(pos, f.stored).use { raw ->
                    f.decode(raw).use { it.matches(f.length, f.hash, buf) }
                }
            }.getOrDefault(false)
            if (ok) reusable[f.hash] = Source(file, pos, f)
        }
        return false
    }

    fun indexPrevious(needed: Set<String>, current: List<Pack>) {
        if (needed.isEmpty()) return
        val live = current.mapTo(hashSetOf()) { it.hash }
        for (p in current) for (f in p.files) {
            if (f.hash in needed && f.hash !in reusable && p.hash in verified) {
                val source = archive(p)
                reusable[f.hash] = Source(source,p.header+f.offset,f)
            }
        }
        dir.listFiles()?.forEach { old ->
            val hash = old.nameWithoutExtension
            if (old.extension != "bin" || hash in live || hash.length != 64) return@forEach
            runCatching {
                if (!intact(old, hash)) return@runCatching
                old.inputStream().buffered().use { input ->
                    val size = input.directorySize()
                    val obj = JsonParser.parseReader(Limited(input, size.toLong()).reader()).asJsonObject
                    obj.getAsJsonArray("files").forEach { item ->
                        val f = member(item.asJsonObject)
                        val pos = 12L + size + f.offset
                        if (f.hash in needed && pos + f.stored <= old.length())
                            reusable[f.hash] = Source(old,pos,f)
                    }
                }
            }
        }
    }

    val verified = hashSetOf<String>()

    fun plan(p: Pack, reuse: Boolean = true): Plan {
        val blocks = mutableListOf<Block>()
        var pos = 0L
        if (reuse) for (f in p.files) {
            val src = reusable[f.hash] ?: continue
            if (src.member.length != f.length || src.member.stored != f.stored || src.member.gzip != f.gzip) continue
            val start = p.header + f.offset
            if (start > pos) blocks.add(Block(pos,start))
            blocks.add(Block(start,start+f.stored,src))
            pos = start + f.stored
        }
        if (pos < p.bytes) blocks.add(Block(pos,p.bytes))
        val partial = File(dir,p.hash+".part")
        if (partial.length() > p.bytes) partial.delete()
        return Plan(p,blocks,partial)
    }

    // Only append to a partial file belonging to this exact pack digest.
    fun fill(plan: Plan, fetch: (Long,Long) -> InputStream, tick: (Long) -> Unit) {
        val part = plan.partial
        FileOutputStream(part,true).use { out ->
            var offset = part.length()
            for (block in plan.blocks) {
                if (offset >= block.end) continue
                val src = block.source
                val input = if (src == null) fetch(offset, block.end)
                    else src.archive.slice(src.pos + offset - block.start, block.end - offset)
                input.use {
                    while (offset < block.end) {
                        val n = it.read(buf,0,minOf(buf.size.toLong(),block.end-offset).toInt())
                        if (n <= 0) throw EOFException()
                        out.write(buf,0,n)
                        offset += n
                        tick(offset)
                    }
                }
            }
        }
    }

    fun commit(plan: Plan): Boolean {
        val p = plan.pack
        val file = plan.partial
        if (file.length() != p.bytes || !intact(file,p.hash)) {
            file.delete()
            return false
        }
        // Check the whole wire representation AND the decoded digest of each member.
        file.inputStream().buffered(65536).use { input ->
            val header = input.directorySize()
            require(header + 12L == p.header)
            DataInputStream(input).readFully(ByteArray(header))
            p.files.forEach { f ->
                val slice = object : FilterInputStream(Limited(input,f.stored)) {
                    override fun close() = Unit
                }
                f.decode(slice).use { require(it.matches(f.length,f.hash,buf)) }
            }
        }
        check(file.renameTo(archive(p)))
        verified.add(p.hash)
        return true
    }

    fun prune(index: Index) {
        val keep = index.packs.mapTo(hashSetOf()) { it.hash }
        if (verified.containsAll(keep)) dir.listFiles()?.forEach {
            if (it.extension in listOf("bin","part") && it.nameWithoutExtension !in keep) it.delete()
        }
    }
}
