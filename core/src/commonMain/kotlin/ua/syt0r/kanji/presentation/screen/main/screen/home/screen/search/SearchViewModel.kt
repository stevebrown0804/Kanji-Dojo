package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.syt0r.kanji.core.analytics.AnalyticsManager
import ua.syt0r.kanji.core.logger.Logger
import ua.syt0r.kanji.core.user_data.KanjiVocabularySelections
import ua.syt0r.kanji.core.user_data.UserVocabulary
import ua.syt0r.kanji.presentation.common.PaginatableJapaneseWordList
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.SearchScreenContract.ScreenState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.search.data.RadicalSearchState

class SearchViewModel(
    private val viewModelScope: CoroutineScope,
    private val processInputUseCase: SearchScreenContract.ProcessInputUseCase,
    private val loadMoreWordsUseCase: SearchScreenContract.LoadMoreWordsUseCase,
    private val loadRadicalsUseCase: SearchScreenContract.LoadRadicalsUseCase,
    private val searchByRadicalsUseCase: SearchScreenContract.SearchByRadicalsUseCase,
    private val updateEnabledRadicalsUseCase: SearchScreenContract.UpdateEnabledRadicalsUseCase,
    private val kanjiVocabularySelections: KanjiVocabularySelections,
    private val userVocabulary: UserVocabulary,
    private val analyticsManager: AnalyticsManager
) : SearchScreenContract.ViewModel {

    // Each changed request has its own identity, including a rapid return to an earlier filter.
    private class SearchInput(
        val text: String = "",
        val categories: Set<String> = emptySet()
    )

    private val searchInput = MutableStateFlow(SearchInput())
    private val loadMoreWordsChannel =
        Channel<ScreenState>(Channel.RENDEZVOUS, BufferOverflow.DROP_LATEST)
    private var displayedResult: ScreenState? = null

    private val radicalsDataInitialLoadChannel = Channel<Unit>(Channel.BUFFERED)
    private val radicalsLoadedCompletable = CompletableDeferred<Unit>()
    private val radicalsSearchQueriesChannel = Channel<Set<String>>(Channel.BUFFERED)

    override val state = mutableStateOf(
        ScreenState(
            isLoading = false,
            characters = emptyList(),
            words = mutableStateOf(PaginatableJapaneseWordList(0, emptyList())),
            query = ""
        )
    )

    override val radicalsState = mutableStateOf(
        RadicalSearchState(
            radicalsListItems = emptyList(),
            characterListItems = emptyList(),
            isLoading = true
        )
    )


    init {
        handleSearchQueries()
        handleRadicalsLoading(radicalsLoadedCompletable)
        handleRadicalSearchQueries(radicalsLoadedCompletable)
        handleLoadMoreWordsRequests()
    }

    override fun search(input: String) {
        updateSearchInput(SearchInput(input, searchInput.value.categories))
    }

    override fun toggleVocabularyCategory(category: String) {
        val current = searchInput.value
        val categories = if (category in current.categories) {
            current.categories - category
        } else {
            current.categories + category
        }
        updateSearchInput(SearchInput(current.text, categories))
    }

    override fun loadMoreWords() {
        val current = state.value
        if (current === displayedResult && current.words.value.canLoadMore) {
            loadMoreWordsChannel.trySend(current)
        }
    }

    override fun loadRadicalsData() {
        radicalsDataInitialLoadChannel.trySend(Unit)
    }

    override fun radicalsSearch(radicals: Set<String>) {
        radicalsSearchQueriesChannel.trySend(radicals)
    }

    private fun updateSearchInput(input: SearchInput) {
        val currentInput = searchInput.value
        if (input.text == currentInput.text && input.categories == currentInput.categories) return

        state.value = state.value.copy(
            isLoading = true,
            checkedCategories = input.categories,
            categoryCounts = displayedResult
                ?.takeIf { it.query == input.text }
                ?.categoryCounts
                .orEmpty()
        )
        searchInput.value = input
    }

    private fun showSearchResult(result: ScreenState) {
        displayedResult = result
        state.value = result
    }

    private fun handleSearchQueries() = viewModelScope.launch {
        combine(searchInput, kanjiVocabularySelections.observeAll(), userVocabulary.observe()) {
            input, selectedIds, userWords -> Triple(input, selectedIds, userWords)
        }.collectLatest { (input, selectedIds, userWords) ->
            if (input !== searchInput.value) return@collectLatest

            val previousResult = displayedResult
            state.value = state.value.copy(isLoading = true)
            try {
                val result = withContext(Dispatchers.IO) {
                    processInputUseCase.process(
                        input = input.text,
                        categories = input.categories,
                        selectedVocabularyIds = selectedIds,
                        userWords = userWords,
                        previousResult = previousResult
                    )
                }
                if (input === searchInput.value) showSearchResult(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                Logger.d("Vocabulary search failed for ${input.text}. $exception")
                if (input === searchInput.value) {
                    state.value = state.value.copy(
                        isLoading = false,
                        characters = previousResult?.takeIf { it.query == input.text }?.characters
                            .orEmpty(),
                        words = mutableStateOf(PaginatableJapaneseWordList(0, emptyList())),
                        query = input.text
                    )
                }
            }
        }
    }

    private fun handleRadicalsLoading(radicalsLoadedCompletable: CompletableDeferred<Unit>) {
        radicalsDataInitialLoadChannel.consumeAsFlow()
            .take(1)
            .onEach {
                val updatedState = withContext(Dispatchers.IO) {
                    RadicalSearchState(
                        radicalsListItems = loadRadicalsUseCase.load(),
                        characterListItems = emptyList(),
                        isLoading = false
                    )
                }
                radicalsState.value = updatedState
                radicalsLoadedCompletable.complete(Unit)
            }
            .launchIn(viewModelScope)
    }

    private fun handleRadicalSearchQueries(
        radicalsLoadedCompletable: CompletableDeferred<Unit>
    ) = viewModelScope.launch {
        radicalsSearchQueriesChannel.consumeAsFlow()
            .distinctUntilChanged()
            .onStart { radicalsLoadedCompletable.await() }
            .onEach { radicalsState.value = radicalsState.value.copy(isLoading = true) }
            .collectLatest { radicals ->
                val currentState = radicalsState.value

                val updatedState = async(Dispatchers.IO) {
                    val searchResult = searchByRadicalsUseCase.search(radicals)
                    val updatedRadicals = updateEnabledRadicalsUseCase.update(
                        allRadicals = currentState.radicalsListItems,
                        selectedRadicals = radicals
                    )
                    RadicalSearchState(
                        radicalsListItems = updatedRadicals,
                        characterListItems = searchResult.listData,
                        isLoading = false
                    )
                }

                radicalsState.value = updatedState.await()
            }
    }

    private fun handleLoadMoreWordsRequests() = viewModelScope.launch {
        loadMoreWordsChannel.consumeAsFlow()
            .collect { requestedState ->
                if (requestedState === state.value) {
                    val updatedWords = loadMoreWordsUseCase.loadMore(requestedState)
                    if (requestedState === state.value) {
                        showSearchResult(requestedState.copy(words = mutableStateOf(updatedWords)))
                    }
                }
            }
    }

}
