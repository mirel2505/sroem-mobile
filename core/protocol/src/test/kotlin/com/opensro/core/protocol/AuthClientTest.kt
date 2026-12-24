package com.opensro.core.protocol

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AuthClientTest {
    @Test
    fun `normalizeTransportEndpoints strips transport ws path and switches scheme`() {
        val (httpBase, wsUrl) = OpenSroAuthClient.normalizeTransportEndpoints("https://play.opensro.online/transport/ws")
        assertEquals("https://play.opensro.online", httpBase)
        assertEquals("wss://play.opensro.online/transport/ws", wsUrl)

        val (localHttp, localWs) = OpenSroAuthClient.normalizeTransportEndpoints("http://127.0.0.1:8787/shards/1")
        assertEquals("http://127.0.0.1:8787/shards/1", localHttp)
        assertEquals("ws://127.0.0.1:8787/shards/1/transport/ws", localWs)

        val (relHttp, relWs) = OpenSroAuthClient.normalizeTransportEndpoints(
            "/shards/global-official",
            "https://opensro.online/api",
        )
        assertEquals("https://opensro.online/shards/global-official", relHttp)
        assertEquals("wss://opensro.online/shards/global-official/transport/ws", relWs)
    }

    @Test
    fun `fetchServers handles 200 and throws ProtocolOutdatedException on 426`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("/api").toString()
            val client = OpenSroAuthClient(OkHttpClient(), protocolVersion = 29)

            server.enqueue(
                MockResponse()
                    .setResponseCode(426)
                    .setBody("""{"error":"client-outdated","protocol":28}"""),
            )
            val ex = assertFailsWith<ProtocolOutdatedException> {
                client.fetchServers(base)
            }
            assertEquals(29, ex.clientProtocol)
            assertEquals(28, ex.serverProtocol)

            val okClient = OpenSroAuthClient(OkHttpClient(), protocolVersion = 28)
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""[{"id":"global-official","name":"OpenSRO","onlinePlayers":120,"capacity":1000,"operating":true,"transportUrl":"https://play.opensro.online/transport/ws"}]"""),
            )
            val list = okClient.fetchServers(base)
            assertEquals(1, list.size)
            assertEquals("OpenSRO", list[0].name)
            assertEquals(120, list[0].onlinePlayers)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `login and fetchRoster parse valid responses`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("/api").toString()
            val client = OpenSroAuthClient(OkHttpClient(), protocolVersion = 28)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ok":true,"sessionToken":"sess-1","divisionId":"global-official","transportUrl":"https://play.opensro.online/transport/ws","transportRoute":false,"nextScene":"character-select","nativeServerName":"OpenSRO"}"""),
            )
            val session = client.login(base, "user1", "pass1", "global-official")
            assertEquals("sess-1", session.sessionToken)
            assertEquals("OpenSRO", session.nativeServerName)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"characterRosterContractVersion":2,"action":2,"nativeResult":1,"characters":[{"id":7,"name":"TraderLee","level":42,"maxHp":1400,"maxMp":900,"skillPoints":1520,"regionId":25000,"deletePending":false}]}"""),
            )
            val roster = client.fetchRoster(session)
            assertEquals(1, roster.size)
            assertEquals("TraderLee", roster[0].name)
            assertEquals(42, roster[0].level)

            val loginReq = server.takeRequest()
            assertEquals("POST", loginReq.method)
            val rosterReq = server.takeRequest()
            assertEquals("GET", rosterReq.method)
            assertEquals("Bearer sess-1", rosterReq.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }
}
