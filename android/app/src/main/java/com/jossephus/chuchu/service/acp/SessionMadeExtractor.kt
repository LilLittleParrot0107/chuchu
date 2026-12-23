package com.jossephus.chuchu.service.acp

import com.jossephus.chuchu.ui.screens.Queue.ChatMessage
import java.net.URI

enum class MadeKind {
    APP,
    PAGE,
    MEDIA,
    DOC,
    LINK,
}

data class MadeAsset(
    val id: String,
    val kind: MadeKind,
    val title: String,
    val pathOrUrl: String,
    val port: Int? = null,
    val subtitle: String = "",
)

object SessionMadeExtractor {

    private val LOCAL_APP_REGEX = Regex(
        pattern = """https?://(?:localhost|127\.0\.0\.1|0\.0\.0\.0):(\d{2,5})(?:/[^\s"'`\])<>]*)?""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    private val EXTERNAL_URL_REGEX = Regex(
        pattern = """https?://[^\s"'`\])<>]+""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    private val FILE_PATH_REGEX = Regex(
        pattern = """(?:^|[\s"'`(\[{:=,])((?:~|/)?[A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+)*\.(html|htm|svg|png|jpg|jpeg|webp|gif|mp4|webm|mov|mkv|kt|py|ts|tsx|js|jsx|md|json|yaml|yml|toml|rs|zig|go|sql|sh|css))(?=$|[\s"'`)\]}.,;:!?])""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    private val PAGE_EXTS = setOf("html", "htm", "svg")
    private val MEDIA_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "mp4", "webm", "mov", "mkv")
    private val DOC_EXTS = setOf(
        "kt", "py", "ts", "tsx", "js", "jsx", "md",
        "json", "yaml", "yml", "toml", "rs", "zig", "go", "sql", "sh", "css",
    )
    private val EDIT_TOOL_KEYWORDS = listOf("write", "edit", "create", "patch")
    private val READ_ONLY_TOOL_KEYWORDS = setOf(
        "read", "view", "cat", "stat", "list", "ls", "grep", "search", "find", "open",
    )
    private val CAMEL_BOUNDARY_REGEX = Regex("""([a-z0-9])([A-Z])""")
    private val TOOL_TOKEN_SPLIT_REGEX = Regex("""[^a-z0-9]+""")

    private val TRAILING_PUNCT = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'', '`')

    fun extract(messages: List<ChatMessage>, cwd: String = ""): List<MadeAsset> {
        val seenKeys = HashSet<String>()
        val results = ArrayList<MadeAsset>()

        val flat = flattenMessages(messages)
        for (idx in flat.lastIndex downTo 0) {
            val msg = flat[idx]
            val found = ArrayList<MadeAsset>()

            when (msg.role) {
                "assistant" -> {
                    extractFromText(msg.text, cwd, found)
                }
                "tool" -> {
                    val isReadOnly = isReadOnlyTool(msg.toolName)
                    val toolNameLower = msg.toolName.lowercase()
                    val isFileTool = !isReadOnly && EDIT_TOOL_KEYWORDS.any { toolNameLower.contains(it) }
                    if (isFileTool) {
                        extractDirectToolPath(msg.toolName, msg.desc, cwd)?.let { found.add(it) }
                    }
                    if (!isReadOnly) {
                        extractFromText(msg.desc, cwd, found)
                        msg.res?.let { extractFromText(it, cwd, found) }
                    }
                }
            }

            for (i in found.lastIndex downTo 0) {
                val asset = found[i]
                val key = dedupKey(asset)
                if (seenKeys.add(key)) {
                    results.add(asset)
                }
            }
        }
        return results
    }

    private fun flattenMessages(messages: List<ChatMessage>): List<ChatMessage> {
        val out = ArrayList<ChatMessage>(messages.size)
        for (msg in messages) {
            if (msg.role == "summary" && msg.children.isNotEmpty()) {
                out.addAll(flattenMessages(msg.children))
            } else {
                out.add(msg)
            }
        }
        return out
    }

    private fun extractFromText(rawText: String, cwd: String, out: MutableList<MadeAsset>) {
        if (rawText.isBlank()) return

        // Extract URLs first and mask their spans so URLs are never misclassified as local file paths.
        val masked = StringBuilder(rawText)
        val urlAssets = ArrayList<Pair<Int, MadeAsset>>()

        for (match in EXTERNAL_URL_REGEX.findAll(rawText)) {
            val rawUrl = trimTrailingPunct(match.value)
            val rangeEnd = match.range.first + rawUrl.length
            val tokenEnd = rawText.indexOfAny(charArrayOf(' ', '\t', '\n', '\r', '"', '\'', '`', ')', ']'), match.range.first)
                .let { if (it < 0) rawText.length else it }
            val fullToken = rawText.substring(match.range.first, maxOf(rangeEnd, tokenEnd))
            for (i in match.range.first until minOf(tokenEnd, masked.length)) {
                masked.setCharAt(i, ' ')
            }
            if (isPlaceholder(rawUrl) || isPlaceholder(fullToken)) continue

            val localMatch = LOCAL_APP_REGEX.matchEntire(rawUrl)
            if (localMatch != null) {
                val port = localMatch.groupValues[1].toIntOrNull() ?: continue
                if (port !in 1..65535) continue
                val normalized = normalizeUrl(rawUrl)
                urlAssets.add(
                    match.range.first to MadeAsset(
                        id = "app:$port",
                        kind = MadeKind.APP,
                        title = "localhost:$port",
                        pathOrUrl = normalized,
                        port = port,
                        subtitle = normalized,
                    ),
                )
            } else {
                val normalized = normalizeUrl(rawUrl)
                val host = runCatching { URI(normalized).host }.getOrNull().orEmpty()
                if (host.isBlank() || isLocalHost(host)) continue
                urlAssets.add(
                    match.range.first to MadeAsset(
                        id = "link:$normalized",
                        kind = MadeKind.LINK,
                        title = host,
                        pathOrUrl = normalized,
                        subtitle = normalized,
                    ),
                )
            }
        }

        val maskedText = masked.toString()
        val pathAssets = ArrayList<Pair<Int, MadeAsset>>()
        for (match in FILE_PATH_REGEX.findAll(maskedText)) {
            val rawPath = trimTrailingPunct(match.groupValues[1])
            val ext = match.groupValues[2].lowercase()
            if (isPlaceholder(rawPath)) continue
            val kind = classifyExtension(ext) ?: continue
            val resolved = resolvePath(rawPath, cwd) ?: continue
            if (isPlaceholder(resolved)) continue
            pathAssets.add(
                match.range.first to buildFileAsset(kind, resolved),
            )
        }

        // Preserve source order within the text so reversed insertion keeps the last mention first.
        val combined = ArrayList<Pair<Int, MadeAsset>>(urlAssets.size + pathAssets.size)
        combined.addAll(urlAssets)
        combined.addAll(pathAssets)
        combined.sortBy { it.first }
        for ((_, asset) in combined) {
            out.add(asset)
        }
    }

    private fun isReadOnlyTool(toolName: String): Boolean {
        if (toolName.isBlank()) return false
        val snake = CAMEL_BOUNDARY_REGEX.replace(toolName, "$1_$2").lowercase()
        val tokens = snake.split(TOOL_TOKEN_SPLIT_REGEX)
        return tokens.any { it in READ_ONLY_TOOL_KEYWORDS }
    }

    private fun extractDirectToolPath(toolName: String, desc: String, cwd: String): MadeAsset? {
        if (isReadOnlyTool(toolName)) return null
        val trimmed = trimTrailingPunct(desc.trim())
        if (trimmed.isEmpty() || trimmed.contains('\n') || isPlaceholder(trimmed)) return null
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return null
        }
        // Only treat single token descriptions as direct file paths.
        if (trimmed.any { it.isWhitespace() }) return null
        val fileName = trimmed.substringAfterLast('/')
        if (fileName.isBlank()) return null
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val kind = classifyExtension(ext) ?: MadeKind.DOC
        val resolved = resolvePath(trimmed, cwd) ?: return null
        return buildFileAsset(kind, resolved)
    }

    private fun buildFileAsset(kind: MadeKind, resolvedPath: String): MadeAsset {
        val fileName = resolvedPath.substringAfterLast('/').ifBlank { resolvedPath }
        val parentDir = resolvedPath.substringBeforeLast('/', "")
        return MadeAsset(
            id = "${kind.name.lowercase()}:$resolvedPath",
            kind = kind,
            title = fileName,
            pathOrUrl = resolvedPath,
            subtitle = parentDir,
        )
    }

    private fun classifyExtension(ext: String): MadeKind? = when (ext) {
        in PAGE_EXTS -> MadeKind.PAGE
        in MEDIA_EXTS -> MadeKind.MEDIA
        in DOC_EXTS -> MadeKind.DOC
        else -> null
    }

    private fun resolvePath(raw: String, cwd: String): String? {
        val cleaned = raw.replace('\\', '/').trim()
        if (cleaned.isEmpty()) return null
        val normalized = if (cleaned.startsWith("/") || cleaned.startsWith("~/")) {
            collapseSlashes(cleaned)
        } else if (cwd.isNotBlank()) {
            val base = cwd.replace('\\', '/').trimEnd('/')
            val rel = cleaned.removePrefix("./")
            collapseSlashes("$base/$rel")
        } else {
            collapseSlashes(cleaned.removePrefix("./"))
        }
        return normalized.takeIf { it.isNotBlank() }
    }

    private fun collapseSlashes(path: String): String {
        val out = StringBuilder(path.length)
        var prevSlash = false
        for (ch in path) {
            if (ch == '/') {
                if (!prevSlash) out.append(ch)
                prevSlash = true
            } else {
                out.append(ch)
                prevSlash = false
            }
        }
        return out.toString()
    }

    private fun normalizeUrl(url: String): String =
        trimTrailingPunct(url.trim()).trimEnd('/')

    private fun trimTrailingPunct(s: String): String {
        var end = s.length
        while (end > 0 && s[end - 1] in TRAILING_PUNCT) {
            end--
        }
        return if (end == s.length) s else s.substring(0, end)
    }

    private fun isLocalHost(host: String): Boolean {
        val lower = host.lowercase()
        return lower == "localhost" || lower == "127.0.0.1" || lower == "0.0.0.0"
    }

    private fun isPlaceholder(text: String): Boolean =
        text.contains("...") ||
            text.contains('…') ||
            text.contains('<') ||
            text.contains('>') ||
            text.contains('*') ||
            text.contains('{') ||
            text.contains('}')

    private fun dedupKey(asset: MadeAsset): String = when {
        asset.kind == MadeKind.APP && asset.port != null -> "app:${asset.port}"
        else -> "${asset.kind.name.lowercase()}:${asset.pathOrUrl.trimEnd('/')}"
    }
}
