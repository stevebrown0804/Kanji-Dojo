package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.use_case

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import ua.syt0r.kanji.core.app_data.AppDataRepository
import ua.syt0r.kanji.core.app_data.UserVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.presentation.common.PaginatableJapaneseWordList
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract

class SearchScreenLoadMoreWordsUseCase(
    private val appDataRepository: AppDataRepository
) : SearchScreenContract.LoadMoreWordsUseCase {

    override suspend fun loadMore(state: SearchScreenContract.ScreenState): PaginatableJapaneseWordList =
        withContext(Dispatchers.IO) {
            val currentWords = state.words.value
            val newItems = appDataRepository.loadVocabularySearchPage(
                text = state.query,
                bundledCategories = state.checkedCategories - UserVocabularyCategory,
                selectedBundledIds = state.selectedVocabularyIds.bundledIds(),
                userWords = state.filteredUserWords,
                totalCount = currentWords.totalCount,
                offset = currentWords.items.size,
                limit = SearchScreenContract.LoadMoreWordsCount
            )
            currentWords.copy(items = currentWords.items + newItems)
        }

}

internal suspend fun AppDataRepository.loadVocabularySearchPage(
    text: String,
    bundledCategories: Set<String>,
    selectedBundledIds: Set<Long>,
    userWords: List<JapaneseWord>,
    totalCount: Int,
    offset: Int,
    limit: Int
): List<JapaneseWord> {
    val userOffset = minOf(offset, userWords.size)
    val userPage = userWords.subList(userOffset, minOf(userOffset + limit, userWords.size))
    val bundledOffset = offset - userOffset
    val bundledLimit = minOf(limit - userPage.size, totalCount - userWords.size - bundledOffset)
    if (bundledLimit <= 0) return userPage

    return userPage + getFilteredWordsWithText(
        text = text,
        categories = bundledCategories,
        selectedIds = selectedBundledIds,
        offset = bundledOffset,
        limit = bundledLimit
    )
}
