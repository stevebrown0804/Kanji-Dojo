package ua.syt0r.kanji.presentation.screen.main.screen.info

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import ua.syt0r.kanji.core.app_data.KanjiVocabularyEntry
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
import ua.syt0r.kanji.core.app_data.UserVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.japanese.hiraganaToKatakana
import ua.syt0r.kanji.core.japanese.katakanaToHiragana
import ua.syt0r.kanji.presentation.common.Paginateable
import ua.syt0r.kanji.presentation.common.paginateable

class KanjiInfoVocabulary(
    private val catalogEntries: List<KanjiVocabularyEntry>,
    val selectedIds: Flow<Set<Long>>,
    private val loadWords: suspend (List<KanjiVocabularyEntry>) -> List<JapaneseWord>,
    val selectWord: suspend (Long) -> Unit,
    val userWords: Flow<List<JapaneseWord>> = flowOf(emptyList())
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

    fun selectedCount(selectedIds: Set<Long>, userWords: List<JapaneseWord>): Int =
        selectedIds.count { it in entryIds } + userWords.count { it.id in selectedIds }

    suspend fun paginate(
        scope: CoroutineScope,
        query: String,
        checkedCategories: Set<String>,
        selectedIds: Set<Long>,
        userWords: List<JapaneseWord> = emptyList()
    ): Paginateable<JapaneseWord> {
        val userWordsById = userWords.associateBy { it.id }
        val matches = withContext(Dispatchers.Default) {
            val userEntries = userWords.map { word ->
                val reading = word.reading
                KanjiVocabularyEntry(
                    id = word.id,
                    displaySpelling = reading.kanjiReading ?: reading.kanaReading,
                    searchForms = listOfNotNull(reading.kanjiReading, reading.kanaReading),
                    categories = setOf(UserVocabularyCategory)
                )
            }
            val entries = userEntries.asSequence() + catalogEntries.asSequence()
            val searchText = query.trim()
            if (searchText.isNotEmpty()) {
                val searchForms = setOf(
                    searchText,
                    searchText.map { if (it in 'ァ'..'ヶ') katakanaToHiragana(it) else it }
                        .joinToString(""),
                    searchText.map { if (it in 'ぁ'..'ゖ') hiraganaToKatakana(it) else it }
                        .joinToString("")
                )
                return@withContext entries.filter { entry ->
                    entry.searchForms.any { form ->
                        searchForms.any { form.contains(it, ignoreCase = true) }
                    }
                }.toList()
            }

            if (checkedCategories.isEmpty()) {
                return@withContext if (userEntries.isEmpty()) catalogEntries else userEntries + catalogEntries
            }

            val includeSelected = SelectedCategory in checkedCategories
            entries.filter { entry ->
                (includeSelected && entry.id in selectedIds) ||
                    entry.categories.any { it in checkedCategories }
            }.toList()
        }

        return paginateable(
            coroutineScope = scope,
            limit = matches.size,
            loadMoreImmediately = matches.isNotEmpty()
        ) { offset ->
            val end = minOf(offset + InfoScreenContract.ListPageItemsCount, matches.size)
            val page = matches.subList(offset, end)
            val savedWords = page.mapNotNull { userWordsById[it.id] }
            val bundledEntries = page.filterNot { it.id in userWordsById }
            if (bundledEntries.isEmpty()) savedWords else savedWords + loadWords(bundledEntries)
        }
    }

    companion object {
        const val SelectedCategory = SelectedVocabularyCategory
    }
}
