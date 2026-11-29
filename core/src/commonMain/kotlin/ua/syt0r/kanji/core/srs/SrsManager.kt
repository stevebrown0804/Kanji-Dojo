package ua.syt0r.kanji.core.srs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import ua.syt0r.kanji.core.logger.Logger
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.time.toStudyDate
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import kotlin.time.measureTime

abstract class SrsManager<ItemType, PracticeType, Deck>(
    deckChangesFlow: Flow<Unit>,
    srsChangesFlow: SharedFlow<Unit>,
    private val dailyLimitManager: DailyLimitManager,
    private val timeUtils: TimeUtils,
    private val appPreferences: PreferencesContract.AppPreferences,
    coroutineScope: CoroutineScope
) where PracticeType : ua.syt0r.kanji.core.srs.PracticeType,
        Deck : SrsDeckData<PracticeType, ItemType> {

    private var cache: SrsDecksData<Deck, PracticeType>? = null

    private val cacheMutex = Mutex()
    private lateinit var cachedResetTime: LocalTime
    private lateinit var currentSrsDate: LocalDate

    private val _dataChangeFlow = MutableSharedFlow<Unit>()
    val dataChangeFlow: SharedFlow<Unit> = _dataChangeFlow

    init {
        merge(
            deckChangesFlow,
            srsChangesFlow,
            dailyLimitManager.changesFlow
        )
            .onEach { invalidate() }
            .launchIn(coroutineScope)

        coroutineScope.launch {
            appPreferences.dailyResetTime.onModified
                .onStart { emit(appPreferences.dailyResetTime.get()) }
                .collectLatest { resetTime ->
                    invalidate()
                    // An open dashboard also needs to update when tomorrow's cards become due.
                    while (true) {
                        val now = timeUtils.now()
                        val zone = TimeZone.currentSystemDefault()
                        val tomorrow = now.toStudyDate(resetTime, zone).plus(1, DateTimeUnit.DAY)
                        val nextReset = LocalDateTime(tomorrow, resetTime).toInstant(zone)
                        delay(nextReset - now)
                        invalidate()
                    }
                }
        }
    }

    private suspend fun invalidate() {
        cacheMutex.withLock { cache = null }
        _dataChangeFlow.emit(Unit)
    }

    protected abstract val practiceTypes: List<PracticeType>

    protected abstract suspend fun getDeckDescriptors(): List<SrsDeckDescriptor<ItemType, PracticeType>>
    protected abstract suspend fun getDeckSortConfiguration(): DeckSortConfiguration
    protected abstract suspend fun getDeckLimit(
        configuration: DailyLimitConfiguration,
        newDoneToday: Int,
        dueDoneToday: Int
    ): DeckLimit.EnabledDeckLimit

    abstract suspend fun createDeck(
        deckDescriptor: SrsDeckDescriptor<ItemType, PracticeType>,
        deckLimit: DeckLimit,
        currentSrsDate: LocalDate
    ): Deck

    private suspend fun getDecksComparator(): Comparator<SrsDeckDescriptor<ItemType, PracticeType>> {
        val deckSortConfiguration = getDeckSortConfiguration()
        return when {
            deckSortConfiguration.sortByReviewDate -> compareByDescending { it.lastReview }
            else -> compareByDescending { it.position }
        }
    }

    protected suspend fun getDecksInternal(): SrsDecksData<Deck, PracticeType> = cacheMutex.withLock {
        val resetTime = appPreferences.dailyResetTime.get()
        val today = timeUtils.now().toStudyDate(resetTime)
        cache?.let { if (currentSrsDate == today && cachedResetTime == resetTime) return@withLock it }
        cache = null
        cachedResetTime = resetTime
        currentSrsDate = today

        val deckDescriptors: List<SrsDeckDescriptor<ItemType, PracticeType>>

        // TODO optimize
        val descriptorsLoadingTime = measureTime {
            deckDescriptors = getDeckDescriptors().sortedWith(getDecksComparator())
        }
        Logger.d("descriptorsLoadingTime[$descriptorsLoadingTime]")

        val cardsReviewedToday = deckDescriptors
            .flatMap { deck -> deck.itemsData.values.flatMap { it.itemsData.values } }
            .filter { it.lastReviewSrsDate == currentSrsDate }
            .distinctBy { it.lastReviewKey }
        val (newCardsReviewedToday, dueCardsReviewedToday) =
            cardsReviewedToday.partition { it.firstReviewSrsDate == currentSrsDate }

        val isDailyLimitEnabled = dailyLimitManager.isEnabled()
        val dailyLimitConfiguration = dailyLimitManager.getConfiguration()

        val deckLimit = when {
            !isDailyLimitEnabled -> DeckLimit.Disabled
            else -> getDeckLimit(
                configuration = dailyLimitConfiguration,
                newDoneToday = newCardsReviewedToday.size,
                dueDoneToday = dueCardsReviewedToday.size
            )
        }

        val decks = deckDescriptors.map { createDeck(it, deckLimit, currentSrsDate) }

        val dailyProgress: SrsDailyProgress<PracticeType> = getDailyProgress(
            newCardsReviewedToday = newCardsReviewedToday,
            dueCardsReviewedToday = dueCardsReviewedToday,
            decks = decks,
            deckLimit = deckLimit
        )

        SrsDecksData(
            decks = decks,
            dailyLimitEnabled = isDailyLimitEnabled,
            dailyLimitConfiguration = dailyLimitConfiguration,
            dailyProgress = dailyProgress,
            uniqueCardsCount = decks.flatMap { it.items }.distinct().size
        ).also { cache = it }
    }

    protected fun Instant.toSrsDate(): LocalDate = toStudyDate(cachedResetTime)

    protected fun getSrsStatus(srsCard: SrsCard?): SrsItemStatus {
        return getStatusForDate(srsCard?.expectedReview?.toSrsDate())
    }

    protected fun getStatusForDate(expectedReviewDate: LocalDate?): SrsItemStatus {
        return when {
            expectedReviewDate == null -> SrsItemStatus.New
            expectedReviewDate > currentSrsDate -> SrsItemStatus.Done
            else -> SrsItemStatus.Review
        }
    }

    protected fun PracticeTypeDeckData<ItemType>.toProgress(
        deckLimit: DeckLimit,
        practiceType: PracticeType,
        today: LocalDate
    ): SrsDeckProgress<ItemType> {

        val done = mutableListOf<ItemType>()
        val due = mutableListOf<ItemType>()
        val new = mutableListOf<ItemType>()

        itemsData.forEach { (item, cardData) ->
            val list = when (cardData.status) {
                SrsItemStatus.Done -> done
                SrsItemStatus.Review -> due
                SrsItemStatus.New -> new
            }
            list.add(item)
        }

        val newToday: Int
        val dueToday: Int

        when (deckLimit) {
            is DeckLimit.Disabled -> {
                newToday = 0
                dueToday = 0
            }

            is DeckLimit.Combined -> {
                newToday = deckLimit.newDone
                dueToday = deckLimit.dueDone
            }

            is DeckLimit.Separate -> {
                newToday = itemsData.values.count { it.firstReviewSrsDate == today }
                dueToday = itemsData.values.count { it.lastReviewSrsDate == today && it.firstReviewSrsDate != today }
            }
        }

        val practiceLimit = deckLimit.getLimit(practiceType)
        val newLeft = (practiceLimit.new - newToday).coerceAtLeast(0)
        val dueLeft = (practiceLimit.due - dueToday).coerceAtLeast(0)

        return SrsDeckProgress(
            itemsData = itemsData,
            done = done,
            due = due,
            new = new,
            dailyNew = new.take(newLeft),
            dailyDue = due.take(dueLeft)
        )
    }

    private fun getDailyProgress(
        newCardsReviewedToday: List<SrsCardData>,
        dueCardsReviewedToday: List<SrsCardData>,
        decks: List<Deck>,
        deckLimit: DeckLimit,
    ): SrsDailyProgress<PracticeType> {
        val leftoversByPracticeTypeMap = practiceTypes.associateWith { practiceType ->
            val limit = deckLimit.getLimit(practiceType)
            val newReviewedByPracticeType = newCardsReviewedToday
                .filter { it.key.practiceType == practiceType.srsPracticeType.value }
            val dueReviewedByPracticeType = dueCardsReviewedToday
                .filter { it.key.practiceType == practiceType.srsPracticeType.value }
            val newLeft = (limit.new - newReviewedByPracticeType.size).coerceAtLeast(0)
            val dueLeft = (limit.due - dueReviewedByPracticeType.size).coerceAtLeast(0)
            val progress = decks.map { it.progressMap.getValue(practiceType) }
            fun uniqueCount(items: (SrsDeckProgress<ItemType>) -> List<ItemType>) = progress
                .flatMap { deck -> items(deck).map { deck.itemsData.getValue(it).scheduleKey } }
                .distinct().size
            DailyLeftover(
                new = uniqueCount { it.dailyNew }.coerceAtMost(newLeft),
                due = uniqueCount { it.dailyDue }.coerceAtMost(dueLeft)
            )
        }

        val leftoversList = leftoversByPracticeTypeMap.toList()

        val totalLeftover = when (deckLimit) {
            is DeckLimit.Combined -> DailyLeftover(
                new = leftoversList.sumOf { it.second.new }.coerceAtMost(deckLimit.limit.new),
                due = leftoversList.sumOf { it.second.due }.coerceAtMost(deckLimit.limit.due)
            )

            DeckLimit.Disabled,
            is DeckLimit.Separate -> DailyLeftover(
                new = leftoversList.sumOf { (practiceType, leftover) ->
                    val limit = deckLimit.getLimit(practiceType).new
                    leftover.new.coerceAtMost(limit)
                },
                due = leftoversList.sumOf { (practiceType, leftover) ->
                    val limit = deckLimit.getLimit(practiceType).due
                    leftover.due.coerceAtMost(limit)
                }
            )
        }

        return SrsDailyProgress(
            newReviewed = newCardsReviewedToday.size,
            dueReviewed = dueCardsReviewedToday.size,
            leftoversByPracticeTypeMap = leftoversByPracticeTypeMap,
            totalLeftover = totalLeftover
        )
    }

}
