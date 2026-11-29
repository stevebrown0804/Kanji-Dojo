import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime
import ua.syt0r.kanji.core.analytics.PrintAnalyticsManager
import ua.syt0r.kanji.core.srs.DefaultSrsCardRepository
import ua.syt0r.kanji.core.srs.DefaultSrsScheduler
import ua.syt0r.kanji.core.srs.MojiPracticeType
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsScheduler
import ua.syt0r.kanji.core.srs.fsrs.Fsrs5
import ua.syt0r.kanji.core.stroke_evaluator.DefaultKanjiStrokeEvaluator
import ua.syt0r.kanji.core.time.DefaultTimeUtils
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.core.user_data.database.UserDataDatabaseContract
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightFsrsCardRepository
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.preferences.DataStorePreferencesManager
import ua.syt0r.kanji.core.user_data.preferences.DefaultUserPreferencesMigrationManager
import ua.syt0r.kanji.core.user_data.preferences.PreferencesNewCardsOrder
import ua.syt0r.kanji.presentation.common.Paginateable
import ua.syt0r.kanji.presentation.common.ScreenMojiPracticeType
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.PracticeQueueProgress
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.DefaultMojiPracticeQueue
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.FixedReviewDays
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeExampleWord
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeItemData
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeLayoutConfiguration
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeQueueItemDescriptor
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeQueueState
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.MojiPracticeScreenConfiguration
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.data.WritingPracticeInputMode
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.use_case.DefaultGetMojiPracticeConfigurationUseCase
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.use_case.DefaultGetMojiPracticeQueueDataUseCase
import ua.syt0r.kanji.presentation.screen.main.screen.practice_moji.use_case.GetMojiPracticeQueueItemDataUseCase
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

class PracticeQueueUndoTest {

    @Test
    fun multipleUndosRestoreCardOrderAndAllCounters() = withQueue("休", "木") { queue, history ->
        val first = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertFalse(first.canUndo)
        val firstAnswers = assertNotNull(first.answers)
        assertEquals(0L, firstAnswers.again.srsAnswer.card.interval.inWholeDays)

        queue.submitAnswer(firstAnswers.again)
        val afterRepeat = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertEquals("木", afterRepeat.descriptor.character)
        assertEquals(PracticeQueueProgress(pending = 1, repeats = 1, completed = 0), afterRepeat.progress)
        assertTrue(afterRepeat.canUndo)

        queue.submitAnswer(assertNotNull(afterRepeat.answers).easy)
        val afterCompletion = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertEquals("休", afterCompletion.descriptor.character)
        assertEquals(1, afterCompletion.currentItemRepeat)
        assertEquals(PracticeQueueProgress(pending = 0, repeats = 1, completed = 1), afterCompletion.progress)

        assertTrue(queue.undoLastReview())
        val restoredSecond = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertEquals(afterRepeat.descriptor, restoredSecond.descriptor)
        assertEquals(afterRepeat.progress, restoredSecond.progress)
        assertTrue(restoredSecond.canUndo)

        assertTrue(queue.undoLastReview())
        val restoredFirst = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertEquals(first.descriptor, restoredFirst.descriptor)
        assertEquals(first.progress, restoredFirst.progress)
        assertEquals(first.answers, restoredFirst.answers)
        assertEquals(2, restoredFirst.undoCount)
        assertFalse(restoredFirst.canUndo)
        assertFalse(queue.undoLastReview())
        assertEquals(0L, history.getTotalReviewsCount())

        queue.submitAnswer(assertNotNull(restoredFirst.answers).easy)
        val next = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertEquals("木", next.descriptor.character)
        assertEquals(PracticeQueueProgress(pending = 1, repeats = 0, completed = 1), next.progress)
    }

