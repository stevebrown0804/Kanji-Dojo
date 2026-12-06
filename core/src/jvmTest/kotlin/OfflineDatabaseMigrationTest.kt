import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import ua.syt0r.kanji.core.user_data.SqlDelightKanjiVocabularySelections
import ua.syt0r.kanji.core.user_data.SqlDelightUserVocabulary
import ua.syt0r.kanji.core.user_data.database.KanjiDeckTransferMode
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingSettings
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightMojiPracticeRepository
import ua.syt0r.kanji.core.user_data.db.UserDataDatabase

class OfflineDatabaseMigrationTest {

    @Test
    fun freshDatabaseHasNoTextAnalysisTable() {
        withSqlDatabase { driver, database ->
            assertFalse("text_analysis" in tableNames(driver))
            assertTrue(tableNames(driver).containsAll(studyTables))
            assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
            assertEquals(null, database.userDataQueries.getOnlyAllowSingleDeckPerKanji().executeAsOneOrNull())
            assertTrue("kanji_deck_transfer_settings" in tableNames(driver))
            assertEquals(null, database.userDataQueries.getPreferKanjiDeckCopy().executeAsOneOrNull())
        }
    }

    @Test
    fun migrationRemovesAnalysisHistoryAndPreservesStudyData() {
        withSqlDatabase { driver, database ->
            driver.execute(null, """
                CREATE TABLE text_analysis (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    text TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    translation TEXT NOT NULL,
                    annotatedTextJson TEXT NOT NULL
                )
            """.trimIndent(), 0)
            driver.execute(null, "INSERT INTO text_analysis VALUES (1, 'sample', 100, 'translation', '[]')", 0)
            insertStudyRecords(driver)
            val before = studyRecords(database)
            removeFixedReviewSchema(driver)
            driver.execute(null, "DROP TABLE letter_deck_scheduling", 0)
            driver.execute(null, "DROP TABLE letter_deck_settings", 0)
            driver.execute(null, "DROP TABLE kanji_deck_transfer_settings", 0)
            driver.execute(null, "PRAGMA user_version = 12", 0)

            UserDataDatabase.Schema.migrate(driver, 12, UserDataDatabase.Schema.version).value

            assertFalse("text_analysis" in tableNames(driver))
            assertEquals(before, studyRecords(database))
            assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
            val queries = database.userDataQueries
            assertEquals(null, queries.getOnlyAllowSingleDeckPerKanji().executeAsOneOrNull())
            assertTrue("kanji_deck_transfer_settings" in tableNames(driver))
            assertEquals(null, queries.getPreferKanjiDeckCopy().executeAsOneOrNull())
            queries.setOnlyAllowSingleDeckPerKanji(1L)
            assertEquals(1L, UserDataDatabase(driver).userDataQueries.getOnlyAllowSingleDeckPerKanji().executeAsOne())
            queries.setOnlyAllowSingleDeckPerKanji(0L)
            assertEquals(0L, queries.getOnlyAllowSingleDeckPerKanji().executeAsOne())
        }
    }

    @Test
    fun originalVersion13ImportPreservesStudyDataAndDefaultsToMove() = withDatabase { manager, driver ->
        val database = UserDataDatabase(driver)
        insertStudyRecords(driver)
        val before = studyRecords(database)
        driver.execute(null, "DROP TABLE user_vocabulary", 0)
        driver.execute(null, "DROP TABLE kanji_vocabulary_selection", 0)
        driver.execute(null, "DROP TABLE kanji_flawless_reviews", 0)
        removeFixedReviewSchema(driver)
        driver.execute(null, "DROP TABLE letter_deck_scheduling", 0)
        driver.execute(null, "DROP TABLE letter_deck_settings", 0)
        driver.execute(null, "DROP TABLE kanji_deck_transfer_settings", 0)
        driver.execute(null, "PRAGMA user_version = 13", 0)

        UserDataDatabase.Schema.migrate(driver, 13, UserDataDatabase.Schema.version).value

        assertEquals(before, studyRecords(database))
        assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
        assertTrue("kanji_deck_transfer_settings" in tableNames(driver))
        assertEquals(null, database.userDataQueries.getPreferKanjiDeckCopy().executeAsOneOrNull())
        val options = SqlDelightMojiPracticeRepository(manager).getKanjiDeckTransferOptions()
        assertEquals(KanjiDeckTransferMode.Move, options.mode)
        assertTrue(options.canCopy)
        assertEquals(
            MojiDeckSchedulingSettings(MojiDeckSchedulingType.Srs, defaultDays = 0),
            MojiDeckSchedulingRepository(manager).getSettings(deckId = 1)
        )
        assertTrue(MojiDeckSchedulingRepository(manager).getFixedCards(1).isEmpty())
        assertEquals(0L, MojiDeckSchedulingRepository(manager).getConsecutiveFlawlessReviews("X"))
        assertTrue(SqlDelightKanjiVocabularySelections(manager).observe("山").first().isEmpty())
        assertTrue(SqlDelightUserVocabulary(manager).observe().first().isEmpty())
    }

