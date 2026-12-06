import androidx.compose.runtime.mutableStateOf
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import ua.syt0r.kanji.core.analytics.PrintAnalyticsManager
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
import ua.syt0r.kanji.core.app_data.SqlDelightAppDataRepository
import ua.syt0r.kanji.core.app_data.UserVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.app_data.data.VocabReading
import ua.syt0r.kanji.core.app_data.db.AppDataDatabase
import ua.syt0r.kanji.core.user_data.KanjiVocabularySelections
import ua.syt0r.kanji.core.user_data.UserVocabulary
import ua.syt0r.kanji.presentation.common.PaginatableJapaneseWordList
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract.ScreenState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchViewModel
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.data.RadicalSearchListItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.use_case.SearchScreenLoadMoreWordsUseCase
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.use_case.SearchScreenProcessInputUseCase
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
                    userWords: List<JapaneseWord>,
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
            userVocabulary = object : UserVocabulary {
                override fun observe() = flowOf(emptyList<JapaneseWord>())
                override suspend fun find(entryId: Long) = null
                override suspend fun add(writtenForm: String?, kanaReading: String, meaning: String) =
                    error("Unexpected save")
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

    @Test
    fun savedWordsPageWithDictionaryMatchesAndCountOnceAcrossCategories() = runBlocking {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            AppDataDatabase.Schema.create(driver)
            for (id in 1..3) {
                driver.execute(null, "INSERT INTO vocab_entry VALUES ($id)", 0)
                driver.execute(
                    null,
                    "INSERT INTO vocab_kana_element VALUES ($id, $id, 'やま$id', 1, $id)",
                    0
                )
                driver.execute(null, "INSERT INTO vocab_sense VALUES ($id, $id)", 0)
            }
            val repository = SqlDelightAppDataRepository(CompletableDeferred(AppDataDatabase(driver)))
            val search = SearchScreenProcessInputUseCase(repository)
            val paging = SearchScreenLoadMoreWordsUseCase(repository)
            val userWords = (1L..53L).map { id ->
                word(-id).copy(reading = VocabReading("山$id", "やま$id", null))
            } + word(-54L).copy(reading = VocabReading(null, "そら", null))
            val selectedIds = setOf(1L, -1L, -54L)
            val initial = search.process("や_", emptySet(), selectedIds, userWords, null)
            assertEquals(53, initial.categoryCounts[UserVocabularyCategory])
            assertEquals(2, initial.categoryCounts[SelectedVocabularyCategory])
            assertEquals(56, initial.words.value.totalCount)
            assertEquals((1L..50L).map { -it }, initial.words.value.items.map { it.id })

            val expanded = paging.loadMore(initial)
            val expected = (1L..53L).map { -it } + listOf(1L, 2L, 3L)
            assertEquals(expected, expanded.items.map { it.id })

            val categories = setOf(UserVocabularyCategory, SelectedVocabularyCategory)
            val filtered = search.process("や_", categories, selectedIds, userWords, initial)
            assertEquals(54, filtered.words.value.totalCount)
            assertEquals(expected.filter { it < 0 || it == 1L }, paging.loadMore(filtered).items.map { it.id })

            val spellingMatch = search.process("山53", emptySet(), selectedIds, userWords, filtered)
            assertEquals(listOf(-53L), spellingMatch.words.value.items.map { it.id })
            val kanaOnlyMatch = search.process("そら", emptySet(), selectedIds, userWords, spellingMatch)
            assertEquals(listOf(-54L), kanaOnlyMatch.words.value.items.map { it.id })

            val unrelatedSave = userWords + word(-55L)
            val unchanged = search.process("そら", emptySet(), selectedIds, unrelatedSave, kanaOnlyMatch)
            assertSame(kanaOnlyMatch.words, unchanged.words)
            val newMatch = word(-56L).copy(reading = VocabReading(null, "そらいろ", null))
            val updated = search.process("そら", emptySet(), selectedIds, unrelatedSave + newMatch, unchanged)
            assertEquals(listOf(-54L, -56L), updated.words.value.items.map { it.id })
        }
    }

    @Test
    fun dictionaryCategoriesUseTheEntrySourceAndDistinctTagsAcrossSenses() = runBlocking {
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            AppDataDatabase.Schema.create(driver)
            driver.execute(null, "INSERT INTO vocab_entry VALUES (1), (2), (3), (4)", 0)
            driver.execute(null, "INSERT INTO jmnedict_entry VALUES (2), (3)", 0)
            driver.execute(null, "INSERT INTO additional_station_entry VALUES (4)", 0)
            driver.execute(null, "INSERT INTO vocab_sense VALUES (1, 1), (2, 2), (3, 2), (4, 3), (5, 4)", 0)
            driver.execute(
                null,
                """
                INSERT INTO vocab_sense_miscellaneous VALUES
                    (1, 'abbr'), (2, 'place'), (2, 'person'), (3, 'place'), (3, 'surname'), (5, 'station')
                """.trimIndent(),
                0
            )

            val repository = SqlDelightAppDataRepository(CompletableDeferred(AppDataDatabase(driver)))
            assertEquals(setOf("kanji-dojo"), repository.getVocabularyCategories(1L))
            assertEquals(setOf("place", "person", "surname"), repository.getVocabularyCategories(2L))
            assertEquals(setOf("unclass"), repository.getVocabularyCategories(3L))
            assertEquals(setOf("station"), repository.getVocabularyCategories(4L))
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
