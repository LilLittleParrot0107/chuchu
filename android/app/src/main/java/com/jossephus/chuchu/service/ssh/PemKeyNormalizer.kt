package com.jossephus.chuchu.service.ssh

private val PEM_ENVELOPE_REGEX = Regex(
    pattern = """(-----BEGIN [^-]+-----)(.*?)(-----END [^-]+-----)""",
    options = setOf(RegexOption.DOT_MATCHES_ALL),
)

/**
 * Normalizes pasted or imported PEM/OpenSSH private keys:
 * - trims surrounding whitespace and matching enclosing quotes (`"` or `'`)
 * - normalizes CRLF/CR line endings to LF
 * - repairs single-line pasted PEM keys by restoring newlines around the
 *   BEGIN/END markers and wrapping the base64 body at 64 characters per line
 * - preserves already-valid multi-line keys (including legacy header blocks)
 */
fun normalizePemPrivateKey(raw: String): String {
    var cleaned = raw.trim()
    while (
        cleaned.length >= 2 &&
        ((cleaned.first() == '"' && cleaned.last() == '"') ||
            (cleaned.first() == '\'' && cleaned.last() == '\''))
    ) {
        cleaned = cleaned.substring(1, cleaned.length - 1).trim()
    }
    cleaned = cleaned.replace("\r\n", "\n").replace('\r', '\n')

    val match = PEM_ENVELOPE_REGEX.find(cleaned) ?: return cleaned
    val beginMarker = match.groupValues[1].trim()
    val rawBody = match.groupValues[2]
    val endMarker = match.groupValues[3].trim()

    val trimmedBody = rawBody.trim()
    if (trimmedBody.isEmpty()) return "$beginMarker\n$endMarker\n"

    // If the body already has multiple lines with reasonable line breaks, only ensure
    // clean newlines around markers and trailing LF so valid OpenSSH (70-char) keys
    // and legacy encrypted PEM headers stay intact.
    if (trimmedBody.contains('\n')) {
        val lines = trimmedBody.split('\n').map { it.trimEnd() }
        val looksFormatted = lines.all { it.length <= 80 }
        if (looksFormatted) {
            return "$beginMarker\n${lines.joinToString("\n")}\n$endMarker\n"
        }
    }

    // Repair single-line or unwrapped PEM bodies into 64-character base64 lines.
    val compact = trimmedBody.filterNot { it.isWhitespace() }
    val wrapped = compact.chunked(64).joinToString("\n")
    return "$beginMarker\n$wrapped\n$endMarker\n"
}