    @Test
    fun undoFromNaturalSummaryRestoresTheCardAndItsPriorSummary() = withQueue("休") { queue, history ->
        val initial = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        val initialAnswers = assertNotNull(initial.answers)
        queue.submitAnswer(initialAnswers.again)
        val repeated = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertEquals(1, repeated.currentItemRepeat)

        queue.submitAnswer(assertNotNull(repeated.answers).easy)
        val finished = assertIs<MojiPracticeQueueState.Summary>(queue.state.value)
        assertTrue(finished.canUndo)
        assertEquals(2, finished.items.single().totalReviews.await())

        assertTrue(queue.undoLastReview())
        val restored = assertIs<MojiPracticeQueueState.Review>(queue.state.value)
        assertEquals(repeated.descriptor, restored.descriptor)
        assertEquals(repeated.currentItemRepeat, restored.currentItemRepeat)
        assertEquals(repeated.progress, restored.progress)
        assertTrue(restored.canUndo)

        queue.immediateFinish()
        val endedEarly = assertIs<MojiPracticeQueueState.Summary>(queue.state.value)
        assertFalse(endedEarly.canUndo)
        assertFalse(queue.undoLastReview())
        assertEquals(1, endedEarly.items.single().totalReviews.await())
        assertEquals(initialAnswers.again.srsAnswer.card.interval, endedEarly.items.single().nextInterval)
        val key = MojiPracticeType.Reading.toSrsKey("休")
        assertEquals(1L, history.getTotalReviewCount(key.itemKey, key.practiceType))
    }

    @Test
    fun zeroDaysInOrderRepeatsAtEndAndUndoKeepsTheEditedInterval() = withDatabase { manager, _ ->
        val settings = MojiDeckSchedulingRepository(manager)
        val characters = listOf("日", "月", "火")
        val id = manager.createFixedDeck("Week", characters, defaultDays = 7)
        withPracticeQueue(manager) { queue, _ ->
            queue.initialize(characters.map { writing(it, id, defaultDays = 7) })
            val initial = assertNotNull(queue.review().fixedDays)
            assertNull(initial.overrideDays)
            assertNull(queue.review().answers)
            queue.setFixedDays(initial, 0)
            assertEquals(0, settings.getFixedCard(id, "日")?.overrideDays)

            queue.submitFixedReview(days = 0, mistakes = 1)
            for (character in listOf("月", "火")) {
                assertEquals(character, queue.review().descriptor.character)
                queue.submitFixedReview(days = 7, mistakes = 0)
                assertNull(settings.getFixedCard(id, character)?.overrideDays)
            }
            val repeated = queue.review()
            assertEquals("日", repeated.descriptor.character)
            assertEquals(0, repeated.fixedDays?.overrideDays)
            assertEquals(PracticeQueueProgress(0, 1, 2), repeated.progress)

            queue.submitFixedReview(days = 9999, mistakes = 0)
            val summary = assertIs<MojiPracticeQueueState.Summary>(queue.state.value)
            assertEquals(9999.days, summary.items.single { it.moji == "日" }.nextInterval)
            assertTrue(queue.undoLastReview())
            assertEquals(9999, queue.review().fixedDays?.overrideDays)
            val restored = assertNotNull(settings.getFixedCard(id, "日"))
            assertEquals(1, restored.reviews)
            assertEquals(9999, restored.overrideDays)

            queue.submitFixedReview(days = 7, mistakes = 0)
            assertNull(settings.getFixedCard(id, "日")?.overrideDays)
            assertNull(manager.readTransaction { getFsrsCard("日", 0).executeAsOneOrNull() })
        }
    }

