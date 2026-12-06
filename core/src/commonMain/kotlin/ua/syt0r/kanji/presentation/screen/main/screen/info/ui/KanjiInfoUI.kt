package ua.syt0r.kanji.presentation.screen.main.screen.info.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.awaitCancellation
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.app_data.UserVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.user_data.database.KanjiDeckTransferMode
import ua.syt0r.kanji.core.user_data.database.MojiDeck
import ua.syt0r.kanji.dialog_cancel
import ua.syt0r.kanji.info_kanji_decks_remove_abandon
import ua.syt0r.kanji.info_kanji_decks_remove_confirm
import ua.syt0r.kanji.info_kanji_decks_remove_deck_message
import ua.syt0r.kanji.info_kanji_decks_remove_failed
import ua.syt0r.kanji.info_kanji_decks_remove_last_deck_message
import ua.syt0r.kanji.info_kanji_decks_remove_proceed
import ua.syt0r.kanji.presentation.common.AppListItem
import ua.syt0r.kanji.presentation.common.ExtraListSpacerState
import ua.syt0r.kanji.presentation.common.Paginateable
import ua.syt0r.kanji.presentation.common.resources.string.resolveString
import ua.syt0r.kanji.presentation.common.ui.AddVocabularyWordSheet
import ua.syt0r.kanji.presentation.common.ui.VocabularyCategoriesDialog
import ua.syt0r.kanji.presentation.screen.main.screen.info.KanjiDeckRemovalPrompt
import ua.syt0r.kanji.presentation.screen.main.screen.info.KanjiDeckTransferDialog
import ua.syt0r.kanji.presentation.screen.main.screen.info.KanjiInfoVocabulary
import ua.syt0r.kanji.presentation.screen.main.screen.info.MojiInfoData
import ua.syt0r.kanji.presentation.screen.main.screen.info.infoScreenExpandableSentenceSection
import ua.syt0r.kanji.presentation.screen.main.screen.info.infoScreenExpandableVocabSection
import ua.syt0r.kanji.presentation.common.ui.kanji.KanjiRadicalUI
import ua.syt0r.kanji.presentation.common.ui.kanji.KanjiReadingsContainer
import ua.syt0r.kanji.presentation.screen.main.screen.info.infoScreenExpandableSection

