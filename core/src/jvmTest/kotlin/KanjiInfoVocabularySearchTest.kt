import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import ua.syt0r.kanji.core.app_data.KanjiVocabularyEntry
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.app_data.data.VocabReading
import ua.syt0r.kanji.core.logger.LoggerConfiguration
import ua.syt0r.kanji.presentation.screen.main.screen.info.KanjiInfoVocabulary
import kotlin.test.Test
import kotlin.test.assertEquals

class KanjiInfoVocabularySearchTest {

    @Test
    fun searchIgnoresCheckedCategoriesAndLoadsAtMostFiftyWordsAtATime() = runBlocking {
        val entries = listOf(entry(1, "山駅", "station")) +
            (2L..60L).map { entry(it, "山$it", "place") } +
            entry(61, "山手線", "unclass")
        val selectedIds = setOf(60L)
        val checkedCategories = setOf("station", KanjiInfoVocabulary.SelectedCategory)
        val vocabulary = KanjiInfoVocabulary(
            catalogEntries = entries,
            selectedIds = flowOf(selectedIds),
            loadWords = { page ->
                page.map {
                    JapaneseWord(it.id, VocabReading(it.displaySpelling, "", null), emptyList(), emptyList())
                }
            },
            selectWord = {}
        )

        startKoin { modules(module { single { LoggerConfiguration(isEnabled = false) } }) }
        try {
            withTimeout(5_000) {
                try {
                    val broad = vocabulary.paginate(this, "山", checkedCategories, selectedIds)
                    assertEquals(61, broad.total)
                    assertEquals((1L..50L).toList(), broad.list.value.map { it.id })
                    broad.loadMore()
                    assertEquals((1L..61L).toList(), broad.list.first { it.size == 61 }.map { it.id })

                    val specific = vocabulary.paginate(this, "山手線", checkedCategories, selectedIds)
                    assertEquals(listOf(61L), specific.list.value.map { it.id })

                    val cleared = vocabulary.paginate(this, " ", checkedCategories, selectedIds)
                    assertEquals(listOf(1L, 60L), cleared.list.value.map { it.id })
                } finally {
                    coroutineContext.cancelChildren()
                }
            }
        } finally {
            stopKoin()
        }
    }

    private fun entry(id: Long, spelling: String, category: String) =
        KanjiVocabularyEntry(id, spelling, listOf(spelling), setOf(category))
}
