package com.jossephus.chuchu.ui.screens.Files

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuSymbolsFontFamily
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.ensureContrast
import com.jossephus.chuchu.ui.theme.isLightColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private typealias IconMap = Map<String, Pair<String, Color>>

private data class YaziIcons(val dirs: IconMap, val files: IconMap, val exts: IconMap)

private val EMPTY_ICONS = YaziIcons(emptyMap(), emptyMap(), emptyMap())

// Matches one TOML entry: { name = "foo", text = "X", fg = "#aabbcc" }
private val ENTRY_RE = Regex(
    """name\s*=\s*"([^"]+)"\s*,\s*text\s*=\s*"([^"]+)"\s*,\s*fg\s*=\s*"#([0-9a-fA-F]{6})""""
)

private val cache = mutableMapOf<String, YaziIcons>()

@Synchronized
private fun loadIcons(context: Context, asset: String): YaziIcons = cache.getOrPut(asset) {
    val raw = runCatching {
        context.assets.open(asset).bufferedReader().use { it.readText() }
    }.getOrDefault("")

    fun section(key: String): IconMap {
        val header = Regex("""\n$key\s*=\s*\[""").find(raw) ?: return emptyMap()
        val start = header.range.last + 1
        val end = raw.indexOf("\n]", start).takeIf { it > 0 } ?: return emptyMap()
        return ENTRY_RE.findAll(raw.substring(start, end)).associate { m ->
            m.groupValues[1].lowercase() to
                (m.groupValues[2] to Color(m.groupValues[3].toLong(16) or 0xFF000000))
        }
    }

    YaziIcons(section("dirs"), section("files"), section("exts"))
}

private const val DEFAULT_DIR_GLYPH = "\uE5FF"
private const val DEFAULT_FILE_GLYPH = "\uF15B"
private const val DEFAULT_LINK_GLYPH = "\uF481"

@Composable
fun FileEntryIcon(entry: FileBrowserEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = ChuColors.current
    val background = palette.background
    val asset = remember(background) {
        if (background.isLightColor()) "yazi-icons/theme-light.toml" else "yazi-icons/theme-dark.toml"
    }
    val icons by produceState(initialValue = synchronized(cache) { cache[asset] } ?: EMPTY_ICONS, context, asset) {
        value = withContext(Dispatchers.IO) { loadIcons(context.applicationContext, asset) }
    }
    val name = entry.name.lowercase()
    val ext = name.substringAfterLast('.', "")

    val (glyph, rawColor) = when (entry.type) {
        FileEntryType.Directory -> icons.dirs[name] ?: (DEFAULT_DIR_GLYPH to palette.accent)
        FileEntryType.File -> icons.files[name] ?: icons.exts[ext] ?: (DEFAULT_FILE_GLYPH to palette.textMuted)
        FileEntryType.Symlink -> icons.files[name] ?: icons.exts[ext] ?: (DEFAULT_LINK_GLYPH to palette.accentSecondary)
        FileEntryType.Other -> icons.exts[ext] ?: (DEFAULT_FILE_GLYPH to palette.textMuted)
    }
    val tint = remember(rawColor, background) { ensureContrast(rawColor, background, 3.0f) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        ChuText(
            text = glyph,
            modifier = Modifier.fillMaxSize(),
            style = ChuTypography.current.body.copy(
                fontFamily = ChuSymbolsFontFamily,
                fontSize = 15.sp,
                lineHeight = 16.sp,
            ),
            color = tint,
        )
    }
}
