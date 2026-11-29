package ua.syt0r.kanji.core.user_data.database

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import ua.syt0r.kanji.core.srs.MojiPracticeType
import ua.syt0r.kanji.core.user_data.database.sqldelight.availableReviewTimestamp
import ua.syt0r.kanji.core.user_data.database.sqldelight.consecutiveFlawlessReviews
import ua.syt0r.kanji.core.user_data.database.sqldelight.recordFlawlessResult
import ua.syt0r.kanji.core.user_data.database.sqldelight.undoFlawlessResult
import ua.syt0r.kanji.core.userdata.db.Deck_fixed_card
import ua.syt0r.kanji.core.userdata.db.Fixed_writing_review
import ua.syt0r.kanji.core.userdata.db.UserDataQueries

enum class MojiDeckSchedulingType(internal val storageValue: String) {
    Srs("SRS"),
    Fixed("Fixed"),
}

data class MojiDeckSchedulingSettings(
    val type: MojiDeckSchedulingType,
    val defaultDays: Int,
)

data class FixedMojiCard(
    val overrideDays: Int?,
    val firstReview: Instant?,
    val lastReview: Instant?,
    val dueDate: LocalDate?,
    val reviews: Int,
)

// SRS grades are 1–4. A fixed-day drawing does not receive a grade.
const val FIXED_REVIEW_GRADE = -1

class FixedReviewUndoToken internal constructor(
    internal val review: Fixed_writing_review,
    val totalReviews: Int,
    internal val previousFlawlessCount: Long? = null,
)

class MojiDeckSchedulingRepository(databaseManager: UserDataDatabaseContract.Manager) :
    ObservableUserDataRepository(databaseManager) {

    suspend fun getSettings(deckId: Long): MojiDeckSchedulingSettings? =
        readTransaction {
            getMojiDeckSchedulingSettings(deckId) { type, days ->
                MojiDeckSchedulingSettings(
                    type = MojiDeckSchedulingType.entries.first { it.storageValue == type },
                    defaultDays = days.toInt(),
                )
            }.executeAsOneOrNull()
        }

    suspend fun setType(deckId: Long, type: MojiDeckSchedulingType) =
        writeTransaction {
            initializeMojiDeckSchedulingSettings(deckId)
            setMojiDeckSchedulingType(schedulingType = type.storageValue, deckId = deckId)
        }

    suspend fun setDefaultDays(deckId: Long, days: Int) {
        require(days in 0..MAX_DEFAULT_DAYS)
        writeTransaction {
            initializeMojiDeckSchedulingSettings(deckId)
            setMojiDeckDefaultSchedulingDays(days = days.toLong(), deckId = deckId)
            deleteOverridesMatchingDefault(deckId, days.toLong())
        }
    }

    suspend fun getFixedCards(deckId: Long): Map<String, FixedMojiCard> = readTransaction {
        getDeckFixedCards(deckId).executeAsList().associate { it.character to it.toCard() }
    }

    suspend fun getFixedCard(deckId: Long, character: String): FixedMojiCard? = readTransaction {
        getDeckFixedCard(deckId, character).executeAsOneOrNull()?.toCard()
    }

    suspend fun getConsecutiveFlawlessReviews(character: String): Long = readTransaction {
        consecutiveFlawlessReviews(character)
    }

    suspend fun getLastFixedReviewsByDeck(): Map<Long, Instant> = readTransaction {
        latestFixedReviewByDeck().executeAsList().associate {
            it.deck_id to Instant.fromEpochMilliseconds(checkNotNull(it.last_review))
        }
    }

    suspend fun setFixedDays(deckId: Long, character: String, days: Int) = writeTransaction {
        storeDays(deckId, character, days)
    }

    suspend fun recordFixedReview(
        item: ReviewHistoryItem,
        days: Int,
        reviewDate: LocalDate,
        flawless: Boolean? = null,
    ): FixedReviewUndoToken = writeTransaction {
        require(item.practiceType == MojiPracticeType.Writing.srsPracticeType.value)
        require(item.grade == FIXED_REVIEW_GRADE)
        storeDays(item.deckId, item.key, days)
        insertFixedReview(
            deckId = item.deckId,
            character = item.key,
            timestamp = availableReviewTimestamp(item),
            duration = item.duration.inWholeMilliseconds,
            mistakes = item.mistakes.toLong(),
            dueDay = reviewDate.plus(days, DateTimeUnit.DAY).toEpochDays().toLong(),
        )
        FixedReviewUndoToken(
            review = lastFixedReview(item.deckId, item.key).executeAsOne(),
            previousFlawlessCount = recordFlawlessResult(item, flawless),
            totalReviews = getTotalReviewsCountOfType(item.key, item.practiceType).executeAsOne().toInt()
        )
    }

    suspend fun undoFixedReview(token: FixedReviewUndoToken): Boolean = writeTransaction {
        val review = token.review
        val latest = lastFixedReview(review.deck_id, review.character).executeAsOneOrNull()
        if (latest != review) return@writeTransaction false
        if (!undoFlawlessResult(review.character, token.previousFlawlessCount, token.totalReviews)) {
            return@writeTransaction false
        }
        // Removing the latest review exposes its predecessor's due date and preserves interval edits.
        deleteFixedReview(review.id)
        true
    }

    private fun UserDataQueries.storeDays(deckId: Long, character: String, days: Int) {
        require(days in 0..MAX_DEFAULT_DAYS)
        // Kanji Info can remove a deck membership while its review screen is open.
        val defaultDays = getFixedCardDeckDefault(deckId, character).executeAsOneOrNull() ?: return
        if (days.toLong() == defaultDays) {
            deleteFixedDaysOverride(deckId, character)
        } else {
            putFixedDaysOverride(deckId, character, days.toLong())
        }
    }

    private fun Deck_fixed_card.toCard() = FixedMojiCard(
        overrideDays = override_days?.toInt(),
        firstReview = first_review?.let(Instant::fromEpochMilliseconds),
        lastReview = last_review?.let(Instant::fromEpochMilliseconds),
        dueDate = due_day?.let { LocalDate.fromEpochDays(it.toInt()) },
        reviews = reviews.toInt(),
    )

    companion object {
        const val MAX_DEFAULT_DAYS = 9999
    }
}