    @Test
    fun version14MigrationPreservesBothSingleDeckSettingsAndDefaultsToMove() {
        listOf(0L, 1L).forEach { singleDeckSetting ->
            withDatabase { manager, driver ->
                val database = UserDataDatabase(driver)
                insertStudyRecords(driver)
                val before = studyRecords(database)
                removeFixedReviewSchema(driver)
                driver.execute(null, "DROP TABLE letter_deck_scheduling", 0)
                database.userDataQueries.setOnlyAllowSingleDeckPerKanji(singleDeckSetting)
                driver.execute(null, "DROP TABLE kanji_deck_transfer_settings", 0)
                driver.execute(null, "PRAGMA user_version = 14", 0)

                UserDataDatabase.Schema.migrate(driver, 14, UserDataDatabase.Schema.version).value

                assertEquals(before, studyRecords(database))
                assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
                assertEquals(singleDeckSetting, database.userDataQueries.getOnlyAllowSingleDeckPerKanji().executeAsOne())
                assertTrue("kanji_deck_transfer_settings" in tableNames(driver))
                assertEquals(null, database.userDataQueries.getPreferKanjiDeckCopy().executeAsOneOrNull())
                val options = SqlDelightMojiPracticeRepository(manager).getKanjiDeckTransferOptions()
                assertEquals(KanjiDeckTransferMode.Move, options.mode)
                assertEquals(singleDeckSetting == 0L, options.canCopy)
            }
        }
    }

