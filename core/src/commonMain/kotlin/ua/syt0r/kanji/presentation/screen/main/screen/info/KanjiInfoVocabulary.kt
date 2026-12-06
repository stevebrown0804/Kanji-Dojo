package ua.syt0r.kanji.presentation.screen.main.screen.info

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import ua.syt0r.kanji.core.app_data.KanjiVocabularyEntry
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.japanese.hiraganaToKatakana
import ua.syt0r.kanji.core.japanese.katakanaToHiragana
import ua.syt0r.kanji.presentation.common.Paginateable
import ua.syt0r.kanji.presentation.common.paginateable

class KanjiInfoVocabulary(
    private val catalogEntries: List<KanjiVocabularyEntry>,
    val selectedIds: Flow<Set<Long>>,
    private val loadWords: suspend (List<KanjiVocabularyEntry>) -> List<JapaneseWord>,
    val selectWord: suspend (Long) -> Unit
) {

    val total = catalogEntries.size
    val categoryCounts = buildMap<String, Int> {
        for (entry in catalogEntries) {
            for (category in entry.categories) {
                put(category, getOrElse(category) { 0 } + 1)
            }
        }
    }

    private val entryIds = catalogEntries.mapTo(mutableSetOf()) { it.id }

    fun selectedCount(selectedIds: Set<Long>): Int = selectedIds.count { it in entryIds }

    suspend fun paginate(
        scope: CoroutineScope,
        query: String,
        checkedCategories: Set<String>,
        selectedIds: Set<Long>
    ): Paginateable<JapaneseWord> {
        val matches = withContext(Dispatchers.Default) {
            val searchText = query.trim()
            if (searchText.isNotEmpty()) {
                val searchForms = setOf(
                    searchText,
                    searchText.map { if (it in 'ァ'..'ヶ') katakanaToHiragana(it) else it }
                        .joinToString(""),
                    searchText.map { if (it in 'ぁ'..'ゖ') hiraganaToKatakana(it) else it }
                        .joinToString("")
                )
                return@withContext catalogEntries.filter { entry ->
                    entry.searchForms.any { form ->
                        searchForms.any { form.contains(it, ignoreCase = true) }
                    }
                }
            }

            if (checkedCategories.isEmpty()) return@withContext catalogEntries

            val includeSelected = SelectedCategory in checkedCategories
            catalogEntries.filter { entry ->
                (includeSelected && entry.id in selectedIds) ||
                    entry.categories.any { it in checkedCategories }
            }
        }

        return paginateable(
            coroutineScope = scope,
            limit = matches.size,
            loadMoreImmediately = matches.isNotEmpty()
        ) { offset ->
            val end = minOf(offset + InfoScreenContract.ListPageItemsCount, matches.size)
            loadWords(matches.subList(offset, end))
        }
    }

    companion object {
        const val SelectedCategory = SelectedVocabularyCategory
    }
}
