package ua.syt0r.kanji.core.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

interface TimeUtils {
    fun getCurrentDate(): LocalDate
    fun getCurrentTime(): LocalDateTime
    fun now(): Instant
}

fun Instant.toStudyDate(resetTime: LocalTime, timeZone: TimeZone = TimeZone.currentSystemDefault()): LocalDate {
    val date = toLocalDateTime(timeZone).date
    val reset = LocalDateTime(date, resetTime).toInstant(timeZone)
    return if (this < reset) date.minus(1, DateTimeUnit.DAY) else date
}
