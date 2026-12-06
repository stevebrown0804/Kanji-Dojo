package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.use_case

import androidx.compose.runtime.mutableStateOf
import ua.syt0r.kanji.core.app_data.AppDataRepository
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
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

        val previousWithSelection = previousForText?.takeIf {
            it.selectedVocabularyIds == selectedVocabularyIds
        }
        val categoryCounts = if (input.isEmpty()) {
            emptyMap()
        } else {
            previousWithSelection?.categoryCounts
                ?: appDataRepository.getVocabularySearchCategoryCounts(input, selectedVocabularyIds)
        }

        val words = previousForText
            ?.takeIf {
                it.checkedCategories == categories &&
                    (previousWithSelection != null || SelectedVocabularyCategory !in categories)
            }
            ?.words
            ?: mutableStateOf(getWords(input, categories, selectedVocabularyIds, categoryCounts))

        return SearchScreenContract.ScreenState(
            isLoading = false,
            characters = knownCharacters,
            words = words,
            query = input,
            categoryCounts = categoryCounts,
            checkedCategories = categories,
            selectedVocabularyIds = selectedVocabularyIds
        )
    }

    private suspend fun getWords(
        input: String,
        categories: Set<String>,
        selectedVocabularyIds: Set<Long>,
        categoryCounts: Map<String, Int>
    ): PaginatableJapaneseWordList {
        if (input.isEmpty()) return PaginatableJapaneseWordList(0, emptyList())

        val totalCount = categories.singleOrNull()?.let { categoryCounts[it] ?: 0 }
            ?: appDataRepository.getFilteredWordsWithTextCount(
                text = input,
                categories = categories,
                selectedIds = selectedVocabularyIds
            )
        val items = if (totalCount > 0) {
            appDataRepository.getFilteredWordsWithText(
                text = input,
                categories = categories,
                selectedIds = selectedVocabularyIds,
                limit = SearchScreenContract.InitialWordsCount
            )
        } else {
            emptyList()
        }
        return PaginatableJapaneseWordList(totalCount, items)
    }

}
