package ua.syt0r.kanji.presentation.common.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.add_vocabulary_furigana
import ua.syt0r.kanji.add_vocabulary_kana
import ua.syt0r.kanji.add_vocabulary_kanji
import ua.syt0r.kanji.add_vocabulary_meaning
import ua.syt0r.kanji.add_vocabulary_save_failed
import ua.syt0r.kanji.add_vocabulary_title
import ua.syt0r.kanji.core.user_data.UserVocabulary
import ua.syt0r.kanji.dialog_cancel
import ua.syt0r.kanji.presentation.common.theme.Dimens
import ua.syt0r.kanji.vocab_card_action_add
import ua.syt0r.kanji.vocab_card_action_save

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddVocabularyWordSheet(onDismiss: () -> Unit) {
    val vocabulary = koinInject<UserVocabulary>()
    val scope = rememberCoroutineScope()
    var writtenForm by rememberSaveable { mutableStateOf("") }
    var kanaReading by rememberSaveable { mutableStateOf("") }
    var meaning by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by rememberSaveable { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !saving }
    )

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets.safeDrawing }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ContentPadding)
                .padding(bottom = Dimens.SpacingMid),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpacingMid)
        ) {
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.SpacingBig)
            ) {
                Text(
                    text = stringResource(Res.string.add_vocabulary_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }
                )
                VocabularyEntryField(
                    label = stringResource(Res.string.add_vocabulary_kanji),
                    value = writtenForm,
                    onValueChange = { writtenForm = it },
                    enabled = !saving
                )
                VocabularyEntryField(
                    label = stringResource(Res.string.add_vocabulary_kana),
                    value = kanaReading,
                    onValueChange = { kanaReading = it },
                    enabled = !saving
                )
                VocabularyEntryField(
                    label = stringResource(Res.string.add_vocabulary_meaning),
                    value = meaning,
                    onValueChange = { meaning = it },
                    enabled = !saving,
                    singleLine = false
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Dimens.SpacingMid),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(Res.string.add_vocabulary_furigana),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(enabled = false, onClick = {}) {
                        Text(stringResource(Res.string.vocab_card_action_add))
                    }
                }
            }
            if (saveFailed) {
                Text(
                    text = stringResource(Res.string.add_vocabulary_save_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.SpacingMid, Alignment.End)
            ) {
                TextButton(enabled = !saving, onClick = onDismiss) {
                    Text(stringResource(Res.string.dialog_cancel))
                }
                Button(
                    enabled = !saving && kanaReading.isNotBlank() && meaning.isNotBlank(),
                    onClick = {
                        if (!saving) {
                            saving = true
                            saveFailed = false
                            scope.launch {
                                try {
                                    vocabulary.add(
                                        writtenForm = writtenForm.trim().ifEmpty { null },
                                        kanaReading = kanaReading.trim(),
                                        meaning = meaning.trim()
                                    )
                                    onDismiss()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    saveFailed = true
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }
                ) {
                    Text(stringResource(Res.string.vocab_card_action_save))
                }
            }
        }
    }
}

@Composable
private fun VocabularyEntryField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    singleLine: Boolean = true
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.SpacingSmall)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.clearAndSetSemantics { }
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 3,
            keyboardOptions = KeyboardOptions(imeAction = if (singleLine) ImeAction.Next else ImeAction.Default)
        )
    }
}
