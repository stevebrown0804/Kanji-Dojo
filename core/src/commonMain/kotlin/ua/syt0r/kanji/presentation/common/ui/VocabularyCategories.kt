package ua.syt0r.kanji.presentation.common.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
import ua.syt0r.kanji.core.app_data.UserVocabularyCategory
import ua.syt0r.kanji.info_kanji_vocab_categories
import ua.syt0r.kanji.info_kanji_vocab_categories_done
import ua.syt0r.kanji.info_kanji_vocab_category_char
import ua.syt0r.kanji.info_kanji_vocab_category_company
import ua.syt0r.kanji.info_kanji_vocab_category_count
import ua.syt0r.kanji.info_kanji_vocab_category_creat
import ua.syt0r.kanji.info_kanji_vocab_category_dei
import ua.syt0r.kanji.info_kanji_vocab_category_doc
import ua.syt0r.kanji.info_kanji_vocab_category_ev
import ua.syt0r.kanji.info_kanji_vocab_category_fem
import ua.syt0r.kanji.info_kanji_vocab_category_fict
import ua.syt0r.kanji.info_kanji_vocab_category_given
import ua.syt0r.kanji.info_kanji_vocab_category_group
import ua.syt0r.kanji.info_kanji_vocab_category_kanji_dojo
import ua.syt0r.kanji.info_kanji_vocab_category_leg
import ua.syt0r.kanji.info_kanji_vocab_category_masc
import ua.syt0r.kanji.info_kanji_vocab_category_myth
import ua.syt0r.kanji.info_kanji_vocab_category_obj
import ua.syt0r.kanji.info_kanji_vocab_category_organization
import ua.syt0r.kanji.info_kanji_vocab_category_person
import ua.syt0r.kanji.info_kanji_vocab_category_place
import ua.syt0r.kanji.info_kanji_vocab_category_product
import ua.syt0r.kanji.info_kanji_vocab_category_relig
import ua.syt0r.kanji.info_kanji_vocab_category_selected
import ua.syt0r.kanji.info_kanji_vocab_category_serv
import ua.syt0r.kanji.info_kanji_vocab_category_ship
import ua.syt0r.kanji.info_kanji_vocab_category_station
import ua.syt0r.kanji.info_kanji_vocab_category_surname
import ua.syt0r.kanji.info_kanji_vocab_category_unclass
import ua.syt0r.kanji.info_kanji_vocab_category_user
import ua.syt0r.kanji.info_kanji_vocab_category_work
import ua.syt0r.kanji.presentation.common.theme.Dimens
import ua.syt0r.kanji.vocab_card_action_add

private val categoryLabels = mapOf(
    SelectedVocabularyCategory to Res.string.info_kanji_vocab_category_selected,
    UserVocabularyCategory to Res.string.info_kanji_vocab_category_user,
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

private val alwaysVisibleCategories = setOf(
    SelectedVocabularyCategory, "kanji-dojo", "station", "place"
)

@Composable
internal fun VocabularyActionButtons(
    onCategoriesClick: () -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            OutlinedButton(
                onClick = {
                    focusManager.clearFocus()
                    onCategoriesClick()
                }
            ) {
                Text(stringResource(Res.string.info_kanji_vocab_categories))
            }
            OutlinedButton(
                onClick = {
                    focusManager.clearFocus()
                    onAddClick()
                }
            ) {
                Text(stringResource(Res.string.vocab_card_action_add))
            }
        }
    ) { measurables, constraints ->
        val spacing = Dimens.SpacingMid.roundToPx()
        val buttonConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val add = measurables[1].measure(buttonConstraints)
        val categories = measurables[0].measure(
            buttonConstraints.copy(maxWidth = (constraints.maxWidth - add.width - spacing).coerceAtLeast(0))
        )
        val width = constraints.maxWidth
        val height = maxOf(categories.height, add.height, constraints.minHeight)
        val categoriesStart = minOf(
            (width - categories.width) / 2,
            width - categories.width - spacing - add.width
        ).coerceAtLeast(0)
        layout(width, height) {
            categories.placeRelative(categoriesStart, (height - categories.height) / 2)
            add.placeRelative(categoriesStart + categories.width + spacing, (height - add.height) / 2)
        }
    }
}

@Composable
internal fun VocabularyCategoriesDialog(
    categoryCounts: Map<String, Int>,
    checkedCategories: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
    showAllCategories: Boolean = false
) {
    val defaultCategories = if (showAllCategories) categoryLabels.keys else alwaysVisibleCategories
    val visibleCategories = defaultCategories + categoryCounts.keys + checkedCategories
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
                    val count = categoryCounts[category] ?: 0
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
