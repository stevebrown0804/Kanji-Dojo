package ua.syt0r.kanji.core.srs

import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import kotlin.time.Duration

sealed interface PracticeType {
    val srsPracticeType: SrsPracticeType
}

enum class MojiPracticeType(
    override val srsPracticeType: SrsPracticeType
) : PracticeType {

    Writing(SrsPracticeType.MojiWriting),
    Reading(SrsPracticeType.MojiReading);

    fun toSrsKey(moji: String) = SrsCardKey(moji, srsPracticeType.value)

    companion object {
        val srsPracticeTypeValues: List<Long> = values().map { it.srsPracticeType.value }
    }

}

enum class VocabPracticeType(
    override val srsPracticeType: SrsPracticeType
) : PracticeType {

    Flashcard(SrsPracticeType.VocabFlashcard),
    ReadingPicker(SrsPracticeType.VocabReadingPicker),
    Writing(SrsPracticeType.VocabWriting);

    fun toSrsKey(wordId: Long) = SrsCardKey(wordId.toString(), srsPracticeType.value)

    companion object {
        val srsPracticeTypeValues: List<Long> = values().map { it.srsPracticeType.value }
    }

}

data class SrsCardKey(
    val itemKey: String,
    val practiceType: Long
)

/** SRS progress is shared across decks. A fixed schedule belongs to one deck. */
data class ReviewScheduleKey(val cardKey: SrsCardKey, val fixedDeckId: Long? = null)

enum class SrsPracticeType(val value: Long) {

    MojiWriting(0),
    MojiReading(1),

    VocabFlashcard(10),
    VocabReadingPicker(11),
    VocabWriting(12);

}

data class SrsCard(
    val fsrsCard: FsrsCard
) {
    val lastReview: Instant? = fsrsCard.lastReview
    val interval: Duration = fsrsCard.interval
    val expectedReview = lastReview?.plus(interval)
}

enum class SrsItemStatus { New, Done, Review }

data class SrsAnswer(
    val grade: Int,
    val card: SrsCard
)

data class SrsAnswers(
    val again: SrsAnswer,
    val hard: SrsAnswer,
    val good: SrsAnswer,
    val easy: SrsAnswer
)
