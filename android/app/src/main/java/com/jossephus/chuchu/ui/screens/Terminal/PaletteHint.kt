package com.jossephus.chuchu.ui.screens.Terminal

import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography

/**
 * Hint chip showing a key binding and its action, used in overlay bottom bars.
 * Hidden when no hardware keyboard is attached.
 */
@Composable
fun PaletteHint(key: String, label: String) {
    val config = LocalConfiguration.current
    val hasHardwareKeyboard = config.keyboard != Configuration.KEYBOARD_NOKEYS &&
        config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES
    if (!hasHardwareKeyboard) return

    val colors = ChuColors.current
    val typography = ChuTypography.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .border(1.dp, colors.border)
                .padding(horizontal = 5.dp, vertical = 1.dp),
        ) {
            ChuText(key, style = typography.labelSmall, color = colors.textSecondary)
        }
        ChuText(label, style = typography.labelSmall, color = colors.textMuted)
    }
}
