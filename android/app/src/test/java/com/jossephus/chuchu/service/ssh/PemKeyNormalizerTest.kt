package com.jossephus.chuchu.service.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PemKeyNormalizerTest {

    @Test
    fun indentedMultiLineOpenSshKey_trimsLeadingAndTrailingWhitespace() {
        val raw = """
            "
              -----BEGIN OPENSSH PRIVATE KEY-----
                b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW   
                QyNTUxOQAAACAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEAAAAFAHNz   
                aC1lZDI1NTE5AAAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA   
              -----END OPENSSH PRIVATE KEY-----
            "
        """.trimIndent()

        val normalized = normalizePemPrivateKey(raw)
        val lines = normalized.lines()

        assertEquals("-----BEGIN OPENSSH PRIVATE KEY-----", lines[0])
        assertEquals("b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW", lines[1])
        assertEquals("QyNTUxOQAAACAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEAAAAFAHNz", lines[2])
        assertEquals("aC1lZDI1NTE5AAAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", lines[3])
        assertEquals("-----END OPENSSH PRIVATE KEY-----", lines[4])
        assertEquals("", lines[5])
        assertTrue(lines.drop(1).dropLast(2).all { it == it.trim() })
    }

    @Test
    fun singleLineEd25519Key_wrapsBodyInto64CharLines() {
        val body = "A".repeat(130)
        val raw = "-----BEGIN OPENSSH PRIVATE KEY----- $body -----END OPENSSH PRIVATE KEY-----"

        val normalized = normalizePemPrivateKey(raw)
        val lines = normalized.lines()

        assertEquals("-----BEGIN OPENSSH PRIVATE KEY-----", lines[0])
        assertEquals("A".repeat(64), lines[1])
        assertEquals("A".repeat(64), lines[2])
        assertEquals("AA", lines[3])
        assertEquals("-----END OPENSSH PRIVATE KEY-----", lines[4])
        assertEquals("", lines[5])
    }

    @Test
    fun legacyEncryptedPem_multiLine_trimsIndentationAndPreservesBlankLineAfterHeaders() {
        val raw = listOf(
            "  -----BEGIN RSA PRIVATE KEY-----",
            "    Proc-Type: 4,ENCRYPTED   ",
            "    DEK-Info: AES-128-CBC,0123456789ABCDEF0123456789ABCDEF  ",
            "   ",
            "    MIIEowIBAAKCAQEAtestlineone1234567890   ",
            "    MIIEowIBAAKCAQEAtestlinetwo1234567890   ",
            "  -----END RSA PRIVATE KEY-----",
        ).joinToString("\n")

        val normalized = normalizePemPrivateKey(raw)
        val expected = listOf(
            "-----BEGIN RSA PRIVATE KEY-----",
            "Proc-Type: 4,ENCRYPTED",
            "DEK-Info: AES-128-CBC,0123456789ABCDEF0123456789ABCDEF",
            "",
            "MIIEowIBAAKCAQEAtestlineone1234567890",
            "MIIEowIBAAKCAQEAtestlinetwo1234567890",
            "-----END RSA PRIVATE KEY-----",
            "",
        ).joinToString("\n")

        assertEquals(expected, normalized)
    }

    @Test
    fun legacyEncryptedPem_singleLine_preservesHeadersAndBlankLineSeparatelyFromBase64() {
        val body = "B".repeat(130)
        val raw =
            "-----BEGIN RSA PRIVATE KEY----- " +
                "Proc-Type: 4,ENCRYPTED " +
                "DEK-Info: AES-128-CBC,0123456789ABCDEF0123456789ABCDEF " +
                "$body " +
                "-----END RSA PRIVATE KEY-----"

        val normalized = normalizePemPrivateKey(raw)
        val lines = normalized.lines()

        assertEquals("-----BEGIN RSA PRIVATE KEY-----", lines[0])
        assertEquals("Proc-Type: 4,ENCRYPTED", lines[1])
        assertEquals("DEK-Info: AES-128-CBC,0123456789ABCDEF0123456789ABCDEF", lines[2])
        assertEquals("", lines[3])
        assertEquals("B".repeat(64), lines[4])
        assertEquals("B".repeat(64), lines[5])
        assertEquals("BB", lines[6])
        assertEquals("-----END RSA PRIVATE KEY-----", lines[7])
        assertEquals("", lines[8])
        assertFalse(lines[4].contains("Proc-Type"))
        assertFalse(lines[4].contains("DEK-Info"))
    }
}
