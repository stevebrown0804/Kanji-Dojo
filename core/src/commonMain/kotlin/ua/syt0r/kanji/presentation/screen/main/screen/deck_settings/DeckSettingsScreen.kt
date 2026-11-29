package ua.syt0r.kanji.presentation.screen.main.screen.deck_settings

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository.Companion.MAX_DEFAULT_DAYS
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.deck_settings_back
import ua.syt0r.kanji.deck_settings_deck_name
import ua.syt0r.kanji.deck_settings_decrement_days
import ua.syt0r.kanji.deck_settings_default_days
import ua.syt0r.kanji.deck_settings_fixed_type
import ua.syt0r.kanji.deck_settings_increment_days
import ua.syt0r.kanji.deck_settings_load_failed
import ua.syt0r.kanji.deck_settings_retry
import ua.syt0r.kanji.deck_settings_save_failed
import ua.syt0r.kanji.deck_settings_scheduling_type
import ua.syt0r.kanji.deck_settings_srs_type
import ua.syt0r.kanji.moji_dashboard_deck_settings
import ua.syt0r.kanji.presentation.common.MultiplatformBackHandler
import ua.syt0r.kanji.presentation.common.ui.FancyLoading
import ua.syt0r.kanji.presentation.common.ui.ReviewDaysInput
import ua.syt0r.kanji.presentation.common.ui.parseReviewDays
import ua.syt0r.kanji.presentation.getMultiplatformViewModel
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckSettingsScreen(
    mainNavigationState: MainNavigationState,
    deckId: Long,
    deckName: String,
    viewModel: DeckSettingsViewModel = getMultiplatformViewModel(deckId)
) {
    val focusManager = LocalFocusManager.current
    val typography = MaterialTheme.typography
    val titleStyle = typography.titleLarge
    val navigateBack: () -> Unit = {
        viewModel.close { mainNavigationState.navigateBack() }
    }
    MultiplatformBackHandler(onBack = navigateBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(Res.string.moji_dashboard_deck_settings), style = titleStyle)
                },
                navigationIcon = {
                    IconButton(onClick = navigateBack, enabled = !viewModel.closing) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.deck_settings_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .pointerInput(focusManager) {
                    detectTapGestures { focusManager.clearFocus() }
                }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(Res.string.deck_settings_deck_name, deckName),
                style = typography.titleMedium.copy(fontSize = titleStyle.fontSize),
                modifier = Modifier.semantics { heading() }
            )

            val selectedType = viewModel.selectedType
            when {
                viewModel.loadFailed -> SettingsError(
                    message = stringResource(Res.string.deck_settings_load_failed),
                    retry = viewModel::load
                )
                selectedType == null -> FancyLoading(Modifier.align(Alignment.CenterHorizontally))
                else -> {
                    Text(
                        text = stringResource(Res.string.deck_settings_scheduling_type),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .semantics { heading() }
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        val types = MojiDeckSchedulingType.entries
                        types.forEachIndexed { index, type ->
                            val label = when (type) {
                                MojiDeckSchedulingType.Srs -> Res.string.deck_settings_srs_type
                                MojiDeckSchedulingType.Fixed -> Res.string.deck_settings_fixed_type
                            }
                            SegmentedButton(
                                selected = selectedType == type,
                                enabled = !viewModel.closing,
                                onClick = {
                                    focusManager.clearFocus()
                                    viewModel.selectType(type)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, types.size)
                            ) {
                                Text(
                                    text = stringResource(label),
                                    modifier = Modifier.width(IntrinsicSize.Max),
                                    softWrap = false
                                )
                            }
                        }
                    }

                    DefaultDaysInput(
                        state = viewModel.daysField,
                        enabled = selectedType == MojiDeckSchedulingType.Fixed && !viewModel.closing,
                        onFocusLost = viewModel::commitDays,
                        onStep = { change ->
                            viewModel.changeDaysBy(change)
                            focusManager.clearFocus()
                        }
                    )
                    if (viewModel.saveFailed) {
                        SettingsError(
                            message = stringResource(Res.string.deck_settings_save_failed),
                            retry = viewModel::retrySave
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DefaultDaysInput(
    state: TextFieldState,
    enabled: Boolean,
    onFocusLost: () -> Unit,
    onStep: (Int) -> Unit
) {
    val label = stringResource(Res.string.deck_settings_default_days)
    val fieldColors = OutlinedTextFieldDefaults.colors()
    val days = parseReviewDays(state.text) ?: 0

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (enabled) Color.Unspecified else fieldColors.disabledLabelColor,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false)
        )
        ReviewDaysInput(
            state = state,
            enabled = enabled,
            label = label,
            onFocusLost = onFocusLost
        )
        IconButton(onClick = { onStep(1) }, enabled = enabled && days < MAX_DEFAULT_DAYS) {
            Icon(
                Icons.Default.ExpandLess,
                contentDescription = stringResource(Res.string.deck_settings_increment_days)
            )
        }
        IconButton(onClick = { onStep(-1) }, enabled = enabled && days > 0) {
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = stringResource(Res.string.deck_settings_decrement_days)
            )
        }
    }
}

@Composable
private fun SettingsError(message: String, retry: () -> Unit) {
    Column {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium
        )
        TextButton(onClick = retry) {
            Text(stringResource(Res.string.deck_settings_retry))
        }
    }
}
