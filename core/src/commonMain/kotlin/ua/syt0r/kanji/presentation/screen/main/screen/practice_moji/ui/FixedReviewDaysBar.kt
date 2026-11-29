package ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository.Companion.MAX_DEFAULT_DAYS
import ua.syt0r.kanji.practice_fixed_days
import ua.syt0r.kanji.practice_fixed_days_confirm
import ua.syt0r.kanji.practice_fixed_days_decrease
import ua.syt0r.kanji.practice_fixed_days_default
import ua.syt0r.kanji.practice_fixed_days_field
import ua.syt0r.kanji.practice_fixed_days_increase
import ua.syt0r.kanji.presentation.common.theme.Dimens
import ua.syt0r.kanji.presentation.common.ui.ReviewDaysInput
import ua.syt0r.kanji.presentation.common.ui.parseReviewDays
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.FixedReviewDays

@Composable
internal fun FixedReviewDaysBar(
    item: FixedReviewDays,
    field: TextFieldState,
    enabled: Boolean,
    onDaysChanged: (FixedReviewDays, Int) -> Unit,
    onConfirm: (Int) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val days = checkNotNull(parseReviewDays(field.text))
    var lastCommitted by remember(field) { mutableIntStateOf(days) }

    fun persist(value: Int) {
        if (value != lastCommitted) {
            lastCommitted = value
            onDaysChanged(item, value)
        }
    }

    fun commit(value: Int) {
        val canonical = value.toString()
        if (field.text.toString() != canonical) field.setTextAndPlaceCursorAtEnd(canonical)
        persist(value)
    }

    // Leaving a review or starting the drawing over can remove the editor while it has focus.
    DisposableEffect(field) {
        onDispose { persist(checkNotNull(parseReviewDays(field.text))) }
    }

    val inherited = days == item.defaultDays
    val defaultDescription = stringResource(Res.string.practice_fixed_days_default)
    Surface(
        color = colors.surfaceContainerHighest,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.padding(end = Dimens.SpacingMid)
    ) {
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .verticalScroll(rememberScrollState())
                .padding(vertical = Dimens.SpacingMid),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.SpacingSmall)
        ) {
            Text(
                text = stringResource(Res.string.practice_fixed_days),
                style = MaterialTheme.typography.labelMedium
            )
            IconButton(
                enabled = enabled && days < MAX_DEFAULT_DAYS,
                onClick = {
                    commit(days + 1)
                    focusManager.clearFocus()
                }
            ) {
                Icon(Icons.Default.ExpandLess, stringResource(Res.string.practice_fixed_days_increase))
            }
            ReviewDaysInput(
                state = field,
                label = stringResource(Res.string.practice_fixed_days_field),
                onFocusLost = { commit(checkNotNull(parseReviewDays(field.text))) },
                enabled = enabled,
                compact = true,
                textColor = if (inherited) colors.onSurfaceVariant else colors.onSurface,
                modifier = Modifier.fillMaxWidth().semantics { if (inherited) stateDescription = defaultDescription }
            )
            IconButton(
                enabled = enabled && days > 0,
                onClick = {
                    commit(days - 1)
                    focusManager.clearFocus()
                }
            ) {
                Icon(Icons.Default.ExpandMore, stringResource(Res.string.practice_fixed_days_decrease))
            }
            FilledIconButton(
                enabled = enabled,
                onClick = {
                    val value = checkNotNull(parseReviewDays(field.text))
                    focusManager.clearFocus()
                    onConfirm(value)
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(Res.string.practice_fixed_days_confirm))
            }
        }
    }
}