@Composable
fun KanjiInfoUI(
    data: MojiInfoData.Kanji,
    listState: LazyListState,
    listSpacerState: ExtraListSpacerState,
    onFuriganaClick: (String) -> Unit,
    onWordClick: (JapaneseWord) -> Unit,
    deckRemovalPrompt: KanjiDeckRemovalPrompt? = null,
    onRequestDeckRemoval: (MojiDeck) -> Unit = {},
    onConfirmDeckRemoval: (KanjiDeckRemovalPrompt) -> Unit = {},
    onCancelDeckRemoval: (KanjiDeckRemovalPrompt) -> Unit = {},
    deckTransfer: KanjiDeckTransferDialog? = null,
    onRequestDeckTransfer: (MojiDeck) -> Unit = {},
    onSelectDeckTransferMode: (KanjiDeckTransferMode) -> Unit = {},
    onConfirmDeckTransfer: (Long) -> Unit = {},
    onDismissDeckTransfer: () -> Unit = {}
) {
    val radicalsExpanded = rememberSaveable { mutableStateOf(true) }
    var vocabularyQuery by rememberSaveable(data.character) { mutableStateOf("") }
    var checkedCategories by rememberSaveable(data.character) { mutableStateOf(emptyList<String>()) }
    var showCategories by rememberSaveable(data.character) { mutableStateOf(false) }
    var showAddVocabulary by rememberSaveable(data.character) { mutableStateOf(false) }
    var wordToSelect by rememberSaveable(data.character) { mutableStateOf<Long?>(null) }
    var wordToSelectName by rememberSaveable(data.character) { mutableStateOf("") }
    val selectedIds by data.vocabulary.selectedIds.collectAsState(initial = emptySet())
    val userWords by data.vocabulary.userWords.collectAsState(initial = emptyList())
    val searchText = vocabularyQuery.trim()
    val activeCategories = if (searchText.isEmpty()) checkedCategories.toSet() else emptySet()
    val selectedIdsForFilter = if (KanjiInfoVocabulary.SelectedCategory in activeCategories) {
        selectedIds
    } else {
        emptySet()
    }
    val vocabulary by produceState<Paginateable<JapaneseWord>?>(
        null, data.vocabulary, searchText, activeCategories, selectedIdsForFilter, userWords
    ) {
        value = data.vocabulary.paginate(
            scope = this,
            query = searchText,
            checkedCategories = activeCategories,
            selectedIds = selectedIdsForFilter,
            userWords = userWords
        )
        awaitCancellation()
    }

    MojiInfoLayout(
        mojiData = data,
        vocabulary = vocabulary,
        listState = listState,
        listSpacerState = listSpacerState,
        headingContent = {
            item {
                KanjiInfoHeading(
                    data = data,
                    onRequestDeckRemoval = onRequestDeckRemoval,
                    onRequestDeckTransfer = onRequestDeckTransfer
                )
            }
            val radicalsData = data.radicalsSectionData
            infoScreenExpandableSection(
                headerText = "Radicals",
                headerCount = radicalsData.radicals.size,
                expanded = radicalsExpanded,
                expandedContent = {
                    items(radicalsData.radicals) {
                        KanjiRadicalUI(
                            strokes = radicalsData.strokes,
                            radicalDetails = it,
                            onRadicalClick = onFuriganaClick
                        )
                    }
                }
            )
        },
        examplesContent = { examples ->
            infoScreenExpandableVocabSection(
                expanded = examples.vocabExpanded,
                paginateable = examples.vocab,
                onWordClick = onWordClick,
                onFuriganaClick = onFuriganaClick,
                addWordToVocabDeckClick = examples.addWordToDeck,
                initialCount = data.vocabulary.total + userWords.size,
                controls = {
                    KanjiVocabularyControls(
                        query = vocabularyQuery,
                        onQueryChange = { vocabularyQuery = it },
                        onCategoriesClick = { showCategories = true },
                        onAddVocabularyClick = { showAddVocabulary = true }
                    )
                },
                onWordLongClick = { word ->
                    wordToSelect = word.id
                    wordToSelectName = word.reading.kanjiReading ?: word.reading.kanaReading
                }
            )
            infoScreenExpandableSentenceSection(
                expanded = examples.sentencesExpanded,
                paginateable = examples.sentences,
                onFuriganaClick = onFuriganaClick
            )
        }
    )

    if (showCategories) {
        val categoryCounts = data.vocabulary.categoryCounts.toMutableMap()
        if (userWords.isNotEmpty() || UserVocabularyCategory in checkedCategories) {
            categoryCounts[UserVocabularyCategory] = userWords.size
        }
        categoryCounts[KanjiInfoVocabulary.SelectedCategory] =
            data.vocabulary.selectedCount(selectedIds, userWords)
        VocabularyCategoriesDialog(
            categoryCounts = categoryCounts,
            checkedCategories = checkedCategories.toSet(),
            onToggle = { category ->
                checkedCategories = if (category in checkedCategories) {
                    checkedCategories - category
                } else {
                    checkedCategories + category
                }
            },
            onDismiss = { showCategories = false }
        )
    }

    if (showAddVocabulary) {
        AddVocabularyWordSheet(onDismiss = { showAddVocabulary = false })
    }

    wordToSelect?.let { id ->
        KanjiVocabularySelectionDialog(
            name = wordToSelectName,
            onSelect = { data.vocabulary.selectWord(id) },
            onDismiss = { wordToSelect = null }
        )
    }

    deckRemovalPrompt?.let { prompt ->
        KanjiDeckRemovalDialog(
            prompt = prompt,
            onConfirm = { onConfirmDeckRemoval(prompt) },
            onCancel = { onCancelDeckRemoval(prompt) }
        )
    }

    deckTransfer?.let { dialog ->
        KanjiDeckTransferUI(
            dialog = dialog,
            onSelectMode = onSelectDeckTransferMode,
            onConfirm = onConfirmDeckTransfer,
            onDismiss = onDismissDeckTransfer
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KanjiInfoHeading(
    data: MojiInfoData.Kanji,
    onRequestDeckRemoval: (MojiDeck) -> Unit,
    onRequestDeckTransfer: (MojiDeck) -> Unit
) {
    val deckMembership by data.deckMembership.collectAsState()

    AppListItem(
        headlineContent = {
            Column(
                modifier = Modifier,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End)
                ) {

                    MojiInfoStrokeAnimation(strokes = data.strokes)

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {

                        val messages = listOfNotNull(
                            data.grade?.let { resolveString { info.gradeMessage(it) } },
                            data.jlptLevel?.let { resolveString { info.jlptMessage(it) } },
                            data.frequency?.let { resolveString { info.frequencyMessage(it) } }
                        )

                        if (messages.isNotEmpty()) {
                            Text(
                                text = messages.joinToString("\n"),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }

                    }

                    MojiInfoCopyButton(data.character)

                }

                KanjiInfoDeckMembership(
                    decks = deckMembership.containingDecks,
                    canTransferDeck = deckMembership.deckCount > 1,
                    onRequestDeckTransfer = onRequestDeckTransfer,
                    onRequestDeckRemoval = onRequestDeckRemoval,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                if (data.meanings.isNotEmpty()) {
                    Text(
                        text = data.meanings.joinToString(),
                        style = MaterialTheme.typography.headlineSmall
                    )
                }

                KanjiReadingsContainer(
                    on = data.on,
                    kun = data.kun,
                    modifier = Modifier.fillMaxWidth()
                )

            }
        }
    )

}

@Composable
private fun KanjiDeckRemovalDialog(
    prompt: KanjiDeckRemovalPrompt,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val message = if (prompt.isLastDeckConfirmation) {
        stringResource(Res.string.info_kanji_decks_remove_last_deck_message)
    } else {
        stringResource(Res.string.info_kanji_decks_remove_deck_message, prompt.deck.name)
    }
    val cancelLabel = if (prompt.isLastDeckConfirmation) {
        Res.string.info_kanji_decks_remove_abandon
    } else {
        Res.string.dialog_cancel
    }
    val confirmLabel = if (prompt.isLastDeckConfirmation) {
        Res.string.info_kanji_decks_remove_confirm
    } else {
        Res.string.info_kanji_decks_remove_proceed
    }

    AlertDialog(
        onDismissRequest = { if (!prompt.isSubmitting) onCancel() },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message)
                if (prompt.failed) {
                    Text(
                        text = stringResource(Res.string.info_kanji_decks_remove_failed),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !prompt.isSubmitting) {
                Text(stringResource(cancelLabel))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !prompt.isSubmitting) {
                Text(stringResource(confirmLabel))
            }
        }
    )
}
