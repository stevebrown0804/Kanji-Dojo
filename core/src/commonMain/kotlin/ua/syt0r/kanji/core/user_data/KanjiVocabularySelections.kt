package ua.syt0r.kanji.core.user_data

import app.cash.sqldelight.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onSubscription
import ua.syt0r.kanji.core.user_data.database.UserDataDatabaseContract
import ua.syt0r.kanji.core.userdata.db.UserDataQueries

interface KanjiVocabularySelections {
    fun observe(kanji: String): Flow<Set<Long>>
    fun observeAll(): Flow<Set<Long>>
    suspend fun select(kanji: String, entryId: Long)
}

internal class SqlDelightKanjiVocabularySelections(
    private val databaseManager: UserDataDatabaseContract.Manager
) : KanjiVocabularySelections {

    private val selectionChanges = MutableSharedFlow<Unit>()

    override fun observe(kanji: String): Flow<Set<Long>> =
        observeSelections { getKanjiVocabularySelections(kanji) }

    override fun observeAll(): Flow<Set<Long>> =
        observeSelections { getAllKanjiVocabularySelections() }

    private fun observeSelections(query: UserDataQueries.() -> Query<Long>): Flow<Set<Long>> = combine(
        databaseManager.databaseChangeEvents.onSubscription { emit(Unit) },
        selectionChanges.onSubscription { emit(Unit) }
    ) { _, _ ->
        databaseManager.readTransaction { query().executeAsList().toSet() }
    }.distinctUntilChanged()

    override suspend fun select(kanji: String, entryId: Long) {
        databaseManager.writeTransaction { insertKanjiVocabularySelection(kanji, entryId) }
        selectionChanges.emit(Unit)
    }

}
