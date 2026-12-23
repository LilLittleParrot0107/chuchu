package com.jossephus.chuchu.ui.screens.Queue

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.components.ChuDialog
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.components.KohiCompactAction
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
    quickPhraseCount: Int = 0,
    onClearQuickPhrases: (() -> Unit)? = null,
) {
    val colors = ChuColors.current
    val type = ChuTypography.current
    var url by rememberSaveable(currentUrl) { mutableStateOf(currentUrl) }
    var token by rememberSaveable(currentToken) { mutableStateOf(currentToken) }
    var urlError by rememberSaveable { mutableStateOf(false) }

    ChuDialog(
        title = "CHAT SETTINGS",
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
                    "CHAT SETTINGS",
                    style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textSecondary,
                )
            }
        },
        onConfirm = { onSave(url.trim(), token.trim()) },
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                keyboardActions = KeyboardActions(onDone = {
                    if (url.isBlank()) urlError = true else onSave(url.trim(), token.trim())
                }),
            )
            ChuText(
                "MACHINE STRIP",
                style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.accent,
            )
            StripCells.ALL.forEach { id ->
                val on = id in stripCells
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 36.dp)
                        .noRippleClickable { onToggleStripCell(id) }
                        .padding(vertical = 4.dp),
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
                    ChuText(
                        StripCells.hint(id),
                        style = type.labelSmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onClearQuickPhrases != null && quickPhraseCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuText(
                        "QUICK PHRASES ($quickPhraseCount)",
                        style = type.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    KohiCompactAction(
                        label = "CLEAR",
                        danger = true,
                        minHeight = 32.dp,
                        onClick = onClearQuickPhrases,
                    )
                }
            }
        }
    }
}

