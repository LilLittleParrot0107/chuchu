package com.jossephus.chuchu.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography

@Composable
fun ChuTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    singleLine: Boolean = false,
    showLabel: Boolean = true,
    modifier: Modifier = Modifier,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
    ),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    autoFocus: Boolean = true,
    textAlign: TextAlign = TextAlign.Start,
    // Inner padding of the input box; the terminal compose box passes a
    // tighter value to keep the strip compact.
    verticalPadding: Dp = 9.dp,
    // QueueDialogs contract: helper/error line dưới field; đỏ khi isError.
    supportingText: String? = null,
    // Đổi viền sang error để caller báo validation fail ngay tại field.
    isError: Boolean = false,
    // Gate input từ caller (vd khoá form khi đang submit) thay vì disable cả Column.
    enabled: Boolean = true,
    // Caller tự quyết màu viền thay cho logic focus→accent (compose box của
    // terminal: viền thường, CÓ CHỮ mới ánh vàng nhạt — user chốt 28/8).
    // isError vẫn thắng để validation không bị che.
    borderColor: Color? = null,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RectangleShape
    val focusRequester = remember { FocusRequester() }

    // Only request focus if autoFocus is true
    if (autoFocus) {
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
    }

    Column(modifier = modifier) {
        if (showLabel) {
            ChuText(
                text = "> $label",
                style = typography.labelSmall,
                color = when {
                    !enabled -> colors.disabledText
                    isError -> colors.error
                    focused -> colors.accent
                    else -> colors.textSecondary
                },
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                // TalkBack đọc label thay vì chuỗi value rời — field trống/không
                // placeholder vẫn có ngữ nghĩa khi duyệt.
                .semantics { contentDescription = label }
                .focusRequester(focusRequester)
                .background(
                    when {
                        !enabled -> colors.disabledSurface.copy(alpha = 0.45f)
                        focused -> colors.surface
                        else -> Color.Transparent
                    },
                    shape,
                )
                // Ưu tiên: lỗi → error, disabled → border mờ, caller override, focus → accent.
                .border(
                    BorderStroke(
                        1.dp,
                        when {
                            isError -> colors.error
                            !enabled -> colors.border.copy(alpha = 0.5f)
                            borderColor != null -> borderColor
                            focused -> colors.accent
                            else -> colors.border
                        },
                    ),
                    shape,
                )
                .padding(horizontal = 10.dp, vertical = verticalPadding),
            enabled = enabled,
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else maxLines,
            textStyle = typography.body.copy(
                color = if (enabled) colors.textPrimary else colors.disabledText,
                textAlign = textAlign,
            ),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(colors.accent),
            decorationBox = { innerTextField ->
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (value.isEmpty() && placeholder.isNotBlank()) {
                        ChuText(
                            text = placeholder,
                            style = typography.body.copy(textAlign = textAlign),
                            color = if (enabled) colors.textMuted else colors.disabledText,
                            modifier = Modifier.fillMaxWidth(),
                            // Ô một dòng thì gợi ý cũng MỘT dòng: ô filter hẹp của tab Files
                            // từng bẻ "filter..." thành hai dòng → ô cao gấp đôi hai nút bên cạnh (15/9).
                            maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (supportingText != null) {
            ChuText(
                text = supportingText,
                style = typography.labelSmall,
                // Đỏ khi field đang lỗi, xám mờ cho helper text thường.
                color = if (isError) colors.error else colors.textMuted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
