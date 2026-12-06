package ua.syt0r.kanji.core.user_data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.update
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.app_data.data.VocabReading
import ua.syt0r.kanji.core.user_data.database.UserDataDatabaseContract

interface UserVocabulary {
    fun observe(): Flow<List<JapaneseWord>>
    suspend fun find(entryId: Long): JapaneseWord?
    suspend fun add(writtenForm: String?, kanaReading: String, meaning: String)
}

internal class SqlDelightUserVocabulary(
    private val databaseManager: UserDataDatabaseContract.Manager
) : UserVocabulary {

    private val savedVersion = MutableStateFlow(0L)

    override fun observe(): Flow<List<JapaneseWord>> = combine(
        databaseManager.databaseChangeEvents.onSubscription { emit(Unit) },
        savedVersion
    ) { _, _ ->
        databaseManager.readTransaction { listUserVocabulary(::toJapaneseWord).executeAsList() }
    }.distinctUntilChanged()

    override suspend fun find(entryId: Long): JapaneseWord? {
        if (entryId >= 0 || entryId == Long.MIN_VALUE) return null
        return databaseManager.readTransaction {
            findUserVocabulary(-entryId, ::toJapaneseWord).executeAsOneOrNull()
        }
    }

    override suspend fun add(writtenForm: String?, kanaReading: String, meaning: String) {
        val trimmedWrittenForm = writtenForm?.trim()?.ifEmpty { null }
        val trimmedReading = kanaReading.trim()
        val trimmedMeaning = meaning.trim()
        require(trimmedReading.isNotEmpty())
        require(trimmedMeaning.isNotEmpty())

        databaseManager.writeTransaction {
            insertUserVocabulary(trimmedWrittenForm, trimmedReading, trimmedMeaning)
        }
        savedVersion.update { it + 1 }
    }

    private fun toJapaneseWord(
        id: Long,
        writtenForm: String?,
        kanaReading: String,
        meaning: String
    ): JapaneseWord = JapaneseWord(
        id = -id, // Bundled vocabulary uses positive IDs.
        reading = VocabReading(kanjiReading = writtenForm, kanaReading = kanaReading, furigana = null),
        glossary = listOf(meaning),
        partOfSpeechList = emptyList()
    )
}
