import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.sql.SQLException
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import ua.syt0r.kanji.core.srs.MojiPracticeType
import ua.syt0r.kanji.core.user_data.database.FIXED_REVIEW_GRADE
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import ua.syt0r.kanji.core.user_data.database.UserDataDatabaseContract
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightReviewHistoryRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class FixedWritingReviewRepositoryTest {
    private val date = LocalDate(2028, 2, 28)
    private val review = ReviewHistoryItem(
        key = "日", practiceType = MojiPracticeType.Writing.srsPracticeType.value,
        timestamp = Instant.fromEpochMilliseconds(2000), duration = 3.seconds,
        grade = FIXED_REVIEW_GRADE, mistakes = 2, deckId = 1
    )

    @Test
    fun inheritedIntervalsUseNoOverrideRecordAndKeepTheirScheduledDate() = withDatabase { manager, driver ->
        val repository = initializeDecks(manager)
        repository.recordFixedReview(review, 2, date)
        val reopened = MojiDeckSchedulingRepository(manager)
        val inherited = reopened.getFixedCards(1).getValue("日")
        assertNull(inherited.overrideDays)
        assertEquals(LocalDate(2028, 3, 1), inherited.dueDate)
        assertEquals(review.timestamp, inherited.firstReview)
        assertEquals(review.timestamp, inherited.lastReview)
        assertEquals(1, inherited.reviews)
        assertEquals(mapOf(1L to review.timestamp), reopened.getLastFixedReviewsByDeck())
        assertEquals(0, driver.overrideCount())
        assertNull(reopened.getFixedCard(2, "日"))

        repository.setFixedDays(1, "日", 9999)
        repository.setFixedDays(2, "日", 0)
        assertEquals(2, driver.overrideCount())
        repository.setDefaultDays(1, 9999)
        repository.setDefaultDays(1, 3)
        val updated = reopened.getFixedCard(1, "日")!!
        assertNull(updated.overrideDays)
        assertEquals(inherited.dueDate, updated.dueDate)
        assertEquals(0, reopened.getFixedCard(2, "日")!!.overrideDays)
        repository.setFixedDays(2, "日", 2)
        assertNull(reopened.getFixedCard(2, "日"))
        assertEquals(0, driver.overrideCount())
        assertFailsWith<IllegalArgumentException> { repository.setFixedDays(1, "日", -1) }
        assertFailsWith<IllegalArgumentException> { repository.setFixedDays(1, "日", 10000) }
    }

    @Test
    fun undoRestoresThePreviousDueDateAndKeepsIndependentEditsAndSrsHistory() = withDatabase { manager, driver ->
        val repository = initializeDecks(manager)
        val history = SqlDelightReviewHistoryRepository(manager)
        driver.execute(null, "INSERT INTO fsrs_card VALUES ('日',0,1,2,3,1,4,100,5)", 0)
        val original = manager.readTransaction { getFsrsCard("日", 0).executeAsOne() }
        val srsReview = review.copy(grade = 3)
        history.addReview(srsReview)

        val first = repository.recordFixedReview(review, 0, date)
        assertEquals(date, repository.getFixedCard(1, "日")!!.dueDate)
        val next = repository.recordFixedReview(review, 2, date)
        assertEquals(3, next.totalReviews)
        assertEquals(3, history.getTotalReviewsCount())
        val reviews = history.getReviews(Instant.DISTANT_PAST, Instant.DISTANT_FUTURE)
        assertEquals(3, reviews.distinctBy { it.timestamp }.size)
        assertEquals(2, reviews.count { it.grade == FIXED_REVIEW_GRADE && it.mistakes == 2 })
        val srsStats = history.getReviewHistoryStatsForKeys(listOf("日")).getValue("日")
        assertEquals(review.timestamp, srsStats.practiceTypeToDataMap.getValue(0).lastReview)

        repository.setFixedDays(1, "日", 5)
        repository.setType(1, MojiDeckSchedulingType.Srs)
        assertEquals(original, manager.readTransaction { getFsrsCard("日", 0).executeAsOne() })
        repository.setType(1, MojiDeckSchedulingType.Fixed)
        assertFalse(repository.undoFixedReview(first))
        assertTrue(repository.undoFixedReview(next))
        assertEquals(date, repository.getFixedCard(1, "日")!!.dueDate)
        assertTrue(repository.undoFixedReview(first))
        val card = repository.getFixedCard(1, "日")!!
        assertNull(card.dueDate)
        assertEquals(5, card.overrideDays)
        assertEquals(listOf(srsReview), history.getReviews(Instant.DISTANT_PAST, Instant.DISTANT_FUTURE))
    }

    @Test
    fun failedReviewRollsBackTheOverrideAndLeavesNewSrsProgressUnstarted() = withDatabase { manager, driver ->
        val repository = initializeDecks(manager)
        driver.execute(null, """
            CREATE TRIGGER reject_fixed_review BEFORE INSERT ON fixed_writing_review
            BEGIN SELECT RAISE(ABORT, 'Rejected review'); END
        """.trimIndent(), 0)
        assertFailsWith<SQLException> { repository.recordFixedReview(review, 30, date) }
        assertNull(repository.getFixedCard(1, "日"))
        assertEquals(0, driver.overrideCount())
        repository.setType(1, MojiDeckSchedulingType.Srs)
        assertNull(manager.readTransaction { getFsrsCard("日", 0).executeAsOneOrNull() })
    }

    @Test
    fun removingMembershipDuringReviewCannotRecreateAnOverride() = withDatabase { manager, driver ->
        val repository = initializeDecks(manager)
        repository.setFixedDays(1, "日", 5)
        manager.writeTransaction { deleteMojiDeckEntry(1, "日") }
        repository.setFixedDays(1, "日", 7)
        val completed = repository.recordFixedReview(review, 7, date)
        assertEquals(1, completed.totalReviews)
        assertNull(repository.getFixedCard(1, "日"))
        assertEquals(0, driver.overrideCount())
        assertTrue(repository.undoFixedReview(completed))
    }

    private suspend fun initializeDecks(manager: UserDataDatabaseContract.Manager): MojiDeckSchedulingRepository {
        val repository = MojiDeckSchedulingRepository(manager)
        listOf(1L, 2L).forEach { id ->
            manager.writeTransaction {
                insertMojiDeck("Deck $id")
                insertOrIgnoreMojiDeckEntry("日", id)
            }
            repository.setType(id, MojiDeckSchedulingType.Fixed)
            repository.setDefaultDays(id, 2)
        }
        return repository
    }

    private fun JdbcSqliteDriver.overrideCount() =
        executeQuery(null, "SELECT COUNT(*) FROM letter_deck_days_override", { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0)!!.toInt())
        }, 0).value
}
