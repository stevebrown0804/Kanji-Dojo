import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import ua.syt0r.kanji.core.analytics.PrintAnalyticsManager
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.app_data.data.VocabReading
import ua.syt0r.kanji.core.user_data.KanjiVocabularySelections
import ua.syt0r.kanji.presentation.common.PaginatableJapaneseWordList
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract.ScreenState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchViewModel
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.data.RadicalSearchListItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SearchVocabularyCategoryTest {
    @Test
    fun changingCategoriesKeepsTheQueryAndDiscardsAnOlderPage() = runBlocking {
        val selectedIds = MutableStateFlow(setOf(2L))
        val pageRequested = CompletableDeferred<ScreenState>()
        val releasePage = CompletableDeferred<Unit>()
        val job = SupervisorJob(coroutineContext[Job])
        val viewModel = SearchViewModel(
            viewModelScope = CoroutineScope(coroutineContext + job),
            processInputUseCase = object : SearchScreenContract.ProcessInputUseCase {
                override suspend fun process(
                    input: String,
                    categories: Set<String>,
                    selectedVocabularyIds: Set<Long>,
                    previousResult: ScreenState?
                ): ScreenState {
                    val words = when {
                        input.isEmpty() -> PaginatableJapaneseWordList(0, emptyList())
                        SelectedVocabularyCategory in categories ->
                            PaginatableJapaneseWordList(1, selectedVocabularyIds.map(::word))
                        else -> PaginatableJapaneseWordList(3, listOf(word(1)))
                    }
                    return ScreenState(
                        isLoading = false,
                        characters = input.map(Char::toString),
                        words = mutableStateOf(words),
                        query = input,
                        categoryCounts = mapOf(SelectedVocabularyCategory to selectedVocabularyIds.size),
                        checkedCategories = categories,
                        selectedVocabularyIds = selectedVocabularyIds
                    )
                }
            },
            loadMoreWordsUseCase = object : SearchScreenContract.LoadMoreWordsUseCase {
                override suspend fun loadMore(state: ScreenState): PaginatableJapaneseWordList {
                    pageRequested.complete(state)
                    releasePage.await()
                    return PaginatableJapaneseWordList(3, listOf(word(1), word(2), word(3)))
                }
            },
            loadRadicalsUseCase = object : SearchScreenContract.LoadRadicalsUseCase {
                override suspend fun load() = emptyList<RadicalSearchListItem>()
            },
            searchByRadicalsUseCase = object : SearchScreenContract.SearchByRadicalsUseCase {
                override suspend fun search(radicals: Set<String>) =
                    error("Unexpected radical search")
            },
            updateEnabledRadicalsUseCase = object : SearchScreenContract.UpdateEnabledRadicalsUseCase {
                override suspend fun update(
                    allRadicals: List<RadicalSearchListItem>,
                    selectedRadicals: Set<String>
                ) = allRadicals
            },
            kanjiVocabularySelections = object : KanjiVocabularySelections {
                override fun observe(kanji: String) = selectedIds
                override fun observeAll() = selectedIds
                override suspend fun select(kanji: String, entryId: Long) = Unit
            },
            analyticsManager = PrintAnalyticsManager()
        )

        try {
            viewModel.search("日")
            viewModel.awaitResult("日", emptySet())
            viewModel.toggleVocabularyCategory("station")
            viewModel.toggleVocabularyCategory("station")
            val unfiltered = viewModel.awaitResult("日", emptySet())
            viewModel.loadMoreWords()
            assertSame(unfiltered, withTimeout(5_000) { pageRequested.await() })

            val categories = setOf(SelectedVocabularyCategory)
            viewModel.toggleVocabularyCategory(SelectedVocabularyCategory)
            val filtered = viewModel.awaitResult("日", categories)
            assertEquals(listOf("日"), filtered.characters)
            assertEquals(listOf(2L), filtered.words.value.items.map { it.id })

            releasePage.complete(Unit)
            yield()
            assertSame(filtered, viewModel.state.value)

            viewModel.search("")
            val cleared = viewModel.awaitResult("", categories)
            assertEquals(emptyList(), cleared.words.value.items)
            viewModel.search("月")
            val newQuery = viewModel.awaitResult("月", categories)
            assertEquals(listOf("月"), newQuery.characters)
            assertEquals(listOf(2L), newQuery.words.value.items.map { it.id })
        } finally {
            job.cancelAndJoin()
        }
    }

    private suspend fun SearchViewModel.awaitResult(query: String, categories: Set<String>): ScreenState =
        withTimeout(5_000) {
            var current = state.value
            while (
                current.isLoading ||
                current.query != query ||
                current.checkedCategories != categories
            ) {
                delay(1)
                current = state.value
            }
            current
        }

    private fun word(id: Long) = JapaneseWord(
        id = id,
        reading = VocabReading(null, "にち", null),
        glossary = emptyList(),
        partOfSpeechList = emptyList()
    )
}
