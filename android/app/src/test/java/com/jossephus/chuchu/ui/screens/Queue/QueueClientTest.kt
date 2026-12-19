package com.jossephus.chuchu.ui.screens.Queue

import com.jossephus.chuchu.data.network.normalizeQueueBaseUrl
import com.jossephus.chuchu.testing.LoopbackHttpServer
import com.jossephus.chuchu.testing.RecordedHttpRequest
import com.jossephus.chuchu.testing.StubHttpResponse
import java.util.Collections
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueClientTest {

    @Test
    fun `url copy tu browser hoac api duoc dua ve goc qsrv`() {
        assertEquals("https://host.example/q", normalizeQueueBaseUrl(" https://host.example/q/ui/ "))
        assertEquals(
            "https://host.example/q",
            normalizeQueueBaseUrl("https://host.example/q/state?view=app"),
        )
        assertEquals("https://host.example/q", normalizeQueueBaseUrl("https://host.example/q/"))
    }

    @Test
    fun `client dung duoc url ui cu va van goi dung state route`() {
        val paths = Collections.synchronizedList(mutableListOf<String>())
        withServer(handler = { request ->
            paths += request.path
            StubHttpResponse(200, """{"rev":"r-ui","agents":[],"tasks":[]}""")
        }) { baseUrl ->
            val result = QueueClient("$baseUrl/ui", "", 1_000, 1_000).fetch(null)

            assertTrue(result is QueueClient.Fetch.Fresh)
            assertEquals(listOf("/state?view=app"), paths.toList())
        }
    }

    @Test
    fun `phan hoi 200 khong co rev khong duoc coi la da scan`() {
        withServer(handler = {
            StubHttpResponse(200, """{"agents":[],"tasks":[]}""")
        }) { baseUrl ->
            val result = QueueClient(baseUrl, "", 1_000, 1_000).fetch(null)

            assertTrue(result is QueueClient.Fetch.Failed)
            assertTrue((result as QueueClient.Fetch.Failed).message.contains("/q"))
        }
    }

    @Test
    fun `token cu bi 401 thi thu lai bang tailscale identity`() {
        val authHeaders = Collections.synchronizedList(mutableListOf<String?>())
        withServer(handler = { request ->
            val auth = request.headers["authorization"]
            authHeaders += auth
            if (auth == null) {
                StubHttpResponse(200, """{"rev":"r1","agents":[],"tasks":[]}""")
            } else {
                StubHttpResponse(401, """{"error":"bad token"}""")
            }
        }) { baseUrl ->
            val client = QueueClient(baseUrl, "stale-token", 1_000, 1_000)
            val result = client.fetch(null)

            assertTrue(result is QueueClient.Fetch.Fresh)
            assertEquals(listOf("Bearer stale-token", null), authHeaders.toList())
            assertTrue(client.recoveredWithoutToken)
        }
    }

    @Test
    fun `token rong khong gui authorization header`() {
        val authHeaders = Collections.synchronizedList(mutableListOf<String?>())
        withServer(handler = { request ->
            authHeaders += request.headers["authorization"]
            StubHttpResponse(200, """{"rev":"r2"}""")
        }) { baseUrl ->
            val client = QueueClient(baseUrl, "", 1_000, 1_000)
            val result = client.fetch(null)

            assertTrue(result is QueueClient.Fetch.Fresh)
            assertEquals(listOf<String?>(null), authHeaders.toList())
            assertFalse(client.recoveredWithoutToken)
        }
    }

    @Test
    fun `post bi 401 duoc thu lai dung mot lan voi cung payload`() {
        val payloads = Collections.synchronizedList(mutableListOf<String>())
        withServer(handler = { request ->
            payloads += request.body
            if (request.headers["authorization"] == null) {
                StubHttpResponse(200, """{"ok":true}""")
            } else {
                StubHttpResponse(401, """{"error":"bad token"}""")
            }
        }) { baseUrl ->
            val client = QueueClient(baseUrl, "stale-token", 1_000, 1_000)
            val result = client.chatSend("w3:p1", "run tests")

            assertTrue(result is QueueClient.Act.Ok)
            assertEquals(2, payloads.size)
            assertEquals(payloads[0], payloads[1])
            assertTrue(client.recoveredWithoutToken)
        }
    }

    @Test
    fun `switchAgyAccount gui dung payload va doc phan hoi thanh cong`() {
        val requests = Collections.synchronizedList(mutableListOf<RecordedHttpRequest>())
        withServer(handler = { request ->
            requests += request
            StubHttpResponse(200, """{"ok":true,"acc":"acc1"}""")
        }) { baseUrl ->
            val client = QueueClient(baseUrl, "", 1_000, 1_000)
            val result = client.switchAgyAccount("acc1")

            assertTrue(result is QueueClient.SwitchAccountResult.Ok)
            assertEquals("acc1", (result as QueueClient.SwitchAccountResult.Ok).acc)
            assertEquals(1, requests.size)
            assertEquals("/agy/switch", requests[0].path)
            assertTrue(requests[0].body.contains("\"target\":\"acc1\""))
            // Mặc định KHÔNG reload phiên agy — server có thể gõ /exit vào pane rảnh.
            assertTrue(requests[0].body.contains("\"reload_sessions\":false"))
        }
    }

    @Test
    fun `models parse current, catalog va variant`() {
        val requests = Collections.synchronizedList(mutableListOf<RecordedHttpRequest>())
        withServer(handler = { request ->
            requests += request
            StubHttpResponse(200, """{"ok":true,"agent":"opencode","current":{"providerID":"opencode-go","id":"deepseek-v4.1-flash","variant":"max","label":"DeepSeek V4.1 Flash 1214"},"models":[{"providerID":"opencode-go","id":"deepseek-v4.1-flash","name":"DeepSeek V4.1 Flash 1214","variants":["low","max"]},{"providerID":"agy","id":"","name":"bad","variants":[]}]}""")
        }) { baseUrl ->
            val res = QueueClient(baseUrl, "", 1_000, 1_000).models(pane = "w1:p1")
            assertTrue(res is QueueClient.ModelsFetch.Ok)
            res as QueueClient.ModelsFetch.Ok
            assertEquals("opencode", res.agent)
            assertEquals("deepseek-v4.1-flash", res.current?.id)
            assertEquals("max", res.current?.variant)
            assertEquals(1, res.models.size)
            assertEquals(listOf("low", "max"), res.models[0].variants)
            assertTrue(requests[0].path.contains("/models?pane=w1%3Ap1"))
        }
    }

    @Test
    fun `sessions parse live flags va launch gui session model`() {
        val requests = Collections.synchronizedList(mutableListOf<RecordedHttpRequest>())
        withServer(handler = { request ->
            requests += request
            if (request.path.startsWith("/sessions")) {
                StubHttpResponse(200, """{"ok":true,"sessions":[{"agent":"agy","id":"11111111-2222-3333-4444-555555555555","title":"old","cwd":"/home/a/x","updated":123,"live":true,"pane":"w1:p2"},{"agent":"opencode","id":"ses_1","title":"oc","cwd":"/home/a/y","updated":99}],"errors":{}}""")
            } else {
                StubHttpResponse(200, """{"ok":true,"pane":"w1:p9","name":"opencode-x","reused":false,"agent":"opencode","session_id":"ses_2"}""")
            }
        }) { baseUrl ->
            val client = QueueClient(baseUrl, "", 1_000, 1_000)
            val sess = client.sessions()
            assertTrue(sess is QueueClient.SessionsFetch.Ok)
            sess as QueueClient.SessionsFetch.Ok
            assertEquals(2, sess.sessions.size)
            assertTrue(sess.sessions[0].live)
            assertEquals("w1:p2", sess.sessions[0].pane)
            val launched = client.launch(
                LaunchRequest(
                    agent = "opencode",
                    cwd = "/home/a/x",
                    prompt = "hi",
                    sessionId = "ses_2",
                    model = AgentModelRef("opencode-go", "deepseek-v4.1-flash", "max", "DeepSeek"),
                ),
            )
            assertTrue(launched is QueueClient.LaunchResult.Ok)
            launched as QueueClient.LaunchResult.Ok
            assertEquals("w1:p9", launched.pane)
            val body = JSONObject(requests.last().body)
            assertEquals("ses_2", body.getString("session_id"))
            assertEquals("opencode-go", body.getJSONObject("model").getString("providerID"))
            assertEquals("max", body.getJSONObject("model").getString("variant"))
        }
    }

    private fun withServer(
        handler: (RecordedHttpRequest) -> StubHttpResponse,
        block: (String) -> Unit,
    ) {
        LoopbackHttpServer(handler).use { server -> block(server.baseUrl) }
    }
}
