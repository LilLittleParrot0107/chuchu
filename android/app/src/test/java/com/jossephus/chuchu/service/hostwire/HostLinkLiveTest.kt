package com.jossephus.chuchu.service.hostwire

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

class HostLinkLiveTest {
    private val herdrHostBin = File("/home/a/.herdr-mobile/bin/herdr-host")

    @Test
    fun liveProtocolAgainstLocalHerdrHost() = runBlocking {
        assumeTrue("herdr-host binary not present at ${herdrHostBin.absolutePath}", herdrHostBin.canExecute())

        val transport = ProcessHostTransport(listOf(herdrHostBin.absolutePath, "serve"))
        val link = HostLink(transport)
        try {
            link.connect()

            val info = link.hostInfo
            assertNotNull("hostInfo should be populated from HELLO", info)
            assertTrue("host version blank", info!!.version.isNotBlank())
            assertTrue("host home blank", info.home.isNotBlank())
            assertTrue("expected fs service in ${link.services}", "fs" in link.services)
            assertTrue("expected keeper service in ${link.services}", "keeper" in link.services)
            assertTrue("expected herdrctl service in ${link.services}", "herdrctl" in link.services)

            // keeper.list returns a JSON array (often zlib-compressed with flag 0x80)
            val keepers = link.callArray("keeper", "list")
            assertNotNull(keepers)

            // herdrctl.status returns {running: bool, socket: string}
            val status = link.call("herdrctl", "status")
            assertTrue("herdrctl.status missing 'running'", status.has("running"))
            assertTrue("herdrctl.status missing 'socket'", status.has("socket"))

            // HostFilesService over live link
            val files = HostFilesService(link)
            val realHome = files.realPath("~")
            assertEquals(info.home, realHome)

            val homeStat = files.stat("~")
            assertEquals("dir", homeStat.kind)

            val entries = files.list("~")
            assertTrue("expected home directory to be non-empty", entries.isNotEmpty())

            // Verify END error surfaces cleanly as HostWireException
            try {
                files.stat("/definitely-missing-kohi-live-test-path-xyz")
                fail("Expected HostWireException(not_found)")
            } catch (e: HostWireException) {
                assertEquals("not_found", e.code)
            }

            // Verify fs.read with zctx=true works end-to-end against real herdr-host
            val bashrc = File(info.home, ".bashrc")
            if (bashrc.isFile && bashrc.length() > 100) {
                val readStream =
                    link.openStream(
                        "fs",
                        "read",
                        org.json.JSONObject()
                            .put("path", bashrc.absolutePath)
                            .put("offset", 0)
                            .put("length", 2000)
                            .put("z", true),
                        zctx = true,
                    )
                val received = java.io.ByteArrayOutputStream()
                for (event in readStream.incoming) {
                    when (event) {
                        is HostStreamEvent.Data -> received.write(event.bytes)
                        is HostStreamEvent.End -> HostLink.checkEndError(event.json)
                        else -> Unit
                    }
                }
                assertTrue("expected zctx read bytes", received.size() > 0)
                val expectedPrefix = bashrc.inputStream().use { it.readNBytes(received.size()) }
                assertTrue(
                    "zctx fs.read content mismatch",
                    expectedPrefix.contentEquals(received.toByteArray()),
                )
            }

            // HostPortsService over live link
            val portsService = HostPortsService(link)
            val listeners = portsService.list()
            assertNotNull("ports.list should return non-null list", listeners)

            val recentSearch = files.search(info.home, "", modifiedWithinSeconds = 86400, maxResults = 10)
            assertNotNull("fs.search modifiedWithinSeconds should return non-null", recentSearch)

            val verifyResults =
                HostVerifyService(link).verify(
                    listOf(
                        VerifyTarget.Path("home", info.home),
                        VerifyTarget.Path("missing", "/definitely-missing-kohi-verify-xyz"),
                    ),
                )
            assertEquals("expected home path to exist", true, verifyResults["home"]?.exists)
            assertEquals("expected missing path not to exist", false, verifyResults["missing"]?.exists)

            val probePort = listeners.firstOrNull()?.port ?: 1
            val probeOk = portsService.probe(probePort)
            if (listeners.isNotEmpty()) assertTrue("expected listening port $probePort to probe open", probeOk)

            // HostHerdrService over live link (also dump raw pane.list schema)
            val panes =
                if (status.optBoolean("running")) {
                    HostHerdrService(link).use { herdr ->
                        val rawPaneList = herdr.rpc("pane.list", org.json.JSONObject())
                        val rawResult = rawPaneList.opt("result")
                        val rawKeys = rawPaneList.keys().asSequence().toList()
                        val resultDesc =
                            when (rawResult) {
                                is org.json.JSONObject -> {
                                    val rKeys = rawResult.keys().asSequence().toList()
                                    val sampleArr = rawResult.optJSONArray("panes")
                                    val sampleKeys =
                                        sampleArr?.optJSONObject(0)?.keys()?.asSequence()?.toList()
                                    "JSONObject(keys=$rKeys, samplePaneKeys=$sampleKeys)"
                                }
                                is org.json.JSONArray -> {
                                    val sampleKeys =
                                        rawResult.optJSONObject(0)?.keys()?.asSequence()?.toList()
                                    "JSONArray(len=${rawResult.length()}, samplePaneKeys=$sampleKeys)"
                                }
                                else -> "${rawResult?.javaClass?.simpleName}($rawResult)"
                            }
                        println("pane.list raw keys=$rawKeys result=$resultDesc")
                        herdr.listPanes()
                    }
                } else {
                    println("herdr not running; skipping pane.list live assertion")
                    emptyList()
                }
            assertNotNull("pane.list should return non-null list", panes)

            println(
                "HostLinkLiveTest OK: host=${info.hostname} v=${info.version} " +
                    "services=${link.services} keepers=${keepers.length()} " +
                    "herdrRunning=${status.optBoolean("running")} home=$realHome " +
                    "entries=${entries.size} listeners=${listeners.size} panes=${panes.size} " +
                    "recent=${recentSearch.entries.size} probe($probePort)=$probeOk",
            )
        } finally {
            link.close()
        }
    }

