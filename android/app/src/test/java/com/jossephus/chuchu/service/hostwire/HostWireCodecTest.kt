package com.jossephus.chuchu.service.hostwire

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HostWireCodecTest {
    @Test
    fun findMagicEndSkipsLoginShellNoise() {
        val noise = "Welcome to Ubuntu 24.04 LTS\nLast login: Mon Jan 1\n".toByteArray(Charsets.UTF_8)
        val combined = noise + HostWireCodec.MAGIC + byteArrayOf(1, 2, 3)
        val end = HostWireCodec.findMagicEnd(combined)
        assertEquals(noise.size + HostWireCodec.MAGIC.size, end)
    }

    @Test
    fun findMagicEndReturnsMinusOneWhenIncomplete() {
        val partial = HostWireCodec.MAGIC.copyOfRange(0, HostWireCodec.MAGIC.size - 1)
        assertEquals(-1, HostWireCodec.findMagicEnd(partial))
    }

    @Test
    fun findMagicEndRejectsExcessiveNoise() {
        val tooMuch = ByteArray(HostWireCodec.MAX_NOISE_BYTES + HostWireCodec.MAGIC.size + 1) { 'x'.code.toByte() }
        try {
            HostWireCodec.findMagicEnd(tooMuch)
            fail("Expected HostWireException for noise exceeding limit")
        } catch (e: HostWireException) {
            assertEquals("protocol", e.code)
        }
    }

    @Test
    fun rawFrameRoundtrip() {
        val payload = """{"svc":"fs","method":"stat","args":{"path":"~"}}""".toByteArray(Charsets.UTF_8)
        val encoded = HostWireCodec.encode(FrameKind.OPEN, 7, payload, allowDeflate = false)
        val decoded = HostWireCodec.decodeFrame(encoded)
        assertNotNull(decoded)
        val (frame, consumed) = decoded!!
        assertEquals(encoded.size, consumed)
        assertEquals(FrameKind.OPEN, frame.kind)
        assertEquals(HostWireCodec.FLAG_NONE, frame.flags)
        assertEquals(7, frame.streamId)
        assertArrayEquals(payload, frame.payload)
    }

    @Test
    fun standaloneDeflateRoundtripWhenLargeAndCompressible() {
        val payload = "hello hostwire compression ".repeat(80).toByteArray(Charsets.UTF_8)
        assertTrue(payload.size >= HostWireCodec.STANDALONE_DEFLATE_THRESHOLD)
        val encoded = HostWireCodec.encode(FrameKind.MSG, 3, payload, allowDeflate = true)
        assertTrue("Expected compressed frame to be smaller", encoded.size < payload.size)

        val (frame, consumed) = HostWireCodec.decodeFrame(encoded)!!
        assertEquals(encoded.size, consumed)
        assertEquals(FrameKind.MSG, frame.kind)
        assertEquals(HostWireCodec.FLAG_DEFLATE, frame.flags)
        assertEquals(3, frame.streamId)
        assertArrayEquals(payload, frame.payload)
    }

    @Test
    fun zctxMultiFrameRoundtrip() {
        val sender = StreamZlibContext()
        val receiver = StreamZlibContext()
        try {
            val msgs = listOf(
                """{"event":"pane_updated","pane_id":"t1","status":"working","text":"compiling project alpha beta gamma"}""",
                """{"event":"pane_updated","pane_id":"t1","status":"working","text":"compiling project alpha beta gamma step 2"}""",
                """{"event":"pane_updated","pane_id":"t1","status":"idle","text":"compiling project alpha beta gamma done"}""",
            ).map { it.toByteArray(Charsets.UTF_8) }

            val encodedSizes = mutableListOf<Int>()
            for ((idx, msg) in msgs.withIndex()) {
                val encoded = HostWireCodec.encode(FrameKind.MSG, 5, msg, zctx = sender)
                encodedSizes.add(encoded.size)
                val (frame, consumed) =
                    HostWireCodec.decodeFrame(encoded) { sid -> if (sid == 5) receiver else null }!!
                assertEquals(encoded.size, consumed)
                assertEquals(FrameKind.MSG, frame.kind)
                assertEquals(HostWireCodec.FLAG_DEFLATE_CTX, frame.flags)
                assertArrayEquals("frame $idx mismatch", msg, frame.payload)
            }
            assertTrue(
                "Expected later zctx frame (${encodedSizes.last()}) to benefit from shared history vs first (${encodedSizes.first()})",
                encodedSizes.last() < msgs.last().size,
            )
        } finally {
            sender.close()
            receiver.close()
        }
    }

    @Test
    fun creditEncodeDecode() {
        val encoded = HostWireCodec.encodeCredit(11, 524_288)
        val (frame, consumed) = HostWireCodec.decodeFrame(encoded)!!
        assertEquals(encoded.size, consumed)
        assertEquals(FrameKind.CREDIT, frame.kind)
        assertEquals(11, frame.streamId)
        assertEquals(HostWireCodec.FLAG_NONE, frame.flags)
        assertEquals(524_288, HostWireCodec.decodeCredit(frame.payload))
    }

    @Test
    fun endAndResetFramesDecode() {
        val endPayload = """{"error":{"code":"not_found","message":"missing","retryable":false}}""".toByteArray()
        val endFrame = HostWireCodec.decodeFrame(HostWireCodec.encode(FrameKind.END, 1, endPayload))!!.first
        assertEquals(FrameKind.END, endFrame.kind)
        assertArrayEquals(endPayload, endFrame.payload)

        val resetPayload = """{"code":"cancelled","message":"bye"}""".toByteArray()
        val resetFrame = HostWireCodec.decodeFrame(HostWireCodec.encode(FrameKind.RESET, 9, resetPayload))!!.first
        assertEquals(FrameKind.RESET, resetFrame.kind)
        assertEquals(HostWireCodec.FLAG_NONE, resetFrame.flags)
        assertArrayEquals(resetPayload, resetFrame.payload)
    }

    @Test
    fun invalidCompressionFlagsRejected() {
        val bad = ByteArray(9)
        ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(5)
            put((FrameKind.MSG.id or HostWireCodec.FLAG_INVALID).toByte())
            putInt(1)
        }
        try {
            HostWireCodec.decodeFrame(bad)
            fail("Expected HostWireException for 0xC0 flag")
        } catch (e: HostWireException) {
            assertEquals("protocol", e.code)
        }
    }

    @Test
    fun compressionFlagOnNonCompressibleKindRejected() {
        val bad = ByteArray(9)
        ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(5)
            put((FrameKind.OPEN.id or HostWireCodec.FLAG_DEFLATE).toByte())
            putInt(1)
        }
        try {
            HostWireCodec.decodeFrame(bad)
            fail("Expected HostWireException for compressed OPEN frame")
        } catch (e: HostWireException) {
            assertEquals("protocol", e.code)
        }
    }

    @Test
    fun incompleteFrameReturnsNull() {
        val full = HostWireCodec.encode(FrameKind.MSG, 1, """{"ok":true}""".toByteArray())
        assertNull(HostWireCodec.decodeFrame(full, full.size - 1))
        assertNull(HostWireCodec.decodeFrame(full, 4))
    }

    @Test
    fun wirePayloadLenTracksCompressedAndRawWireSize() {
        val rawPayload = """{"ping":true}""".toByteArray(Charsets.UTF_8)
        val rawEncoded = HostWireCodec.encode(FrameKind.MSG, 1, rawPayload, allowDeflate = false)
        val rawFrame = HostWireCodec.decodeFrame(rawEncoded)!!.first
        assertEquals(rawPayload.size, rawFrame.wirePayloadLen)
        assertEquals(rawEncoded.size - HostWireCodec.HEADER_BYTES, rawFrame.wirePayloadLen)

        val largePayload = "compressible-data-".repeat(120).toByteArray(Charsets.UTF_8)
        val deflatedEncoded = HostWireCodec.encode(FrameKind.MSG, 2, largePayload, allowDeflate = true)
        val deflatedFrame = HostWireCodec.decodeFrame(deflatedEncoded)!!.first
        assertEquals(HostWireCodec.FLAG_DEFLATE, deflatedFrame.flags)
        assertEquals(deflatedEncoded.size - HostWireCodec.HEADER_BYTES, deflatedFrame.wirePayloadLen)
        assertTrue(deflatedFrame.wirePayloadLen < largePayload.size)

        val sender = StreamZlibContext()
        val receiver = StreamZlibContext()
        try {
            val zctxEncoded = HostWireCodec.encode(FrameKind.DATA, 3, largePayload, zctx = sender)
            val zctxFrame = HostWireCodec.decodeFrame(zctxEncoded) { if (it == 3) receiver else null }!!.first
            assertEquals(HostWireCodec.FLAG_DEFLATE_CTX, zctxFrame.flags)
            assertEquals(zctxEncoded.size - HostWireCodec.HEADER_BYTES, zctxFrame.wirePayloadLen)
            assertTrue(zctxFrame.wirePayloadLen < largePayload.size)
        } finally {
            sender.close()
            receiver.close()
        }
    }

    @Test
    fun dataFrameEnforcesMaxDataAndMaxDataZctx() {
        val okRaw = HostWireCodec.encode(FrameKind.DATA, 1, ByteArray(HostWireCodec.MAX_DATA), allowDeflate = false)
        assertEquals(HostWireCodec.HEADER_BYTES + HostWireCodec.MAX_DATA, okRaw.size)

        try {
            HostWireCodec.encode(FrameKind.DATA, 1, ByteArray(HostWireCodec.MAX_DATA + 1), allowDeflate = false)
            fail("Expected HostWireException for DATA exceeding MAX_DATA")
        } catch (e: HostWireException) {
            assertEquals("too_large", e.code)
        }

        val zctx = StreamZlibContext()
        try {
            val okZctx = HostWireCodec.encode(FrameKind.DATA, 2, ByteArray(HostWireCodec.MAX_DATA_ZCTX), zctx = zctx)
            assertTrue(okZctx.size > HostWireCodec.HEADER_BYTES)
            try {
                HostWireCodec.encode(FrameKind.DATA, 2, ByteArray(HostWireCodec.MAX_DATA_ZCTX + 1), zctx = zctx)
                fail("Expected HostWireException for zctx DATA exceeding MAX_DATA_ZCTX")
            } catch (e: HostWireException) {
                assertEquals("too_large", e.code)
            }
        } finally {
            zctx.close()
        }
    }
}
