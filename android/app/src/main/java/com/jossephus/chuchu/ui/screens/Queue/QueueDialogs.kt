package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.components.ChuDialog
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.components.noRippleClickable
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography

@Composable
internal fun QueueConfigDialog(
    currentUrl: String,
    currentToken: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
    /** Ô trên dải machine (28/9): toggle áp dụng NGAY, không chờ SAVE (như mọi toggle setting). */
    stripCells: List<String> = StripCells.DEFAULT,
    onToggleStripCell: (String) -> Unit = {},
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    var url by remember { mutableStateOf(currentUrl) }
    var token by remember { mutableStateOf(currentToken) }
    var urlError by remember { mutableStateOf(false) }

    ChuDialog(
        title = "QUEUE SETTINGS",
        confirmLabel = "SAVE",
        dismissLabel = "CANCEL",
        confirmEnabled = url.isNotBlank(),
        // Band ▌ thống nhất ngữ pháp header với LOGS/detail (trước đây title
        // to riêng một kiểu).
        titleContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ChuText("▌", style = type.labelSmall, color = colors.accent)
                ChuText(
                    "QUEUE SETTINGS",
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textSecondary,
                )
            }
        },
        onConfirm = { onSave(url.trim(), token.trim()) },
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChuTextField(
                value = url,
                onValueChange = {
                    url = it
                    urlError = false
                },
                label = "QSRV URL",
                placeholder = "https://…ts.net/q",
                singleLine = true,
                isError = urlError,
                supportingText = if (urlError) "URL is required" else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, keyboardType = KeyboardType.Uri),
            )
            ChuTextField(
                value = token,
                onValueChange = { token = it },
                label = "AUTH TOKEN (OPTIONAL)",
                placeholder = "Leave blank when using Tailscale",
                singleLine = true,
                autoFocus = false,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(url.trim(), token.trim()) }),
            )
            ChuText(
                "STRIP — CELLS ON THE MACHINE STRIP",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.accent,
            )
            StripCells.ALL.forEach { id ->
                val on = id in stripCells
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .noRippleClickable { onToggleStripCell(id) }
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuText(
                        if (on) "[✔]" else "[ ]",
                        style = type.label.copy(fontWeight = FontWeight.Bold),
                        color = if (on) colors.success else colors.textMuted,
                    )
                    Spacer(Modifier.width(8.dp))
                    ChuText(
                        StripCells.label(id),
                        style = type.label,
                        color = if (on) colors.textPrimary else colors.textMuted,
                        modifier = Modifier.weight(1f),
                    )
                    ChuText(StripCells.hint(id), style = type.labelSmall, color = colors.textMuted)
                }
            }
        }
    }
}