    @Test
    fun version15MigrationAddsIndependentSchedulingSettingsToEachDeck() = withDatabase { manager, driver ->
        val database = UserDataDatabase(driver)
        insertStudyRecords(driver)
        driver.execute(null, "DROP TABLE letter_deck_scheduling", 0)
        driver.execute(null, "INSERT INTO letter_deck (id, name) VALUES (2, 'Other deck')", 0)
        val before = studyRecords(database)
        removeFixedReviewSchema(driver)
        driver.execute(null, "PRAGMA user_version = 15", 0)

        UserDataDatabase.Schema.migrate(driver, 15, UserDataDatabase.Schema.version).value

        assertEquals(before, studyRecords(database))
        assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
        val repository = MojiDeckSchedulingRepository(manager)
        val defaults = MojiDeckSchedulingSettings(MojiDeckSchedulingType.Srs, defaultDays = 0)
        assertEquals(defaults, repository.getSettings(deckId = 1))
        repository.setType(deckId = 1, type = MojiDeckSchedulingType.Fixed)
        repository.setDefaultDays(deckId = 1, days = 9999)

        // A retry after creating the table must preserve any existing settings.
        driver.execute(null, "PRAGMA user_version = 15", 0)
        UserDataDatabase.Schema.migrate(driver, 15, UserDataDatabase.Schema.version).value
        assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))

        val reopenedRepository = MojiDeckSchedulingRepository(manager)
        assertEquals(
            MojiDeckSchedulingSettings(MojiDeckSchedulingType.Fixed, defaultDays = 9999),
            reopenedRepository.getSettings(deckId = 1)
        )
        assertEquals(defaults, reopenedRepository.getSettings(deckId = 2))
        assertNull(reopenedRepository.getSettings(deckId = 3))

        reopenedRepository.setType(deckId = 1, type = MojiDeckSchedulingType.Srs)
        assertEquals(
            MojiDeckSchedulingSettings(MojiDeckSchedulingType.Srs, defaultDays = 9999),
            repository.getSettings(deckId = 1)
        )
    }

    @Test
    fun deletingOrMergingDecksRemovesTheirSchedulingSettings() = withDatabase { manager, driver ->
        insertStudyRecords(driver)
        driver.execute(null, "INSERT INTO letter_deck (id, name) VALUES (2, 'Other deck')", 0)
        val decks = SqlDelightMojiPracticeRepository(manager)
        val settings = MojiDeckSchedulingRepository(manager)
        settings.setDefaultDays(deckId = 1, days = 5)
        settings.setDefaultDays(deckId = 2, days = 7)

        decks.deleteDeck(id = 1)
        decks.createDeckAndMerge(title = "Merged deck", deckIdToMerge = listOf(2))
        settings.setDefaultDays(deckId = 1, days = 8)
        settings.setType(deckId = 2, type = MojiDeckSchedulingType.Fixed)

        val remainingSettings = driver.executeQuery(
            null,
            "SELECT COUNT(*) FROM letter_deck_scheduling",
            { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0)!!)
            },
            0
        ).value
        assertEquals(0L, remainingSettings)
    }

    @Test
    fun version16MigrationAddsFixedReviewsWithoutChangingExistingSchedules() = withDatabase { manager, driver ->
        val database = UserDataDatabase(driver)
        insertStudyRecords(driver)
        val before = studyRecords(database)
        val schedules = MojiDeckSchedulingRepository(manager)
        schedules.setType(1, MojiDeckSchedulingType.Fixed)
        schedules.setDefaultDays(1, 8)
        removeFixedReviewSchema(driver)
        driver.execute(null, "PRAGMA user_version = 16", 0)

        UserDataDatabase.Schema.migrate(driver, 16, UserDataDatabase.Schema.version).value
        assertEquals(before, studyRecords(database))
        assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
        assertTrue(schedules.getFixedCards(1).isEmpty())
        assertEquals(MojiDeckSchedulingSettings(MojiDeckSchedulingType.Fixed, 8), schedules.getSettings(1))
    }

    @Test
    fun version18MigrationAddsPerKanjiSelectionsAndPreservesStudyData() = withDatabase { manager, driver ->
        val database = UserDataDatabase(driver)
        insertStudyRecords(driver)
        val before = studyRecords(database)
        driver.execute(null, "DROP TABLE kanji_vocabulary_selection", 0)
        driver.execute(null, "PRAGMA user_version = 18", 0)

        UserDataDatabase.Schema.migrate(driver, 18, UserDataDatabase.Schema.version).value

        assertEquals(before, studyRecords(database))
        assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
        val selections = SqlDelightKanjiVocabularySelections(manager)
        selections.select("山", 123)
        selections.select("山", 123)
        selections.select("山", 10_007_567)
        selections.select("手", 123)

        val reopened = SqlDelightKanjiVocabularySelections(manager)
        assertEquals(setOf(123L, 10_007_567L), reopened.observe("山").first())
        assertEquals(setOf(123L), reopened.observe("手").first())
        assertTrue(reopened.observe("線").first().isEmpty())
        assertEquals(setOf(123L, 10_007_567L), reopened.observeAll().first())
    }

    @Test
    fun version19MigrationAddsUserVocabularyAndPreservesSelections() = withDatabase { manager, driver ->
        val database = UserDataDatabase(driver)
        insertStudyRecords(driver)
        val before = studyRecords(database)
        val selections = SqlDelightKanjiVocabularySelections(manager)
        selections.select("山", 123)
        driver.execute(null, "DROP TABLE user_vocabulary", 0)
        driver.execute(null, "PRAGMA user_version = 19", 0)

        UserDataDatabase.Schema.migrate(driver, 19, UserDataDatabase.Schema.version).value

        assertEquals(before, studyRecords(database))
        assertEquals(UserDataDatabase.Schema.version, databaseVersion(driver))
        assertEquals(setOf(123L), selections.observe("山").first())
        val vocabulary = SqlDelightUserVocabulary(manager)
        assertTrue(vocabulary.observe().first().isEmpty())

        assertFailsWith<IllegalArgumentException> { vocabulary.add(null, " ", "meaning") }
        assertFailsWith<IllegalArgumentException> { vocabulary.add(null, "かな", " ") }
        vocabulary.add(" 山 ", " やま ", " mountain ")
        vocabulary.add("山", "やま", "mountain")
        vocabulary.add("山", "やま", "pile")
        vocabulary.add(" ", "かな", "kana")
        vocabulary.add(null, "かな", "kana")

        val reopened = SqlDelightUserVocabulary(manager)
        val words = reopened.observe().first()
        assertEquals(listOf("kana", "pile", "mountain"), words.map { it.glossary.single() })
        val mountain = words.last()
        assertEquals("山", mountain.reading.kanjiReading)
        assertEquals("やま", mountain.reading.kanaReading)
        assertNull(mountain.reading.furigana)
        assertNull(words.first().reading.kanjiReading)
        assertTrue(words.all { it.id < 0 })
        assertEquals(mountain, reopened.find(mountain.id))
        assertNull(reopened.find(123L))
        selections.select("山", mountain.id)
        assertEquals(setOf(123L, mountain.id), selections.observe("山").first())
    }

    private fun removeFixedReviewSchema(driver: JdbcSqliteDriver) {
        driver.execute(null, "DROP VIEW all_review_history", 0)
        driver.execute(null, "DROP VIEW deck_fixed_card", 0)
        driver.execute(null, "DROP TABLE fixed_writing_review", 0)
        driver.execute(null, "DROP TABLE letter_deck_days_override", 0)
    }

    private fun insertStudyRecords(driver: JdbcSqliteDriver) {
        driver.execute(null, "INSERT INTO letter_deck VALUES (1, 'Personal study', 0)", 0)
        driver.execute(null, "INSERT INTO letter_deck_entry VALUES ('X', 1)", 0)
        driver.execute(null, "INSERT INTO vocab_deck VALUES (1, 'Saved words', 0)", 0)
        driver.execute(null, "INSERT INTO vocab_deck_entry VALUES (1, 1, 'X', 'reading', 'meaning', 123)", 0)
        driver.execute(null, "INSERT INTO fsrs_card VALUES ('X', 0, 1, 2.5, 3.5, 1, 4, 100, 5)", 0)
        driver.execute(null, "INSERT INTO review_history VALUES ('X', 0, 100, 900, 3, 0, 1)", 0)
    }

    private fun studyRecords(database: UserDataDatabase): List<List<Any>> =
        database.userDataQueries.run {
            listOf(
                getAllMojiDecks().executeAsList(),
                getEntriesForMojiDeck(1).executeAsList(),
                getVocabDecks().executeAsList(),
                getVocabDeckEntries().executeAsList(),
                getFsrsCards().executeAsList(),
                getReviewHistory(Long.MIN_VALUE, Long.MAX_VALUE).executeAsList()
            )
        }

    private fun tableNames(driver: JdbcSqliteDriver): Set<String> = driver.executeQuery(
        null,
        "SELECT name FROM sqlite_master WHERE type = 'table'",
        { cursor ->
            QueryResult.Value(buildSet {
                while (cursor.next().value) add(cursor.getString(0)!!)
            })
        },
        0
    ).value

    private fun databaseVersion(driver: JdbcSqliteDriver): Long = driver.executeQuery(
        null,
        "PRAGMA user_version",
        { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0)!!)
        },
        0
    ).value

    private fun withSqlDatabase(block: (JdbcSqliteDriver, UserDataDatabase) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            UserDataDatabase.Schema.create(driver).value
            block(driver, UserDataDatabase(driver))
        } finally {
            driver.close()
        }
    }

    private val studyTables = setOf(
        "letter_deck", "letter_deck_entry", "vocab_deck", "vocab_deck_entry",
        "fsrs_card", "review_history"
    )
}
