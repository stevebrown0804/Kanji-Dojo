package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.use_case

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import ua.syt0r.kanji.core.app_data.AppDataRepository
import ua.syt0r.kanji.presentation.common.PaginatableJapaneseWordList
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract

class SearchScreenLoadMoreWordsUseCase(
    private val appDataRepository: AppDataRepository
) : SearchScreenContract.LoadMoreWordsUseCase {

    override suspend fun loadMore(state: SearchScreenContract.ScreenState): PaginatableJapaneseWordList =
        withContext(Dispatchers.IO) {
            val currentWords = state.words.value
            val newItems = appDataRepository.getFilteredWordsWithText(
                text = state.query,
                categories = state.checkedCategories,
                selectedIds = state.selectedVocabularyIds,
                offset = currentWords.items.size,
                limit = SearchScreenContract.LoadMoreWordsCount
            )
            currentWords.copy(items = currentWords.items + newItems)
        }

}
