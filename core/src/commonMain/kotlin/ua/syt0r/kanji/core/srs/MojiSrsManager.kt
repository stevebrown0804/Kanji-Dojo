package ua.syt0r.kanji.core.srs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.user_data.database.FixedMojiCard
import ua.syt0r.kanji.core.user_data.database.MojiDeck
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.core.user_data.database.MojiPracticeRepository
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract

interface MojiSrsManager {
    val dataChangeFlow: SharedFlow<Unit>
    suspend fun getDecks(): MojiSrsDecksData
    suspend fun getDeck(deckId: Long): MojiSrsDeck
}

typealias MojiSrsDecksData = SrsDecksData<MojiSrsDeck, MojiPracticeType>
typealias MojiSrsDeckDescriptor = SrsDeckDescriptor<String, MojiPracticeType>
typealias MojiSrsDeckProgress = SrsDeckProgress<String>

data class MojiSrsDeck(
    override val id: Long,
    override val title: String,
    override val position: Int,
    override val items: List<String>,
    override val lastReview: Instant?,
    override val progressMap: Map<MojiPracticeType, MojiSrsDeckProgress>
) : SrsDeckData<MojiPracticeType, String>

class DefaultMojiSrsManager(
    private val practiceRepository: MojiPracticeRepository,
    private val schedulingRepository: MojiDeckSchedulingRepository,
    private val srsCardRepository: SrsCardRepository,
    dailyLimitManager: DailyLimitManager,
    timeUtils: TimeUtils,
    private val appPreferences: PreferencesContract.AppPreferences,
    private val reviewHistoryRepository: ReviewHistoryRepository,
    coroutineScope: CoroutineScope
) : SrsManager<String, MojiPracticeType, MojiSrsDeck>(
    deckChangesFlow = merge(practiceRepository.changesFlow, schedulingRepository.changesFlow),
    srsChangesFlow = srsCardRepository.changesFlow,
    dailyLimitManager = dailyLimitManager,
    timeUtils = timeUtils,
    appPreferences = appPreferences,
    coroutineScope = coroutineScope
), MojiSrsManager {

    override val practiceTypes: List<MojiPracticeType> = MojiPracticeType.entries

    override suspend fun getDecks(): MojiSrsDecksData {
        return getDecksInternal()
    }

    override suspend fun getDeck(deckId: Long): MojiSrsDeck {
        return getDecksInternal().decks.first { it.id == deckId }
    }

    override suspend fun getDeckDescriptors(): List<MojiSrsDeckDescriptor> {
        val lastFixedReviews = schedulingRepository.getLastFixedReviewsByDeck()
        return practiceRepository.getDecks().map { getDeckDescriptor(it, lastFixedReviews[it.id]) }
    }

    private suspend fun getDeckDescriptor(deck: MojiDeck, lastFixedReview: Instant?): MojiSrsDeckDescriptor {
        val items = practiceRepository.getDeckCharacters(deck.id)
        val historyStats = reviewHistoryRepository.getReviewHistoryStatsForKeys(items)
        val fixedCards = when (schedulingRepository.getSettings(deck.id)?.type) {
            MojiDeckSchedulingType.Fixed -> schedulingRepository.getFixedCards(deck.id)
            else -> null
        }

        val itemsDataMap = MojiPracticeType.entries.associateWith { practiceType ->
            val fixedWritingCards = fixedCards.takeIf { practiceType == MojiPracticeType.Writing }
            val fixedDeckId = fixedWritingCards?.let { deck.id }
            val itemsData: Map<String, SrsCardData> = items.associateWith cardData@{ moji ->
                val key = practiceType.toSrsKey(moji)
                val card = srsCardRepository.get(key)
                val firstSrsReview = historyStats[moji]?.practiceTypeToDataMap?.get(key.practiceType)?.firstReview
                val fixed = fixedWritingCards?.get(moji)
                // Saving an interval override alone does not give the card a fixed due date.
                if (fixed?.dueDate != null) {
                    return@cardData fixedCardData(key, deck.id, fixed, firstSrsReview ?: card?.lastReview)
                }
                SrsCardData(
                    key = key,
                    card = card,
                    status = getSrsStatus(card),
                    lapses = card?.fsrsCard?.lapses ?: 0,
                    repeats = card?.fsrsCard?.repeats ?: 0,
                    firstReview = firstSrsReview,
                    firstReviewSrsDate = firstSrsReview?.toSrsDate(),
                    lastReview = card?.lastReview,
                    lastReviewSrsDate = card?.lastReview?.toSrsDate(),
                    expectedReviewDate = card?.expectedReview?.toSrsDate(),
                    fixedDeckId = fixedDeckId
                )
            }
            PracticeTypeDeckData(itemsData = itemsData)
        }

        return MojiSrsDeckDescriptor(
            id = deck.id,
            title = deck.name,
            position = deck.position,
            lastReview = listOfNotNull(
                historyStats.values.flatMap { it.practiceTypeToDataMap.values }.maxOfOrNull { it.lastReview },
                lastFixedReview
            ).maxOrNull(),
            items = items,
            itemsData = itemsDataMap
        )
    }

    private fun fixedCardData(
        key: SrsCardKey, deckId: Long, fixed: FixedMojiCard, firstSrsReview: Instant?
    ): SrsCardData {
        val firstReview = listOfNotNull(firstSrsReview, fixed.firstReview).minOrNull()
        return SrsCardData(
            key = key,
            card = null,
            status = getStatusForDate(fixed.dueDate),
            lapses = 0,
            repeats = fixed.reviews,
            firstReview = firstReview,
            firstReviewSrsDate = firstReview?.toSrsDate(),
            lastReview = fixed.lastReview,
            lastReviewSrsDate = fixed.lastReview?.toSrsDate(),
            expectedReviewDate = fixed.dueDate,
            fixedDeckId = deckId
        )
    }

    override suspend fun getDeckSortConfiguration(): DeckSortConfiguration {
        return DeckSortConfiguration(
            sortByReviewDate = appPreferences.mojiDashboardSortByTime.get()
        )
    }

    override suspend fun getDeckLimit(
        configuration: DailyLimitConfiguration,
        newDoneToday: Int,
        dueDoneToday: Int
    ): DeckLimit.EnabledDeckLimit {
        return when {
            configuration.isMojiLimitCombined -> DeckLimit.Combined(
                limit = configuration.mojiCombinedLimit,
                newDone = newDoneToday,
                dueDone = dueDoneToday
            )

            else -> DeckLimit.Separate(
                limitsMap = configuration.mojiSeparatedLimit
            )
        }
    }

    override suspend fun createDeck(
        deckDescriptor: MojiSrsDeckDescriptor,
        deckLimit: DeckLimit,
        currentSrsDate: LocalDate
    ): MojiSrsDeck {
        return MojiSrsDeck(
            id = deckDescriptor.id,
            title = deckDescriptor.title,
            position = deckDescriptor.position,
            lastReview = deckDescriptor.lastReview,
            items = deckDescriptor.items,
            progressMap = deckDescriptor.itemsData.mapValues { (practiceType, deckData) ->
                deckData.toProgress(deckLimit, practiceType, currentSrsDate)
            }
        )
    }

}
