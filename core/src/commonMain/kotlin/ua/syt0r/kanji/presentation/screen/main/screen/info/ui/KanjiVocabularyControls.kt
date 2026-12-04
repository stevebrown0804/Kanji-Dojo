package ua.syt0r.kanji.presentation.screen.main.screen.info.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.dialog_cancel
import ua.syt0r.kanji.info_kanji_vocab_category_selected
import ua.syt0r.kanji.info_kanji_vocab_category_kanji_dojo
import ua.syt0r.kanji.info_kanji_vocab_category_station
import ua.syt0r.kanji.info_kanji_vocab_category_place
import ua.syt0r.kanji.info_kanji_vocab_category_char
import ua.syt0r.kanji.info_kanji_vocab_category_company
import ua.syt0r.kanji.info_kanji_vocab_category_creat
import ua.syt0r.kanji.info_kanji_vocab_category_dei
import ua.syt0r.kanji.info_kanji_vocab_category_doc
import ua.syt0r.kanji.info_kanji_vocab_category_ev
import ua.syt0r.kanji.info_kanji_vocab_category_fem
import ua.syt0r.kanji.info_kanji_vocab_category_fict
import ua.syt0r.kanji.info_kanji_vocab_category_given
import ua.syt0r.kanji.info_kanji_vocab_category_group
import ua.syt0r.kanji.info_kanji_vocab_category_leg
import ua.syt0r.kanji.info_kanji_vocab_category_masc
import ua.syt0r.kanji.info_kanji_vocab_category_myth
import ua.syt0r.kanji.info_kanji_vocab_category_obj
import ua.syt0r.kanji.info_kanji_vocab_category_organization
import ua.syt0r.kanji.info_kanji_vocab_category_person
import ua.syt0r.kanji.info_kanji_vocab_category_product
import ua.syt0r.kanji.info_kanji_vocab_category_relig
import ua.syt0r.kanji.info_kanji_vocab_category_serv
import ua.syt0r.kanji.info_kanji_vocab_category_ship
import ua.syt0r.kanji.info_kanji_vocab_category_surname
import ua.syt0r.kanji.info_kanji_vocab_category_unclass
import ua.syt0r.kanji.info_kanji_vocab_category_work
import ua.syt0r.kanji.info_kanji_vocab_search
import ua.syt0r.kanji.info_kanji_vocab_categories
import ua.syt0r.kanji.info_kanji_vocab_category_count
import ua.syt0r.kanji.info_kanji_vocab_categories_done
import ua.syt0r.kanji.info_kanji_vocab_select
import ua.syt0r.kanji.info_kanji_vocab_selection_failed
import ua.syt0r.kanji.presentation.common.theme.Dimens
import ua.syt0r.kanji.presentation.screen.main.screen.info.KanjiInfoVocabulary

@Composable
internal fun KanjiVocabularyControls(
    query: String,
    onQueryChange: (String) -> Unit,
    onCategoriesClick: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val searchLabel = stringResource(Res.string.info_kanji_vocab_search)
    val categoriesLabel = stringResource(Res.string.info_kanji_vocab_categories)
    val textMeasurer = rememberTextMeasurer()
    val minimumRowWidth = with(LocalDensity.current) {
        val searchWidth = textMeasurer
            .measure(searchLabel, MaterialTheme.typography.bodyLarge, maxLines = 1)
            .size.width.toDp() + Dimens.ContentPaddingSmall * 2
        val categoriesWidth = textMeasurer
            .measure(categoriesLabel, MaterialTheme.typography.labelLarge, maxLines = 1)
            .size.width.toDp() + ButtonDefaults.ContentPadding.calculateLeftPadding(
                LayoutDirection.Ltr
            ) + ButtonDefaults.ContentPadding.calculateRightPadding(LayoutDirection.Ltr)
        searchWidth + Dimens.SpacingMid + categoriesWidth
    }
    val searchField: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = modifier,
            label = { Text(searchLabel) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
        )
    }
    val categoriesButton: @Composable () -> Unit = {
        OutlinedButton(onClick = {
            focusManager.clearFocus()
            onCategoriesClick()
        }) {
            Text(categoriesLabel)
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(
            horizontal = Dimens.ContentPadding,
            vertical = Dimens.SpacingMid
        )
    ) {
        if (maxWidth >= minimumRowWidth) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.SpacingMid),
                verticalAlignment = Alignment.CenterVertically
            ) {
                searchField(Modifier.weight(1f))
                categoriesButton()
            }
        } else {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(Dimens.SpacingSmall)
            ) {
                searchField(Modifier.fillMaxWidth())
                categoriesButton()
            }
        }
    }
}

