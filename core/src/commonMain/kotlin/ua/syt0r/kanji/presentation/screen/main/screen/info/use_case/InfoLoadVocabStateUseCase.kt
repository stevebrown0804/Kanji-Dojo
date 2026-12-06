package ua.syt0r.kanji.presentation.screen.main.screen.info.use_case

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import ua.syt0r.kanji.core.app_data.AppDataRepository
import ua.syt0r.kanji.core.app_data.SelectedVocabularyCategory
import ua.syt0r.kanji.core.app_data.UserVocabularyCategory
import ua.syt0r.kanji.core.app_data.data.DetailedJapaneseWord
import ua.syt0r.kanji.core.app_data.data.DetailedVocabReading
import ua.syt0r.kanji.core.app_data.data.DetailedVocabSense
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.app_data.data.VocabReading
import ua.syt0r.kanji.core.user_data.KanjiVocabularySelections
import ua.syt0r.kanji.core.user_data.UserVocabulary
import ua.syt0r.kanji.presentation.common.paginateable
import ua.syt0r.kanji.presentation.screen.main.screen.info.InfoScreenContract
import ua.syt0r.kanji.presentation.screen.main.screen.info.InfoScreenContract.ScreenState
import ua.syt0r.kanji.presentation.screen.main.screen.info.InfoScreenData
import ua.syt0r.kanji.presentation.screen.main.screen.info.VocabInfoData

class InfoLoadVocabStateUseCase(
    private val appDataRepository: AppDataRepository,
    private val kanjiVocabularySelections: KanjiVocabularySelections,
    private val userVocabulary: UserVocabulary
) : InfoScreenContract.LoadVocabStateUseCase {

    override suspend fun invoke(
        data: InfoScreenData.Vocab,
        coroutineScope: CoroutineScope
    ): ScreenState {

        val targetWord: JapaneseWord = when {
            data.id != null && data.id < 0 -> userVocabulary.find(data.id)

            data.id == null || data.kanaReading == null -> appDataRepository
                .findWords(null, data.kanjiReading, data.kanaReading)
                .firstOrNull()

            else -> appDataRepository.getWord(data.id, data.kanjiReading, data.kanaReading)
        } ?: return ScreenState.NoData(data)

        val detailedWord = if (targetWord.id < 0) {
            targetWord.toDetailedWord()
        } else {
            appDataRepository.getDetailedWord(targetWord.id) ?: return ScreenState.NoData(data)
        }

        val reading = targetWord.reading
        val matchingSenses = detailedWord.senseList
            .filter { vocabSense -> vocabSense.readings.any { it.matches(reading) } }
            .map {
                VocabInfoData.Sense(
                    glossary = it.glossary.joinToString(),
                    otherReadings = it.readings.filterNot { it.matches(reading) },
                    pos = it.partOfSpeechList.joinToString().takeIf { it.isNotEmpty() }
                )
            }

        val sentenceSearchReading = reading.run { kanjiReading ?: kanaReading }
        val sentencePaginateable = paginateable(
            coroutineScope = coroutineScope,
            limit = appDataRepository.getSentencesWithTextCount(sentenceSearchReading),
            load = { offset ->
                appDataRepository.getSentencesWithText(
                    text = sentenceSearchReading,
                    offset = offset,
                    limit = InfoScreenContract.ListPageItemsCount
                )
            }
        )

        val vocabInfoData = VocabInfoData(
            word = targetWord,
            categories = getCategories(targetWord.id, coroutineScope),
            senseList = matchingSenses,
            detailedJapaneseWord = detailedWord,
            sentences = sentencePaginateable
        )

        return ScreenState.Loaded.Vocab(vocabInfoData)
    }

    private suspend fun getCategories(id: Long, coroutineScope: CoroutineScope): StateFlow<Set<String>> {
        val categories = if (id < 0) {
            setOf(UserVocabularyCategory)
        } else {
            appDataRepository.getVocabularyCategories(id)
        }
        return kanjiVocabularySelections.observeAll().map { selectedIds ->
            if (id in selectedIds) categories + SelectedVocabularyCategory else categories
        }.stateIn(coroutineScope)
    }

    private fun DetailedVocabReading.matches(vocabReading: VocabReading): Boolean {
        return kanji == vocabReading.kanjiReading && kana == vocabReading.kanaReading
    }

    private fun JapaneseWord.toDetailedWord() = DetailedJapaneseWord(
        id = id,
        senseList = listOf(
            DetailedVocabSense(
                glossary = glossary,
                partOfSpeechList = partOfSpeechList,
                readings = listOf(
                    DetailedVocabReading(
                        elementId = id,
                        kanji = reading.kanjiReading,
                        kana = reading.kanaReading,
                        furigana = reading.furigana,
                        info = emptySet(),
                        noKanji = reading.kanjiReading == null
                    )
                )
            )
        )
    )

}