    @Test
    fun liveAcpAttachAndHistoryAgainstLocalHerdrHost() = runBlocking {
        assumeTrue("herdr-host binary not present at ${herdrHostBin.absolutePath}", herdrHostBin.canExecute())

        val transport = ProcessHostTransport(listOf(herdrHostBin.absolutePath, "serve"))
        val link = HostLink(transport)
        try {
            link.connect()
            val keepersArr = link.callArray("keeper", "list")
            val keepers = com.jossephus.chuchu.service.acp.parseKeepers(keepersArr)
            println("LIVE_ACP: keepers=${keepers.size} -> ${keepers.map { "${it.id}:${it.agent}:${it.state}:sid=${it.sessionId}" }}")

            // 1. Test keeper.history
            val histRes = runCatching {
                link.call("keeper", "history", org.json.JSONObject().put("agent", "antigravity_cli"))
            }
            println("LIVE_ACP: keeper.history result=${histRes.getOrNull()?.toString()?.take(300) ?: histRes.exceptionOrNull()}")

            // 2. Test attaching to an already-running keeper (read-only: no prompt)
            val running = keepers.firstOrNull { it.state == "running" && !it.sessionId.isNullOrBlank() }
            if (running != null) {
                val client = com.jossephus.chuchu.service.acp.AcpClient.attach(link, running)
                try {
                    val st = client.state.value
                    println(
                        "LIVE_ACP: attached id=${running.id} sid=${st.sessionId} " +
                            "items=${st.items.size} replaying=${st.replaying} " +
                            "error=${st.error} sample=${st.items.take(5).map { it.javaClass.simpleName }}"
                    )
                    assertTrue("expected non-empty transcript after attach+loadSession", st.items.isNotEmpty())
                } finally {
                    client.close()
                }
            } else {
                println("LIVE_ACP: no running keeper with sessionId found")
            }
        } finally {
            link.close()
        }
    }
}
