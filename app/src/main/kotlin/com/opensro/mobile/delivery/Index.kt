package com.opensro.mobile.delivery

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.io.*
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

private val shaPattern = Regex("[a-f0-9]{64}")
private val packPattern = Regex("/(assets|hd)/packs/[a-zA-Z0-9_.-]+[.]bin")
private fun JsonObject.str(name: String) = get(name).asString
private fun JsonObject.hash() = str("sha256").also { require(shaPattern.matches(it)) }
private fun JsonObject.size(key: String) = get(key).asLong.also { require(it in 1..134217728L) }
private fun assetKey(path: String): String {
    require(path.startsWith("/assets/") || path.startsWith("/hd/"))
    require(path.length <= 2048 && ".." !in path.split('/') && '?' !in path && '#' !in path)
    return path.lowercase()
}

internal data class Member(
    val path: String, val hash: String, val offset: Long, val length: Long,
    val stored: Long, val gzip: Boolean, val mime: String
) {
    fun decode(raw: InputStream): InputStream = if (gzip) GZIPInputStream(raw) else raw
}

internal fun member(o: JsonObject): Member {
    val storage = o.getAsJsonObject("stored")
    require(storage == null || storage.str("encoding") == "gzip")
    val length = o.size("length")
    val offset = o.get("offset").asLong.also { require(it in 0..134217728L) }
    return Member(assetKey(o.str("path")), o.hash(), offset, length,
        storage?.size("length") ?: length, storage != null, o.str("mime"))
}

internal class Pack(val path: String, val hash: String, val bytes: Long, val files: List<Member>) {
    // SROPACK2 offsets are relative to the payload, after the JSON directory.
    val header = bytes - files.sumOf { it.stored }
    init {
        require(packPattern.matches(path) && files.isNotEmpty() && header in 12L..16777216L)
        var pos = 0L
        files.forEach { require(it.offset == pos); pos += it.stored }
    }
}

internal data class Entry(val pack: Pack, val file: Member)
internal class Index(val packs: List<Pack>, val byPath: Map<String, Entry>, val essential: Set<String> = emptySet()) {
    val total = packs.sumOf { it.bytes }
    val count = packs.sumOf { it.files.size }
    val decoded = packs.flatMap { it.files }.distinctBy { it.hash }.sumOf { it.length }
}

private fun JsonReader.rows(read: (JsonObject) -> Unit) {
    beginArray()
    while (hasNext()) read(JsonParser.parseReader(this).asJsonObject)
    endArray()
}

internal fun parseIndex(source: Reader, order: Reader?): Index {
    val members = mutableMapOf<String, MutableList<Member>>()
    val packs = mutableListOf<JsonObject>()
    val aliases = mutableMapOf<String,String>()
    var format = ""
    var version = 0
    var count = 0
    JsonReader(source).use { json ->
        json.beginObject()
        while (json.hasNext()) when (json.nextName()) {
            "format" -> format = json.nextString()
            "version" -> version = json.nextInt()
            "groups" -> json.rows { group ->
                group.getAsJsonArray("packs").forEach { packs.add(it.asJsonObject) }
            }
            "assets" -> json.rows { o ->
                require(++count <= 100000)
                members.getOrPut(o.str("packPath")) { mutableListOf() }.add(member(o))
            }
            "aliases" -> json.rows { o ->
                require(aliases.size < 100000)
                aliases[assetKey(o.str("path"))] = assetKey(o.str("of"))
            }
            else -> json.skipValue()
        }
        json.endObject()
    }
    require(format == "sro-asset-pack-index" && version == 3 && count > 0)
    val entries = mutableMapOf<String, Entry>()
    val all = packs.map { o ->
        val path = o.str("path")
        val pack = Pack(path, o.hash(), o.size("bytes"), members.remove(path)!!.sortedBy { it.offset })
        pack.files.forEach { require(entries.put(it.path, Entry(pack,it)) == null) }
        pack
    }
    require(members.isEmpty())
    aliases.forEach { (alias, target) -> entries[target]?.let { entries.putIfAbsent(alias, it) } }
    val priority = linkedSetOf<Pack>()
    val essential = hashSetOf<String>()
    if (order != null) {
        val list = JsonParser.parseReader(order).asJsonObject
        require(list.str("format") == "sro-background-install" && list.get("version").asInt == 1)
        list.getAsJsonArray("tiers").forEach { tier ->
            val required = tier.asJsonObject.get("name")?.asString in listOf("interface", "combat", "world-sounds")
            tier.asJsonObject.getAsJsonArray("paths").forEach {
                val key = it.asString.lowercase()
                (entries[key] ?: entries["$key.gz"])?.let { e ->
                    priority.add(e.pack)
                    if (required) essential.add(e.pack.hash)
                }
            }
        }
    }
    priority.addAll(all)
    return Index(priority.toList(), entries, essential)
}

internal fun InputStream.matches(length: Long, expected: String, buffer: ByteArray): Boolean {
    val digest = MessageDigest.getInstance("SHA-256")
    var n = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        n += read
        if (n > length) return false
        digest.update(buffer, 0, read)
    }
    val hex = "0123456789abcdef"
    return n == length && digest.digest().withIndex().all { (i, b) ->
        expected[2*i] == hex[(b.toInt() and 255) shr 4] && expected[2*i+1] == hex[b.toInt() and 15]
    }
}

internal class Limited(input: InputStream, private var left: Long) : FilterInputStream(input) {
    override fun read(): Int {
        if (left <= 0) return -1
        left--
        return super.read()
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = super.read(b, off, minOf(left,len.toLong()).toInt())
        if (n > 0) left -= n
        return n
    }
    override fun available() = minOf(left, super.available().toLong()).toInt()
    override fun skip(n: Long) = super.skip(minOf(n,left)).also { left -= it }
}

internal fun File.slice(start: Long, length: Long): InputStream {
    val stream = inputStream()
    try {
        stream.channel.position(start)
        return Limited(stream, length)
    } catch (e: Exception) { stream.close(); throw e }
}

internal fun byteRange(header: String?, size: Long): LongRange? {
    if (header == null) return 0L until size
    if (!header.startsWith("bytes=")) return null
    val parts = header.substring(6).split('-')
    if (parts.size != 2) return null
    val start = if (parts[0].isEmpty()) (size - (parts[1].toLongOrNull() ?: return null)).coerceAtLeast(0)
        else parts[0].toLongOrNull() ?: return null
    val end = if (parts[1].isEmpty() || parts[0].isEmpty()) size-1
        else minOf(size-1,parts[1].toLongOrNull() ?: return null)
    return if (start in 0..end) start..end else null
}

internal fun Index.canPlay(verified: Set<String>) = essential.isNotEmpty() && verified.containsAll(essential)

// AndroidStreamReaderURLLoader validates Range against available() and
// calls skip(start) itself. Supply the prefix and cap reads at end+1.
internal fun webViewBody(stream: InputStream, span: LongRange): InputStream =
    Limited(stream, span.last + 1)

internal class VerifiedArchive(private val file: File, private val bytes: Long) {
    private val stamp = file.lastModified()
    fun open(): FileInputStream? {
        if (!file.isFile || file.length() != bytes || file.lastModified() != stamp) return null
        return try {
            file.inputStream().also {
                if (it.channel.size() != bytes || file.lastModified() != stamp) {
                    it.close()
                    return null
                }
            }
        } catch (_: IOException) { null }
    }
}
