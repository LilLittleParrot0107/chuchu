package com.jossephus.chuchu.service.acp

import com.jossephus.chuchu.ui.screens.Queue.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionMadeExtractorTest {

    @Test
    fun extractsAllFiveMadeKindsAndResolvesRelativePathsAgainstCwd() {
        val messages = listOf(
            ChatMessage(
                role = "tool",
                uuid = "t1",
                ts = "1",
                toolName = "write_file",
                desc = "src/Main.kt",
                res = "Created src/Main.kt",
            ),
            ChatMessage(
                role = "tool",
                uuid = "t2",
                ts = "2",
                toolName = "bash",
                desc = "render chart",
                res = "Saved output to ./out/preview.png",
            ),
            ChatMessage(
                role = "assistant",
                uuid = "a1",
                ts = "3",
                text = "Built dist/index.html and deployed docs at https://example.com/guide. " +
                    "Dev server listening on http://localhost:5173/app",
            ),
        )

        val assets = SessionMadeExtractor.extract(messages, cwd = "/home/user/proj")
        val byKind = assets.groupBy { it.kind }

        assertEquals(1, byKind[MadeKind.APP]?.size)
        val app = byKind.getValue(MadeKind.APP).single()
        assertEquals(5173, app.port)
        assertEquals("http://localhost:5173/app", app.pathOrUrl)

        assertEquals(1, byKind[MadeKind.PAGE]?.size)
        assertEquals("/home/user/proj/dist/index.html", byKind.getValue(MadeKind.PAGE).single().pathOrUrl)

        assertEquals(1, byKind[MadeKind.MEDIA]?.size)
        assertEquals("/home/user/proj/out/preview.png", byKind.getValue(MadeKind.MEDIA).single().pathOrUrl)

        assertEquals(1, byKind[MadeKind.DOC]?.size)
        assertEquals("/home/user/proj/src/Main.kt", byKind.getValue(MadeKind.DOC).single().pathOrUrl)

        assertEquals(1, byKind[MadeKind.LINK]?.size)
        assertEquals("https://example.com/guide", byKind.getValue(MadeKind.LINK).single().pathOrUrl)
    }

    @Test
    fun deduplicatesByNormalizedPathAndPortPreservingMostRecentFirst() {
        val messages = listOf(
            ChatMessage(
                role = "assistant",
                uuid = "a1",
                ts = "1",
                text = "Started http://127.0.0.1:3000/ and wrote src/app.ts and https://example.com/docs/",
            ),
            ChatMessage(
                role = "tool",
                uuid = "t1",
                ts = "2",
                toolName = "edit",
                desc = "/repo/web/src/app.ts",
                res = "updated",
            ),
            ChatMessage(
                role = "assistant",
                uuid = "a2",
                ts = "3",
                text = "Also check https://example.com/docs and open http://localhost:3000/dashboard",
            ),
        )

        val assets = SessionMadeExtractor.extract(messages, cwd = "/repo/web")

        assertEquals(3, assets.size)
        // Most recent first within the latest message: dashboard (3000) before example.com/docs before src/app.ts
        assertEquals(MadeKind.APP, assets[0].kind)
        assertEquals(3000, assets[0].port)
        assertEquals("http://localhost:3000/dashboard", assets[0].pathOrUrl)

        assertEquals(MadeKind.LINK, assets[1].kind)
        assertEquals("https://example.com/docs", assets[1].pathOrUrl)

        assertEquals(MadeKind.DOC, assets[2].kind)
        assertEquals("/repo/web/src/app.ts", assets[2].pathOrUrl)
    }

    @Test
    fun ignoresPlaceholdersAndDoesNotMisclassifyUrlsAsLocalFiles() {
        val messages = listOf(
            ChatMessage(
                role = "assistant",
                uuid = "a1",
                ts = "1",
                text = "Example: <path>/index.html, src/.../file.kt, https://example.com/<id>, " +
                    "http://localhost:<port>, real asset https://cdn.example.com/banner.png",
            ),
        )

        val assets = SessionMadeExtractor.extract(messages, cwd = "/work")

        assertEquals(1, assets.size)
        assertEquals(MadeKind.LINK, assets[0].kind)
        assertEquals("https://cdn.example.com/banner.png", assets[0].pathOrUrl)
        assertFalse(assets.any { it.kind == MadeKind.PAGE })
        assertFalse(assets.any { it.kind == MadeKind.MEDIA })
        assertFalse(assets.any { it.kind == MadeKind.DOC })
        assertFalse(assets.any { it.kind == MadeKind.APP })
    }

    @Test
    fun extractsToolCallsFromCollapsedSummaryChildrenAndClassifiesWriteToolByExtension() {
        val messages = listOf(
            ChatMessage(
                role = "summary",
                uuid = "sum1",
                ts = "1",
                children = listOf(
                    ChatMessage(
                        role = "tool",
                        uuid = "tc1",
                        ts = "1",
                        toolName = "Write",
                        desc = "/proj/notes/report.md",
                    ),
                    ChatMessage(
                        role = "tool",
                        uuid = "tc2",
                        ts = "2",
                        toolName = "Write",
                        desc = "/proj/web/chart.svg",
                    ),
                    ChatMessage(
                        role = "tool",
                        uuid = "tc3",
                        ts = "3",
                        toolName = "create_file",
                        desc = "/proj/Makefile",
                    ),
                ),
            ),
        )

        val assets = SessionMadeExtractor.extract(messages, cwd = "/proj")
        assertEquals(3, assets.size)
        assertEquals(MadeKind.DOC, assets[0].kind)
        assertEquals("/proj/Makefile", assets[0].pathOrUrl)
        assertEquals(MadeKind.PAGE, assets[1].kind)
        assertEquals("/proj/web/chart.svg", assets[1].pathOrUrl)
        assertEquals(MadeKind.DOC, assets[2].kind)
        assertEquals("/proj/notes/report.md", assets[2].pathOrUrl)
        assertTrue(assets.all { it.title.isNotBlank() })
    }

    @Test
    fun doesNotClassifyReadOnlyFileToolsAsMadeDocs() {
        val messages = listOf(
            ChatMessage(
                role = "tool",
                uuid = "tr1",
                ts = "1",
                toolName = "read_file",
                desc = "/proj/notes/report.md",
                res = "Read /proj/src/Main.kt",
            ),
            ChatMessage(
                role = "tool",
                uuid = "tr2",
                ts = "2",
                toolName = "read_file",
                desc = "/proj/Makefile",
            ),
            ChatMessage(
                role = "tool",
                uuid = "tr3",
                ts = "3",
                toolName = "view_file",
                desc = "/proj/README.md",
            ),
        )

        val assets = SessionMadeExtractor.extract(messages, cwd = "/proj")
        assertTrue(assets.none { it.kind == MadeKind.DOC })
        assertTrue(assets.isEmpty())
    }
}
