package com.opensro.mobile.delivery

import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PackTest {
    private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
        .joinToString("") { "%02x".format(it) }
    private fun fixture(text: String): Pair<Pack,ByteArray> {
        val plain = "same".toByteArray()
        val decoded = text.toByteArray()
        val zip = ByteArrayOutputStream().apply { GZIPOutputStream(this).use { it.write(decoded) } }.toByteArray()
        val files = listOf(Member("/assets/one",hash(plain),0,4,4,false,"text/plain"),
            Member("/assets/two",hash(decoded),4,decoded.size.toLong(),zip.size.toLong(),true,"text/plain"))
        val directory = files.joinToString(",", """{"files":[""", "]}") {
            val storage = if (it.gzip) ""","stored":{"encoding":"gzip","length":${it.stored}}""" else ""
            """{"path":"${it.path}","offset":${it.offset},"length":${it.length},"sha256":"${it.hash}","mime":"text/plain"$storage}"""
        }.toByteArray()
        val raw = "SROPACK2".toByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(directory.size).array() + directory + plain + zip
        return Pack("/assets/packs/demo.bin",hash(raw),raw.size.toLong(),files) to raw
    }
    private fun bytes(data: ByteArray, start: Long, end: Long) =
        ByteArrayInputStream(data,start.toInt(),(end-start).toInt())

    @Test fun resumeChangeAndRepair() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = PackStore(dir)
            val (old, data) = fixture("original")
            val initial = store.plan(old)
            initial.partial.writeBytes(data.copyOf(15))
            assertEquals(old.bytes-15,initial.remaining())
            store.fill(initial,{ a,b -> assertEquals(15L,a); bytes(data,a,b) }) {}
            assertTrue(store.commit(initial))
            assertTrue(store.valid(old))
            val (next, updated) = fixture("modified")
            val restarted = PackStore(dir)
            restarted.indexPrevious(next.files.mapTo(hashSetOf()){it.hash}, listOf(next))
            val delta = restarted.plan(next)
            assertEquals(next.bytes-4,delta.remaining())
            restarted.fill(delta,{ a,b -> bytes(updated,a,b) }) {}
            assertTrue(restarted.commit(delta))
            assertArrayEquals(updated,restarted.archive(next).readBytes())
            val broken = updated.clone().apply { this[lastIndex] = (last()+1).toByte() }
            restarted.archive(next).writeBytes(broken)
            val repair = PackStore(dir)
            assertFalse(repair.valid(next))
            val patch = repair.plan(next)
            assertEquals(next.bytes-4,patch.remaining())
            repair.fill(patch,{ a,b -> bytes(updated,a,b) }) {}
            assertTrue(repair.commit(patch))
            assertTrue(repair.valid(next))
            repair.prune(Index(listOf(next),emptyMap()))
            assertFalse(store.archive(old).exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun rejectCorruptionAndInvalidDecodedDigest() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = PackStore(dir)
            val (p,data) = fixture("abcd")
            val plan = store.plan(p)
            plan.partial.writeBytes(ByteArray(data.size))
            assertFalse(store.commit(plan))
            val bad = Pack(p.path,p.hash,p.bytes,p.files.map { it.copy(hash = "0".repeat(64)) })
            plan.partial.writeBytes(data)
            assertTrue(runCatching { store.commit(store.plan(bad)) }.isFailure)
            assertFalse(store.archive(p).exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun ranges() {
        assertEquals(0L..9L,byteRange(null,10))
        assertEquals(2L..5L,byteRange("bytes=2-5",10))
        assertEquals(3L..9L,byteRange("bytes=3-",10))
        assertEquals(8L..9L,byteRange("bytes=-2",10))
        assertNull(byteRange("bytes=0-1,4-6",10))
        assertNull(byteRange("bytes=12-",10))
    }
    @Test fun liveSchemaAliasesPriorityAndTotals() {
        val digest = "a".repeat(64)
        fun pack(id: String) = """{"path":"/assets/packs/$id.bin","bytes":24,"sha256":"$digest"}"""
        fun asset(id: String) = """{"path":"/assets/$id","packPath":"/assets/packs/$id.bin","length":4,"offset":0,"sha256":"$digest","mime":"text/plain"}"""
        val json = """{"format":"sro-asset-pack-index","version":3,
          "groups":[{"packs":[${pack("a")},${pack("b")}]}],
          "assets":[${asset("a")},${asset("b")}],
          "aliases":[{"path":"/assets/alias","of":"/assets/b"}]}"""
        val order = """{"format":"sro-background-install","version":1,"tiers":[{"name":"interface","paths":["/assets/ALIAS"]}]}"""
        val index = parseIndex(json.reader(),order.reader())
        assertEquals("/assets/packs/b.bin",index.packs.first().path)
        assertFalse(index.canPlay(emptySet()))
        assertTrue(index.canPlay(setOf(digest)))
        assertSame(index.byPath["/assets/b"],index.byPath["/assets/alias"])
        assertEquals(48L,index.total)
        assertEquals(4L,index.decoded)
        assertTrue(runCatching { parseIndex(json.replace("/assets/a","/assets/../a").reader(),null) }.isFailure)
        assertTrue(runCatching { parseIndex(json.replace(digest,"invalid").reader(),null) }.isFailure)
    }

    @Test fun webViewSeeksOnlyOnce() {
        val data = ByteArray(1000) { it.toByte() }
        for (r in listOf("bytes=805-882", "bytes=0-63", "bytes=400-", "bytes=-5")) {
            val span = byteRange(r,data.size.toLong())!!
            webViewBody(data.inputStream(),span).use { body ->
                assertEquals(span,byteRange(r,body.available().toLong()))
                assertEquals(span.first,body.skip(span.first))
                assertArrayEquals(data.copyOfRange(span.first.toInt(),span.last.toInt()+1),body.readBytes())
            }
        }
    }

    @Test fun unusableArchiveHandsOffToNetwork() {
        val file = File.createTempFile("verified", ".bin")
        try {
            file.writeBytes(ByteArray(20))
            val archive = VerifiedArchive(file,20)
            archive.open()!!.close()
            file.writeBytes(ByteArray(10))
            assertNull(archive.open())
            file.delete()
            assertNull(archive.open())
        } finally { file.delete() }
    }

    @Test fun requireAllEssentialPacks() {
        val index = Index(emptyList(),emptyMap(),setOf("interface","combat","sounds"))
        assertFalse(index.canPlay(setOf("interface","combat","rest")))
        assertTrue(index.canPlay(setOf("interface","combat","sounds")))
        assertFalse(Index(emptyList(),emptyMap()).canPlay(emptySet()))
    }
}
