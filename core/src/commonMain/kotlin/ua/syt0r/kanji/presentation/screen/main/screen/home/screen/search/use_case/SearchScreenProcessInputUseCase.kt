package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.use_case

import androidx.compose.runtime.mutableStateOf
import ua.syt0r.kanji.core.app_data.AppDataRepository
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
import ua.syt0r.kanji.core.app_data.UserVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.japanese.isKana
import ua.syt0r.kanji.presentation.common.PaginatableJapaneseWordList
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract

class SearchScreenProcessInputUseCase(
    private val appDataRepository: AppDataRepository
) : SearchScreenContract.ProcessInputUseCase {

    override suspend fun process(
        input: String,
        categories: Set<String>,
        selectedVocabularyIds: Set<Long>,
        userWords: List<JapaneseWord>,
        previousResult: SearchScreenContract.ScreenState?
    ): SearchScreenContract.ScreenState {
        val previousForText = previousResult?.takeIf { it.query == input }
        val knownCharacters = previousForText?.characters ?: input.mapNotNull {
            val charString = it.toString()
            val areStrokesAvailable = appDataRepository.getStrokes(charString).isNotEmpty()

            val isKnown = areStrokesAvailable && when {
                it.isKana() -> true
                else -> appDataRepository.getReadings(charString).isNotEmpty()
            }

            if (isKnown) charString else null
        }

        val selectedBundledIds = selectedVocabularyIds.bundledIds()
        val sameBundledSelection = previousForText?.selectedVocabularyIds?.bundledIds() ==
            selectedBundledIds
        val bundledCategoryCounts = if (input.isBlank()) {
            emptyMap()
        } else {
            previousForText?.takeIf { sameBundledSelection }?.bundledCategoryCounts
                ?: appDataRepository.getVocabularySearchCategoryCounts(input, selectedBundledIds)
        }

        val matchingUserWords = findUserWords(input, userWords)
        val selectedUserWordCount = matchingUserWords.count { it.id in selectedVocabularyIds }
        val categoryCounts = bundledCategoryCounts.toMutableMap().apply {
            if (matchingUserWords.isNotEmpty()) {
                put(UserVocabularyCategory, matchingUserWords.size)
            }
            if (selectedUserWordCount > 0) {
                val bundledSelectionCount = get(SelectedVocabularyCategory) ?: 0
                put(SelectedVocabularyCategory, bundledSelectionCount + selectedUserWordCount)
            }
        }
        val filteredUserWords = when {
            categories.isEmpty() || UserVocabularyCategory in categories -> matchingUserWords
            SelectedVocabularyCategory in categories ->
                matchingUserWords.filter { it.id in selectedVocabularyIds }
            else -> emptyList()
        }

        val previousWithSameBundledFilter = previousForText?.takeIf {
            it.checkedCategories == categories &&
                (sameBundledSelection || SelectedVocabularyCategory !in categories)
        }
        val words = previousWithSameBundledFilter
            ?.takeIf { it.filteredUserWords == filteredUserWords }
            ?.words
            ?: mutableStateOf(
                getWords(
                    input = input,
                    categories = categories,
                    selectedBundledIds = selectedBundledIds,
                    bundledCategoryCounts = bundledCategoryCounts,
                    filteredUserWords = filteredUserWords,
                    cachedBundledCount = previousWithSameBundledFilter?.let {
                        it.words.value.totalCount - it.filteredUserWords.size
                    }
                )
            )

        return SearchScreenContract.ScreenState(
            isLoading = false,
            characters = knownCharacters,
            words = words,
            query = input,
            categoryCounts = categoryCounts,
            checkedCategories = categories,
            selectedVocabularyIds = selectedVocabularyIds,
            filteredUserWords = filteredUserWords,
            bundledCategoryCounts = bundledCategoryCounts
        )
    }

    private suspend fun getWords(
        input: String,
        categories: Set<String>,
        selectedBundledIds: Set<Long>,
        bundledCategoryCounts: Map<String, Int>,
        filteredUserWords: List<JapaneseWord>,
        cachedBundledCount: Int?
    ): PaginatableJapaneseWordList {
        if (input.isBlank()) return PaginatableJapaneseWordList(0, emptyList())

        val bundledCategories = categories - UserVocabularyCategory
        val bundledCount = when {
            cachedBundledCount != null -> cachedBundledCount
            categories.isNotEmpty() && bundledCategories.isEmpty() -> 0
            bundledCategories.size == 1 -> bundledCategoryCounts[bundledCategories.single()] ?: 0
            else -> appDataRepository.getFilteredWordsWithTextCount(
                text = input,
                categories = bundledCategories,
                selectedIds = selectedBundledIds
            )
        }
        val totalCount = bundledCount + filteredUserWords.size
        val items = appDataRepository.loadVocabularySearchPage(
            text = input,
            bundledCategories = bundledCategories,
            selectedBundledIds = selectedBundledIds,
            userWords = filteredUserWords,
            totalCount = totalCount,
            offset = 0,
            limit = SearchScreenContract.InitialWordsCount
        )
        return PaginatableJapaneseWordList(totalCount, items)
    }

    private fun findUserWords(input: String, userWords: List<JapaneseWord>): List<JapaneseWord> {
        if (input.isBlank() || userWords.isEmpty()) return emptyList()

        // Match the wildcards accepted by the bundled dictionary's SQLite LIKE search.
        val wildcardPattern = if ('%' in input || '_' in input) {
            val pattern = Regex("%+|_|[^%_]+").findAll(input).joinToString("") { token ->
                when (token.value.first()) {
                    '%' -> "[\\s\\S]*"
                    '_' -> "[\\s\\S]"
                    else -> Regex.escape(token.value)
                }
            }
            Regex(pattern, RegexOption.IGNORE_CASE)
        } else {
            null
        }
        fun matches(reading: String): Boolean = wildcardPattern?.containsMatchIn(reading)
            ?: reading.contains(input, ignoreCase = true)

        return userWords.filter { word ->
            matches(word.reading.kanaReading) || word.reading.kanjiReading?.let(::matches) == true
        }
    }

}

internal fun Set<Long>.bundledIds(): Set<Long> = filterTo(mutableSetOf()) { it >= 0 }