    @Test
    fun mixedDecksKeepIndependentSummariesAndSrsProgressForTheSameCharacter() = withDatabase { manager, _ ->
        val first = manager.createFixedDeck("First", listOf("日"), 3)
        val second = manager.createFixedDeck("Second", listOf("日"), 5)
        val srsDeck = manager.writeTransaction {
            insertMojiDeck("SRS")
            getLastInsertRowId().executeAsOne().also { insertOrIgnoreMojiDeckEntry("日", it) }
        }
        val scheduling = MojiDeckSchedulingRepository(manager)
        suspend fun streak() = scheduling.getConsecutiveFlawlessReviews("日")
        withPracticeQueue(manager) { queue, _ ->
            queue.initialize(listOf(writing("日", srsDeck), writing("日", first, 3), writing("日", second, 5)))
            assertEquals(0L, streak())
            queue.submitAnswer(assertNotNull(queue.review().answers).easy.copy(mistakes = 1, flawless = true))
            assertEquals(1L, streak())
            val savedSrs = manager.readTransaction { getFsrsCard("日", 0).executeAsOne() }
            queue.submitFixedReview(days = 3, mistakes = 0, flawless = true)
            assertEquals(2L, streak())
            assertEquals(2, queue.review().progress.completed)
            queue.submitFixedReview(days = 5, mistakes = 0, flawless = false)
            assertEquals(0L, streak())
            val summary = assertIs<MojiPracticeQueueState.Summary>(queue.state.value)
            assertEquals(3, summary.items.size)
            assertEquals(listOf(3.days, 5.days), summary.items.takeLast(2).map { it.nextInterval })
            assertEquals(savedSrs, manager.readTransaction { getFsrsCard("日", 0).executeAsOne() })
            assertTrue(queue.undoLastReview())
            assertEquals(second, queue.review().descriptor.deckId)
            assertEquals(2L, streak())
            assertTrue(queue.undoLastReview())
            assertEquals(first, queue.review().descriptor.deckId)
            assertEquals(1L, streak())
            assertTrue(queue.undoLastReview())
            assertEquals(srsDeck, queue.review().descriptor.deckId)
            assertEquals(0L, streak())
            assertNull(manager.readTransaction { getFsrsCard("日", 0).executeAsOneOrNull() })
        }
    }

    @Test
    fun shuffledZeroDaysGivesAnotherPendingCardATurn() = withDatabase { manager, _ ->
        val characters = listOf("日", "月", "火")
        val id = manager.createFixedDeck("Shuffle", characters, defaultDays = 0)
        withPracticeQueue(manager) { queue, _ ->
            queue.initialize(characters.map { writing(it, id, defaultDays = 0).copy(shuffle = true) })
            queue.submitFixedReview(days = 0, mistakes = 0)
            assertEquals("月", queue.review().descriptor.character)
            val remaining = buildList {
                repeat(characters.size) {
                    add(queue.review().descriptor.character)
                    queue.submitFixedReview(days = 1, mistakes = 0)
                }
            }
            assertEquals(characters.toSet(), remaining.toSet())
            assertIs<MojiPracticeQueueState.Summary>(queue.state.value)
        }
    }

    @Test
    fun failedFixedSaveKeepsTheCurrentDrawingAndCanBeRetried() = withDatabase { manager, driver ->
        val id = manager.createFixedDeck("Retry", listOf("日"), defaultDays = 7)
        driver.execute(null, """
            CREATE TRIGGER reject_test_interval BEFORE INSERT ON fixed_writing_review
            WHEN EXISTS (SELECT 1 FROM letter_deck_days_override
                         WHERE deck_id = NEW.deck_id AND character = NEW.character AND days = 8)
            BEGIN SELECT RAISE(ABORT, 'Test interval rejected'); END
        """.trimIndent(), 0)
        withPracticeQueue(manager) { queue, history ->
            queue.initialize(listOf(writing("日", id, defaultDays = 7)))
            val initial = queue.review()
            assertFailsWith<SQLException> { queue.submitFixedReview(days = 8, mistakes = 0) }
            assertTrue(initial === queue.review())
            assertEquals(0L, history.getTotalReviewsCount())
            assertNull(MojiDeckSchedulingRepository(manager).getFixedCard(id, "日"))
            assertFalse(queue.undoLastReview())
            queue.submitFixedReview(days = 7, mistakes = 0)
            assertIs<MojiPracticeQueueState.Summary>(queue.state.value)
            assertEquals(1L, history.getTotalReviewsCount())
            assertTrue(queue.undoLastReview())
            assertEquals(initial.progress, queue.review().progress)
        }
    }

