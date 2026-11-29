package ua.syt0r.kanji.core.user_data.database.sqldelight

import ua.syt0r.kanji.core.srs.MojiPracticeType
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import ua.syt0r.kanji.core.userdata.db.UserDataQueries

internal fun UserDataQueries.consecutiveFlawlessReviews(character: String): Long =
    getKanjiFlawlessCount(character).executeAsOneOrNull() ?: 0L

// Called in the same transaction that records a review. Null leaves other practice types alone.
internal fun UserDataQueries.recordFlawlessResult(item: ReviewHistoryItem, flawless: Boolean?): Long? {
    if (flawless == null) return null
    require(item.practiceType == MojiPracticeType.Writing.srsPracticeType.value)
    val previous = consecutiveFlawlessReviews(item.key)
    if (flawless) setKanjiFlawlessCount(item.key, previous + 1)
    else clearKanjiFlawlessCount(item.key)
    return previous
}

internal fun UserDataQueries.undoFlawlessResult(character: String, previous: Long?, totalReviews: Int): Boolean {
    if (previous == null) return true
    // A review in another deck or scheduling mode may have updated the same kanji since this review.
    val writing = MojiPracticeType.Writing.srsPracticeType.value
    if (getTotalReviewsCountOfType(character, writing).executeAsOne() != totalReviews.toLong()) return false
    if (previous == 0L) clearKanjiFlawlessCount(character)
    else setKanjiFlawlessCount(character, previous)
    return true
}
