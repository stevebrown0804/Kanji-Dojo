import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import ua.syt0r.kanji.core.srs.DefaultDailyLimitManager
import ua.syt0r.kanji.core.srs.DefaultMojiSrsManager
import ua.syt0r.kanji.core.srs.DefaultSrsCardRepository
import ua.syt0r.kanji.core.srs.DefaultSrsScheduler
import ua.syt0r.kanji.core.srs.MojiPracticeType
import ua.syt0r.kanji.core.srs.MojiSrsDecksData
import ua.syt0r.kanji.core.srs.SrsItemStatus
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsScheduler
import ua.syt0r.kanji.core.srs.fsrs.Fsrs5
import ua.syt0r.kanji.core.time.DefaultTimeUtils
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.time.toStudyDate
import ua.syt0r.kanji.core.user_data.database.FIXED_REVIEW_GRADE
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightFsrsCardRepository
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightMojiPracticeRepository
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.preferences.DataStorePreferencesManager
import ua.syt0r.kanji.core.user_data.preferences.DefaultUserPreferencesMigrationManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

class FixedWritingScheduleTest {

    @Test
    fun switchingAnExistingDeckPreservesDueDatesUntilItsFirstFixedReview() = withDatabase { db, _ ->
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val now = LocalDateTime(2026, 11, 28, 12, 0).toInstant(TimeZone.currentSystemDefault())
        val clock = object : TimeUtils by DefaultTimeUtils { override fun now() = now }
        val dataStore = InMemoryPreferencesDataStore()
        val preferences = DataStorePreferencesManager(
            dataStore, clock, DefaultUserPreferencesMigrationManager(dataStore), scope
        ).appPreferences
        val practice = SqlDelightMojiPracticeRepository(db)
        val scheduling = MojiDeckSchedulingRepository(db)
        val cards = DefaultSrsCardRepository(SqlDelightFsrsCardRepository(db))
        val scheduler = DefaultSrsScheduler(DefaultFsrsScheduler(Fsrs5()))
        val writing = MojiPracticeType.Writing
        val due = "日"
        val future = "月"
        val unseen = "木"
        // Opening the dashboard after each action also checks decks already set to fixed on startup.
        suspend fun openDashboard(): MojiSrsDecksData {
            val dashboardScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                return DefaultMojiSrsManager(
                    practice, scheduling, cards, DefaultDailyLimitManager(preferences), clock,
                    preferences, SqlDelightReviewHistoryRepository(db), dashboardScope
                ).getDecks()
            } finally {
                dashboardScope.cancel()
            }
        }
        try {
            practice.createDeck("Test", listOf(due, future, unseen))
            practice.createDeck("Shared", listOf(due, future))
            val deck = practice.getDecks().single { it.name == "Test" }.id
            val other = practice.getDecks().single { it.name == "Shared" }.id
            val history = ReviewHistoryItem(due, writing.srsPracticeType.value, now, 1.seconds, 0, 0, deck)
            val earlier = now - 2.days
            val earlierGrade = scheduler.answers(scheduler.newCard(), earlier).again
            cards.recordReview(
                writing.toSrsKey(due), earlierGrade.card, history.copy(timestamp = earlier, grade = earlierGrade.grade)
            )
            val todayGrade = scheduler.answers(scheduler.newCard(), now).easy
            cards.recordReview(
                writing.toSrsKey(future), todayGrade.card, history.copy(key = future, grade = todayGrade.grade)
            )

            val before = openDashboard().decks.single { it.id == deck }.progressMap.getValue(writing)
            scheduling.setType(deck, MojiDeckSchedulingType.Fixed)
            scheduling.setFixedDays(deck, due, 7)
            val switched = openDashboard()
            val inherited = switched.decks.single { it.id == deck }.progressMap.getValue(writing)
            assertEquals(listOf(due), inherited.due)
            assertEquals(listOf(future), inherited.done)
            assertEquals(listOf(unseen), inherited.new)
            assertEquals(
                before.itemsData.mapValues { it.value.expectedReviewDate },
                inherited.itemsData.mapValues { it.value.expectedReviewDate }
            )
            assertEquals(1, switched.dailyProgress.newReviewed)
            assertEquals(0, switched.dailyProgress.dueReviewed)
            assertEquals(2, switched.dailyProgress.leftoversByPracticeTypeMap.getValue(writing).due)

            val token = scheduling.recordFixedReview(
                history.copy(grade = FIXED_REVIEW_GRADE), 7, LocalDate(2026, 11, 28)
            )
            val after = openDashboard()
            val fixed = after.decks.single { it.id == deck }.progressMap.getValue(writing)
            assertEquals(LocalDate(2026, 12, 5), fixed.itemsData.getValue(due).expectedReviewDate)
            assertEquals(listOf(due), after.decks.single { it.id == other }.progressMap.getValue(writing).due)
            assertEquals(1, after.dailyProgress.newReviewed)
            assertEquals(1, after.dailyProgress.dueReviewed)

            assertTrue(scheduling.undoFixedReview(token))
            assertEquals(7, scheduling.getFixedCard(deck, due)?.overrideDays)
            val undone = openDashboard().decks.single { it.id == deck }.progressMap.getValue(writing)
            assertEquals(before.due, undone.due)
            assertEquals(before.itemsData.getValue(due).expectedReviewDate, undone.itemsData.getValue(due).expectedReviewDate)

            val laterGrade = scheduler.answers(earlierGrade.card, now).easy
            cards.recordReview(writing.toSrsKey(due), laterGrade.card, history.copy(deckId = other, grade = laterGrade.grade))
            val updated = openDashboard().decks.associate { it.id to it.progressMap.getValue(writing).itemsData.getValue(due) }
            assertEquals(SrsItemStatus.Done, updated.getValue(deck).status)
            assertEquals(updated.getValue(other).expectedReviewDate, updated.getValue(deck).expectedReviewDate)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun repeatedHourDoesNotSendAReviewedCardBackToYesterday() {
        val zone = TimeZone.of("America/Denver")
        val reset = LocalTime(1, 30)
        // 01:45 before the autumn clock change, then 01:05 after it.
        val day = LocalDate(2026, 11, 1)
        assertEquals(day, Instant.parse("2026-11-01T07:45:00Z").toStudyDate(reset, zone))
        assertEquals(day, Instant.parse("2026-11-01T08:05:00Z").toStudyDate(reset, zone))
    }

    @Test
    fun dashboardUsesEachActiveScheduleAndBecomesDueAtTheStudyDayBoundary() = withDatabase { db, _ ->
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val zone = TimeZone.currentSystemDefault()
        val resetTime = LocalTime(4, 0)
        var now = LocalDateTime(2026, 11, 28, 3, 59).toInstant(zone)
        val clock = object : TimeUtils by DefaultTimeUtils { override fun now() = now }
        val dataStore = InMemoryPreferencesDataStore()
        val preferences = DataStorePreferencesManager(
            dataStore, clock, DefaultUserPreferencesMigrationManager(dataStore), scope
        ).appPreferences
        val practice = SqlDelightMojiPracticeRepository(db)
        val scheduling = MojiDeckSchedulingRepository(db)
        val srsCards = DefaultSrsCardRepository(SqlDelightFsrsCardRepository(db))
        try {
            preferences.dailyResetTime.set(resetTime)
            val moji = "日"
            val key = MojiPracticeType.Writing.toSrsKey(moji)
            suspend fun newDeck(name: String): Long {
                practice.createDeck(name, listOf(moji))
                return practice.getDecks().single { it.name == name }.id
            }
            val first = newDeck("One day")
            val second = newDeck("Today")
            val shared = newDeck("SRS")
            val history = ReviewHistoryItem(moji, key.practiceType, now, 1.seconds, FIXED_REVIEW_GRADE, 0, first)
            val today = now.toStudyDate(resetTime)
            assertEquals(LocalDate(2026, 11, 27), today)
            scheduling.setType(first, MojiDeckSchedulingType.Fixed)
            scheduling.setType(second, MojiDeckSchedulingType.Fixed)
            scheduling.recordFixedReview(history, 1, today)
            scheduling.recordFixedReview(history.copy(deckId = second), 0, today)

            val scheduler = DefaultSrsScheduler(DefaultFsrsScheduler(Fsrs5()))
            val grade = scheduler.answers(scheduler.newCard(), now).easy
            srsCards.recordReview(key, grade.card, history.copy(grade = grade.grade, deckId = shared))
            val manager = DefaultMojiSrsManager(
                practice, scheduling, srsCards, DefaultDailyLimitManager(preferences), clock,
                preferences, SqlDelightReviewHistoryRepository(db), scope
            )
            suspend fun writing(deckId: Long) =
                manager.getDeck(deckId).progressMap.getValue(MojiPracticeType.Writing).itemsData.getValue(moji)

            assertEquals(SrsItemStatus.Done, writing(first).status)
            assertEquals(LocalDate(2026, 11, 28), writing(first).expectedReviewDate)
            assertEquals(SrsItemStatus.Review, writing(second).status)
            val sharedSchedule = writing(shared)
            assertEquals(grade.card, sharedSchedule.card)
            assertEquals(3, manager.getDecks().dailyProgress.newReviewed)
            assertNull(manager.getDeck(first).progressMap.getValue(MojiPracticeType.Reading).itemsData.getValue(moji).lastReview)

            now = LocalDateTime(2026, 11, 28, 4, 0).toInstant(zone)
            assertEquals(SrsItemStatus.Review, writing(first).status)
            assertEquals(2, manager.getDecks().dailyProgress.leftoversByPracticeTypeMap.getValue(MojiPracticeType.Writing).due)

            val updated = scope.async(start = CoroutineStart.UNDISPATCHED) { manager.dataChangeFlow.first() }
            scheduling.setType(first, MojiDeckSchedulingType.Srs)
            withTimeout(5.seconds) { updated.await() }
            assertEquals(writing(shared), writing(first))
            assertEquals(grade.card, writing(first).card)
        } finally {
            scope.cancel()
        }
    }
}
