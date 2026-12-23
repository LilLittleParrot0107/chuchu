package com.jossephus.chuchu.service.ssh

private val PEM_ENVELOPE_REGEX = Regex(
    pattern = """(-----BEGIN [^-]+-----)(.*?)(-----END [^-]+-----)""",
    options = setOf(RegexOption.DOT_MATCHES_ALL),
)

private val PROC_TYPE_HEADER_REGEX = Regex(
    pattern = """Proc-Type:\s*\d+\s*,\s*[A-Za-z0-9_-]+(?=\s|$)""",
    options = setOf(RegexOption.IGNORE_CASE),
)

private val DEK_INFO_HEADER_REGEX = Regex(
    pattern = """DEK-Info:\s*[A-Za-z0-9_-]+(?:\s*,\s*[0-9A-Fa-f]+)?(?=\s|$)""",
    options = setOf(RegexOption.IGNORE_CASE),
)

/**
 * Normalizes pasted or imported PEM/OpenSSH private keys:
 * - trims surrounding whitespace and matching enclosing quotes (`"` or `'`)
 * - normalizes CRLF/CR line endings to LF
 * - repairs single-line pasted PEM keys by restoring newlines around the
 *   BEGIN/END markers, preserving legacy `Proc-Type`/`DEK-Info` headers with
 *   a separating blank line, and wrapping the base64 body at 64 characters per line
 * - preserves already-valid multi-line keys (trimming leading/trailing whitespace
 *   per line while retaining blank lines after headers)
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

    // If the body already has multiple lines with reasonable line breaks, trim
    // leading/trailing whitespace on each line while preserving blank lines
    // (such as the blank line after legacy DEK-Info headers).
    if (trimmedBody.contains('\n')) {
        val lines = trimmedBody.split('\n').map { it.trim() }
        val looksFormatted = lines.all { it.length <= 80 }
        if (looksFormatted) {
            return "$beginMarker\n${lines.joinToString("\n")}\n$endMarker\n"
        }
    }

    // Repair single-line or unwrapped PEM bodies: extract legacy Proc-Type /
    // DEK-Info headers first so they are never collapsed into the base64 body.
    val headers = mutableListOf<String>()
    var remaining = trimmedBody
    PROC_TYPE_HEADER_REGEX.find(remaining)?.let { m ->
        headers.add(m.value.trim())
        remaining = remaining.removeRange(m.range)
    }
    DEK_INFO_HEADER_REGEX.find(remaining)?.let { m ->
        headers.add(m.value.trim())
        remaining = remaining.removeRange(m.range)
    }

    val compact = remaining.filterNot { it.isWhitespace() }
    val wrapped = compact.chunked(64).joinToString("\n")
    val body = when {
        headers.isNotEmpty() && wrapped.isNotEmpty() ->
            "${headers.joinToString("\n")}\n\n$wrapped"
        headers.isNotEmpty() -> headers.joinToString("\n")
        else -> wrapped
    }
    return "$beginMarker\n$body\n$endMarker\n"
}
