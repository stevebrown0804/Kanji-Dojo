package ua.syt0r.kanji.presentation.common.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository.Companion.MAX_DEFAULT_DAYS
import ua.syt0r.kanji.presentation.common.theme.Dimens

// Zero of each decimal digit set in the Unicode 17 Character Database (Numeric_Type=Decimal).
// https://www.unicode.org/Public/17.0.0/ucd/extracted/DerivedNumericType.txt
private val decimalZeroCodePoints = intArrayOf(
    0x0030, 0x0660, 0x06F0, 0x07C0, 0x0966, 0x09E6, 0x0A66, 0x0AE6, 0x0B66,
    0x0BE6, 0x0C66, 0x0CE6, 0x0D66, 0x0DE6, 0x0E50, 0x0ED0, 0x0F20, 0x1040,
    0x1090, 0x17E0, 0x1810, 0x1946, 0x19D0, 0x1A80, 0x1A90, 0x1B50, 0x1BB0,
    0x1C40, 0x1C50, 0xA620, 0xA8D0, 0xA900, 0xA9D0, 0xA9F0, 0xAA50, 0xABF0,
    0xFF10, 0x104A0, 0x10D30, 0x10D40, 0x11066, 0x110F0, 0x11136, 0x111D0,
    0x112F0, 0x11450, 0x114D0, 0x11650, 0x116C0, 0x116D0, 0x116DA, 0x11730,
    0x118E0, 0x11950, 0x11BF0, 0x11C50, 0x11D50, 0x11DA0, 0x11DE0, 0x11F50,
    0x16130, 0x16A60, 0x16AC0, 0x16B50, 0x16D70, 0x1CCF0, 0x1D7CE, 0x1D7D8,
    0x1D7E2, 0x1D7EC, 0x1D7F6, 0x1E140, 0x1E2F0, 0x1E4F0, 0x1E5F1, 0x1E950, 0x1FBF0
)

internal fun parseReviewDays(text: CharSequence): Int? {
    var days = 0
    var index = 0
    while (index < text.length) {
        val first = text[index++]
        val codePoint = if (first.isHighSurrogate()) {
            val second = text.getOrNull(index++) ?: return null
            if (!second.isLowSurrogate()) return null
            0x10000 + ((first.code - 0xD800) shl 10) + (second.code - 0xDC00)
        } else {
            first.code
        }
        val zero = decimalZeroCodePoints.firstOrNull { codePoint - it in 0..9 } ?: return null
        days = days * 10 + (codePoint - zero)
        if (days > MAX_DEFAULT_DAYS) return null
    }
    return days
}

private val DaysInputTransformation = InputTransformation {
    if (parseReviewDays(asCharSequence()) == null) revertAllChanges()
}

@Composable
internal fun ReviewDaysInput(
    state: TextFieldState,
    label: String,
    onFocusLost: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val focusManager = LocalFocusManager.current
    val fieldColors = OutlinedTextFieldDefaults.colors()
    val inputStyle = MaterialTheme.typography.bodyMedium.copy(
        color = if (enabled) textColor else fieldColors.disabledTextColor,
        textAlign = TextAlign.Center
    )
    val sampleWidth = rememberTextMeasurer().measure("９９９９", style = inputStyle).size.width
    val digitsWidth = with(LocalDensity.current) { sampleWidth.toDp() }
    val inputWidth = if (compact) digitsWidth else digitsWidth + Dimens.SpacingBig * 2
    var focused by remember { mutableStateOf(false) }

    // The first tap places the cursor after requesting focus. Select after that gesture.
    LaunchedEffect(focused) {
        if (focused) state.edit { selection = TextRange(0, length) }
    }

    BasicTextField(
        state = state,
        enabled = enabled,
        modifier = modifier
            .width(inputWidth)
            .onFocusChanged {
                val wasFocused = focused
                focused = it.isFocused
                if (wasFocused && !focused) onFocusLost()
            }
            .semantics { contentDescription = label },
        inputTransformation = DaysInputTransformation,
        textStyle = inputStyle,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        onKeyboardAction = { focusManager.clearFocus() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorator = { field ->
            if (compact) {
                field()
            } else {
                Box(
                    modifier = Modifier
                        .heightIn(min = LocalViewConfiguration.current.minimumTouchTargetSize.height)
                        .border(
                            width = if (focused && enabled) OutlinedTextFieldDefaults.FocusedBorderThickness
                                else OutlinedTextFieldDefaults.UnfocusedBorderThickness,
                            color = when {
                                !enabled -> fieldColors.disabledIndicatorColor
                                focused -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outline
                            },
                            shape = MaterialTheme.shapes.small
                        )
                        .padding(horizontal = Dimens.SpacingMid),
                    contentAlignment = Alignment.Center
                ) { field() }
            }
        }
    )
}