    @Test
    fun anInterveningReviewPreventsUndoFromMovingTheQueue() = withDatabase { manager, _ ->
        val id = manager.createFixedDeck("Intervening review", listOf("日"), defaultDays = 2)
        val card = writing("日", id, defaultDays = 2)
        withPracticeQueue(manager) { firstQueue, _ ->
            firstQueue.initialize(listOf(card))
            firstQueue.submitFixedReview(days = 2, mistakes = 0)
            val originalSummary = assertIs<MojiPracticeQueueState.Summary>(firstQueue.state.value)
            withPracticeQueue(manager) { secondQueue, _ ->
                secondQueue.initialize(listOf(card))
                secondQueue.submitFixedReview(days = 5, mistakes = 0)
                assertFalse(firstQueue.undoLastReview())
                assertTrue(firstQueue.state.value === originalSummary)
                assertTrue(secondQueue.undoLastReview())
            }
            assertTrue(firstQueue.undoLastReview())
            assertFalse(firstQueue.review().canUndo)
            assertEquals(5, firstQueue.review().fixedDays?.overrideDays)
        }
    }

    @Test
    fun writingConfigurationLoadsOverridesAndStudyHintsForTheSelectedMode() = withDatabase { manager, _ ->
        val characters = listOf("日", "月", "火")
        val id = manager.createFixedDeck("Mode switch", characters, defaultDays = 5)
        val settings = MojiDeckSchedulingRepository(manager)
        withPracticeQueue(manager) { queue, _ ->
            queue.initialize(listOf(writing("日", id, 5)))
            queue.submitFixedReview(days = 8, mistakes = 0)
        }
        settings.setType(id, MojiDeckSchedulingType.Srs)
        withPracticeQueue(manager) { queue, _ ->
            queue.initialize(listOf(writing("月", id)))
            queue.submitAnswer(assertNotNull(queue.review().answers).easy)
        }
        settings.setType(id, MojiDeckSchedulingType.Fixed)
        val job = SupervisorJob()
        val scope = CoroutineScope(job)
        try {
            val dataStore = InMemoryPreferencesDataStore()
            val preferences = DataStorePreferencesManager(
                dataStore, DefaultTimeUtils, DefaultUserPreferencesMigrationManager(dataStore), scope
            ).practicePreferences
            preferences.newCardsOrder.set(PreferencesNewCardsOrder.First)
            preferences.shuffle.set(false)
            val configure = DefaultGetMojiPracticeConfigurationUseCase(
                preferences, DefaultSrsCardRepository(SqlDelightFsrsCardRepository(manager)), settings
            )
            val createQueueItems = DefaultGetMojiPracticeQueueDataUseCase(preferences, scope)
            val screen = MojiPracticeScreenConfiguration(
                ScreenMojiPracticeType.Writing, characters.map { MojiPracticeScreenConfiguration.Card(it, id) }
            )
            suspend fun items() = createQueueItems(configure(screen))
                .filterIsInstance<MojiPracticeQueueItemDescriptor.Writing>().associateBy { it.character }
            val inherited = items().getValue("月")
            assertFalse(inherited.shouldStudy)
            assertEquals(FixedReviewDays(id, "月", 5, null), inherited.fixedDays)

            settings.setFixedDays(id, "月", 9)
            settings.setFixedDays(id, "火", 1)
            val fixed = items()
            assertEquals(listOf("火", "日", "月"), fixed.keys.toList())
            assertEquals(FixedReviewDays(id, "日", 5, 8), fixed.getValue("日").fixedDays)
            assertFalse(fixed.getValue("日").shouldStudy)
            assertEquals(FixedReviewDays(id, "月", 5, 9), fixed.getValue("月").fixedDays)
            assertFalse(fixed.getValue("月").shouldStudy)
            assertTrue(fixed.getValue("火").shouldStudy)

            settings.setType(id, MojiDeckSchedulingType.Srs)
            val srs = items()
            assertTrue(srs.values.all { it.fixedDays == null })
            assertEquals(listOf("日", "火", "月"), srs.keys.toList())
            assertTrue(srs.getValue("日").shouldStudy)
            assertFalse(srs.getValue("月").shouldStudy)
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun DefaultMojiPracticeQueue.review() = assertIs<MojiPracticeQueueState.Review>(state.value)

    private suspend fun UserDataDatabaseContract.Manager.createFixedDeck(
        title: String, characters: List<String>, defaultDays: Int
    ): Long {
        val id = writeTransaction {
            insertMojiDeck(title)
            getLastInsertRowId().executeAsOne().also { deckId ->
                characters.forEach { insertOrIgnoreMojiDeckEntry(it, deckId) }
            }
        }
        val settings = MojiDeckSchedulingRepository(this)
        settings.setType(id, MojiDeckSchedulingType.Fixed)
        settings.setDefaultDays(id, defaultDays)
        return id
    }

    private fun writing(character: String, deckId: Long, defaultDays: Int? = null) =
        MojiPracticeQueueItemDescriptor.Writing(
            character = character, deckId = deckId, romajiReading = false,
            layoutConfiguration = MojiPracticeLayoutConfiguration.WritingLayoutConfiguration(
                noTranslationsLayout = false, radicalsHighlight = mutableStateOf(false),
                kanaAutoPlay = mutableStateOf(false), leftHandedMode = false
            ),
            inputMode = WritingPracticeInputMode.Stroke, evaluator = DefaultKanjiStrokeEvaluator(),
            shouldStudy = false, fixedDays = defaultDays?.let { FixedReviewDays(deckId, character, it, null) }
        )

    private suspend fun withPracticeQueue(
        manager: UserDataDatabaseContract.Manager,
        block: suspend (DefaultMojiPracticeQueue, SqlDelightReviewHistoryRepository) -> Unit
    ) {
        val job = SupervisorJob()
        val scope = CoroutineScope(job)
        val history = SqlDelightReviewHistoryRepository(manager)
        try {
            val queue = DefaultMojiPracticeQueue(
                coroutineScope = scope,
                timeUtils = object : TimeUtils by DefaultTimeUtils {
                    override fun now() = Instant.parse("2026-11-14T00:00:00Z")
                },
                srsCardRepository = DefaultSrsCardRepository(SqlDelightFsrsCardRepository(manager)),
                reviewHistoryRepository = history,
                srsScheduler = DefaultSrsScheduler(DefaultFsrsScheduler(Fsrs5())),
                getQueueItemDataUseCase = TestItemData,
                schedulingRepository = MojiDeckSchedulingRepository(manager),
                dailyResetTime = { LocalTime(4, 0) },
                analyticsManager = PrintAnalyticsManager()
            )
            block(queue, history)
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun withQueue(
        vararg characters: String,
        block: suspend (DefaultMojiPracticeQueue, SqlDelightReviewHistoryRepository) -> Unit
    ) = withDatabase { manager, _ ->
        withPracticeQueue(manager) { queue, history ->
            val layout = MojiPracticeLayoutConfiguration.ReadingLayoutConfiguration(
                kanaAutoPlay = mutableStateOf(false)
            )
            queue.initialize(characters.map { character ->
                MojiPracticeQueueItemDescriptor.Reading(
                    character = character,
                    deckId = 1,
                    romajiReading = false,
                    layoutConfiguration = layout
                )
            })
            block(queue, history)
        }
    }

    private object TestItemData : GetMojiPracticeQueueItemDataUseCase {
        private val examples = object : Paginateable<MojiPracticeExampleWord> {
            override val total = 0
            override val list = MutableStateFlow(emptyList<MojiPracticeExampleWord>())
            override val canLoadMore = MutableStateFlow(false)
            override fun loadMore() = Unit
        }

        override suspend fun invoke(
            descriptor: MojiPracticeQueueItemDescriptor,
            coroutineScope: CoroutineScope
        ): MojiPracticeItemData = when (descriptor) {
            is MojiPracticeQueueItemDescriptor.Writing -> MojiPracticeItemData.KanjiWritingData(
                descriptor.character, emptyList(), examples, emptyList(), emptyList(), emptyList(), emptyList(), null
            )
            is MojiPracticeQueueItemDescriptor.Reading -> MojiPracticeItemData.KanjiReadingData(
                descriptor.character, examples, emptyList(), emptyList(), emptyList(), emptyList(), null
            )
        }
    }
}
