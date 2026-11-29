package ua.syt0r.kanji.presentation.screen.main.screen.practice_moji

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.datetime.LocalTime
import ua.syt0r.kanji.core.analytics.AnalyticsManager
import ua.syt0r.kanji.core.srs.MojiPracticeType
import ua.syt0r.kanji.core.srs.ReviewScheduleKey
import ua.syt0r.kanji.core.srs.SrsCardRepository
import ua.syt0r.kanji.core.srs.SrsScheduler
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.time.toStudyDate
import ua.syt0r.kanji.core.user_data.database.FIXED_REVIEW_GRADE
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryRepository
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.BasePracticeQueue
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.PracticeQueue
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.FixedReviewDays
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeItemData
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeQueueItem
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeQueueItemDescriptor
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeQueueState
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeSummaryItem
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.use_case.GetMojiPracticeQueueItemDataUseCase
import kotlin.random.Random
import kotlin.time.Duration.Companion.days

interface MojiPracticeQueue : PracticeQueue<MojiPracticeQueueState, MojiPracticeQueueItemDescriptor> {
    suspend fun setFixedDays(item: FixedReviewDays, days: Int)
    suspend fun submitFixedReview(days: Int, mistakes: Int, flawless: Boolean? = null)
    suspend fun undoLastReview(): Boolean
}
typealias BaseMojiPracticeQueue = BasePracticeQueue<MojiPracticeQueueState, MojiPracticeQueueItemDescriptor, MojiPracticeQueueItem, MojiPracticeSummaryItem>

class DefaultMojiPracticeQueue(
    private val coroutineScope: CoroutineScope,
    timeUtils: TimeUtils,
    srsCardRepository: SrsCardRepository,
    reviewHistoryRepository: ReviewHistoryRepository,
    srsScheduler: SrsScheduler,
    private val getQueueItemDataUseCase: GetMojiPracticeQueueItemDataUseCase,
    private val schedulingRepository: MojiDeckSchedulingRepository,
    private val dailyResetTime: suspend () -> LocalTime,
    analyticsManager: AnalyticsManager
) : BaseMojiPracticeQueue(
    practiceScope = coroutineScope,
    timeUtils = timeUtils,
    srsScheduler = srsScheduler,
    srsCardRepository = srsCardRepository,
    reviewHistoryRepository = reviewHistoryRepository,
    analyticsManager = analyticsManager,
    enableReviewUndo = true
), MojiPracticeQueue {

    private val fixedOverrides = mutableMapOf<ReviewScheduleKey, Int>()

    override suspend fun undoLastReview(): Boolean = undoAnswer()

    override suspend fun setFixedDays(item: FixedReviewDays, days: Int) {
        schedulingRepository.setFixedDays(item.deckId, item.character, days)
        rememberOverride(item, days)
    }

    private fun rememberOverride(item: FixedReviewDays, days: Int) {
        val key = ReviewScheduleKey(MojiPracticeType.Writing.toSrsKey(item.character), item.deckId)
        if (days == item.defaultDays) fixedOverrides.remove(key) else fixedOverrides[key] = days
    }

    override suspend fun prepareReview(item: MojiPracticeQueueItem) {
        super.prepareReview(item)
        val fixed = item.fixedDays ?: return
        val saved = schedulingRepository.getFixedCard(fixed.deckId, fixed.character)
        rememberOverride(fixed, saved?.overrideDays ?: fixed.defaultDays)
    }

    override suspend fun submitFixedReview(days: Int, mistakes: Int, flawless: Boolean?) {
        val item = queue.first()
        val descriptor = item.descriptor as MojiPracticeQueueItemDescriptor.Writing
        val fixedDays = checkNotNull(descriptor.fixedDays)
        val updated = item.copy(
            repeats = item.repeats + 1,
            totalMistakes = item.totalMistakes + mistakes,
            lastFixedInterval = days.days
        )
        val remaining = queue.lastIndex
        val repeatPosition = when {
            days != 0 -> null
            !descriptor.shuffle || remaining == 0 -> remaining
            else -> Random.nextInt(1, remaining + 1)
        }
        val now = timeUtils.now()
        val history = reviewHistoryItem(item, FIXED_REVIEW_GRADE, mistakes, now, reviewDurationAt(now))
        val studyDate = now.toStudyDate(dailyResetTime())
        recordAnswer(item, updated, repeatPosition) {
            val token = schedulingRepository.recordFixedReview(history, days, studyDate, flawless)
            rememberOverride(fixedDays, days)
            RecordedReview(token.totalReviews) { schedulingRepository.undoFixedReview(token) }
        }
    }

    override suspend fun MojiPracticeQueueItemDescriptor.toQueueItem(): MojiPracticeQueueItem {
        val srsCardKey = practiceType.toSrsKey(character)
        val fixed = (this as? MojiPracticeQueueItemDescriptor.Writing)?.fixedDays
        if (fixed?.overrideDays != null) rememberOverride(fixed, fixed.overrideDays)
        return MojiPracticeQueueItem(
            descriptor = this,
            srsCardKey = srsCardKey,
            srsCard = if (fixed == null) srsCardRepository.get(srsCardKey) ?: srsScheduler.newCard() else null,
            deckId = deckId,
            repeats = 0,
            totalMistakes = 0,
            data = coroutineScope.async(
                context = Dispatchers.IO,
                start = CoroutineStart.LAZY
            ) {
                getQueueItemDataUseCase(this@toQueueItem, coroutineScope)
            }
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun createSummaryItem(
        queueItem: MojiPracticeQueueItem,
        totalReviews: Deferred<Int>
    ): MojiPracticeSummaryItem {
        return when (val data = queueItem.data.getCompleted()) {
            is MojiPracticeItemData.WritingData -> {
                MojiPracticeSummaryItem.Writing(
                    moji = queueItem.descriptor.character,
                    nextInterval = queueItem.lastFixedInterval ?: checkNotNull(queueItem.srsCard).interval,
                    totalReviews = totalReviews,
                    strokeCount = data.strokes.size,
                    mistakes = queueItem.totalMistakes,
                )
            }

            is MojiPracticeItemData.ReadingData -> {
                MojiPracticeSummaryItem.Reading(
                    moji = queueItem.descriptor.character,
                    totalReviews = totalReviews,
                    nextInterval = checkNotNull(queueItem.srsCard).interval
                )
            }

            else -> error("Unsupported")
        }
    }

    override fun getLoadingState(): MojiPracticeQueueState {
        return MojiPracticeQueueState.Loading
    }

    override suspend fun getReviewState(item: MojiPracticeQueueItem): MojiPracticeQueueState {
        return MojiPracticeQueueState.Review(
            descriptor = item.descriptor,
            data = item.data.await(),
            currentItemRepeat = item.repeats,
            progress = getProgress(),
            answers = item.srsCard?.let(::getSrsAnswers),
            fixedDays = item.fixedDays?.copy(overrideDays = fixedOverrides[item.scheduleKey]),
            canUndo = canUndo,
            undoCount = undoCount
        )
    }

    override fun getSummaryState(): MojiPracticeQueueState {
        val instant = timeUtils.now()
        return MojiPracticeQueueState.Summary(
            duration = instant - practiceStartInstant,
            items = summaryItems.values.toList(),
            canUndo = canUndo
        )
    }

}