private val categoryLabels = mapOf(
    KanjiInfoVocabulary.SelectedCategory to Res.string.info_kanji_vocab_category_selected,
    "kanji-dojo" to Res.string.info_kanji_vocab_category_kanji_dojo,
    "station" to Res.string.info_kanji_vocab_category_station,
    "place" to Res.string.info_kanji_vocab_category_place,
    "char" to Res.string.info_kanji_vocab_category_char,
    "company" to Res.string.info_kanji_vocab_category_company,
    "creat" to Res.string.info_kanji_vocab_category_creat,
    "dei" to Res.string.info_kanji_vocab_category_dei,
    "doc" to Res.string.info_kanji_vocab_category_doc,
    "ev" to Res.string.info_kanji_vocab_category_ev,
    "fem" to Res.string.info_kanji_vocab_category_fem,
    "fict" to Res.string.info_kanji_vocab_category_fict,
    "given" to Res.string.info_kanji_vocab_category_given,
    "group" to Res.string.info_kanji_vocab_category_group,
    "leg" to Res.string.info_kanji_vocab_category_leg,
    "masc" to Res.string.info_kanji_vocab_category_masc,
    "myth" to Res.string.info_kanji_vocab_category_myth,
    "obj" to Res.string.info_kanji_vocab_category_obj,
    "organization" to Res.string.info_kanji_vocab_category_organization,
    "person" to Res.string.info_kanji_vocab_category_person,
    "product" to Res.string.info_kanji_vocab_category_product,
    "relig" to Res.string.info_kanji_vocab_category_relig,
    "serv" to Res.string.info_kanji_vocab_category_serv,
    "ship" to Res.string.info_kanji_vocab_category_ship,
    "surname" to Res.string.info_kanji_vocab_category_surname,
    "unclass" to Res.string.info_kanji_vocab_category_unclass,
    "work" to Res.string.info_kanji_vocab_category_work
)

@Composable
internal fun KanjiVocabularyCategoriesDialog(
    vocabulary: KanjiInfoVocabulary,
    selectedIds: Set<Long>,
    checkedCategories: List<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedCategory = KanjiInfoVocabulary.SelectedCategory
    val alwaysVisible = setOf(selectedCategory, "kanji-dojo", "station", "place")
    val visibleCategories = alwaysVisible + vocabulary.categoryCounts.keys
    val categories = categoryLabels.keys.filter { it in visibleCategories } +
        visibleCategories.filterNot { it in categoryLabels }.sorted()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.info_kanji_vocab_categories)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                categories.forEach { category ->
                    val checked = category in checkedCategories
                    val label = categoryLabels[category]?.let { stringResource(it) } ?: category
                    val count = if (category == selectedCategory) {
                        vocabulary.selectedCount(selectedIds)
                    } else {
                        vocabulary.categoryCounts[category] ?: 0
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .toggleable(
                                value = checked,
                                role = Role.Checkbox,
                                onValueChange = { onToggle(category) }
                            ),
                        horizontalArrangement = Arrangement.spacedBy(Dimens.SpacingBig),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Text(stringResource(Res.string.info_kanji_vocab_category_count, label, count))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.info_kanji_vocab_categories_done))
            }
        }
    )
}

@Composable
internal fun KanjiVocabularySelectionDialog(
    name: String,
    onSelect: suspend () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(name) },
        text = if (failed) {
            { Text(stringResource(Res.string.info_kanji_vocab_selection_failed)) }
        } else {
            null
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        try {
                            onSelect()
                            onDismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            saving = false
                        }
                    }
                }
            ) {
                Text(stringResource(Res.string.info_kanji_vocab_select))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) {
                Text(stringResource(Res.string.dialog_cancel))
            }
        }
    )
}
