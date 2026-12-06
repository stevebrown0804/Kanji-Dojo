package ua.syt0r.kanji.presentation.screen.main.screen.info.use_case

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.stateIn
import ua.syt0r.kanji.core.analytics.AnalyticsManager
import ua.syt0r.kanji.core.app_data.AppDataRepository
import ua.syt0r.kanji.core.app_data.Sentence
import ua.syt0r.kanji.core.app_data.data.CharacterRadical
import ua.syt0r.kanji.core.app_data.data.ReadingType
import ua.syt0r.kanji.core.japanese.CharacterClassification
import ua.syt0r.kanji.core.japanese.CharacterClassifier
import ua.syt0r.kanji.core.japanese.getKanaInfo
import ua.syt0r.kanji.core.japanese.isKana
import ua.syt0r.kanji.core.user_data.KanjiVocabularySelections
import ua.syt0r.kanji.core.user_data.UserVocabulary
import ua.syt0r.kanji.core.user_data.database.MojiPracticeRepository
import ua.syt0r.kanji.presentation.common.Paginateable
import ua.syt0r.kanji.presentation.common.paginateable
import ua.syt0r.kanji.presentation.common.ui.kanji.KanjiRadicalDetails
import ua.syt0r.kanji.presentation.common.ui.kanji.KanjiRadicalsSectionData
import ua.syt0r.kanji.presentation.common.ui.kanji.parseKanjiStrokes
import ua.syt0r.kanji.presentation.screen.main.screen.info.InfoScreenContract
import ua.syt0r.kanji.presentation.screen.main.screen.info.InfoScreenContract.ScreenState
import ua.syt0r.kanji.presentation.screen.main.screen.info.InfoScreenData
import ua.syt0r.kanji.presentation.screen.main.screen.info.KanjiDeckMembership
import ua.syt0r.kanji.presentation.screen.main.screen.info.KanjiInfoVocabulary
import ua.syt0r.kanji.presentation.screen.main.screen.info.MojiInfoData

class InfoLoadMojiStateUseCase(
    private val appDataRepository: AppDataRepository,
    private val characterClassifier: CharacterClassifier,
    private val mojiPracticeRepository: MojiPracticeRepository,
    private val analyticsManager: AnalyticsManager,
    private val kanjiVocabularySelections: KanjiVocabularySelections,
    private val userVocabulary: UserVocabulary
) : InfoScreenContract.LoadMojiStateUseCase {

    companion object {
        private const val NoStrokesErrorMessage = "No strokes found"
    }

    override suspend operator fun invoke(
        character: String,
        coroutineScope: CoroutineScope
    ): ScreenState {
        return kotlin.runCatching {
            val char = character.first()
            val data = when {
                char.isKana() -> getKana(character, coroutineScope)
                else -> getKanji(character, coroutineScope)
            }
            ScreenState.Loaded.Moji(data)
        }.getOrElse {
            analyticsManager.sendEvent("kanji_info_loading_error") {
                put("message", it.message ?: "No message")
            }
            ScreenState.NoData(InfoScreenData.Moji(character))
        }
    }

    private suspend fun getKana(
        character: String,
        coroutineScope: CoroutineScope
    ): MojiInfoData.Kana {
        val kanaInfo = getKanaInfo(character.first())
        return MojiInfoData.Kana(
            character = character,
            strokes = getStrokes(character),
            kanaSystem = kanaInfo.classification,
            reading = kanaInfo.reading,
            vocab = getPaginateableVocab(character, coroutineScope),
            sentences = getPaginateableSentences(character, coroutineScope)
        )
    }

    private suspend fun getKanji(
        character: String,
        coroutineScope: CoroutineScope
    ): MojiInfoData.Kanji {
        val kanjiData = appDataRepository.getData(character)

        val readings = appDataRepository.getReadings(character)
        val onReadings = readings.filter { it.value == ReadingType.ON }
            .map { it.key }
        val kunReadings = readings.filter { it.value == ReadingType.KUN }
            .map { it.key }

        val classifications = characterClassifier.get(character)
        val strokes = getStrokes(character)
        val radicals = getRadicals(character).sortedWith(
            compareBy<CharacterRadical> { it.startPosition }
                .thenByDescending { it.strokesCount }
        )

        return MojiInfoData.Kanji(
            character = character,
            strokes = strokes,
            meanings = appDataRepository.getMeanings(character),
            on = onReadings,
            kun = kunReadings,
            grade = classifications.find { it is CharacterClassification.Grade }
                ?.let { it as CharacterClassification.Grade }
                ?.number,
            jlptLevel = classifications.find { it is CharacterClassification.JLPT }
                ?.let { it as CharacterClassification.JLPT }
                ?.level,
            frequency = kanjiData?.frequency,
            radicalsSectionData = KanjiRadicalsSectionData(
                strokes = strokes,
                radicals = radicals.map {
                    KanjiRadicalDetails(
                        value = it.radical,
                        strokeIndicies = it.startPosition until it.startPosition + it.strokesCount,
                        meanings = appDataRepository.getMeanings(it.radical)
                    )
                }
            ),
            displayRadicals = radicals.map { it.radical }.distinct(),
            deckMembership = mojiPracticeRepository.changesFlow
                .onSubscription { emit(Unit) }
                .map {
                    KanjiDeckMembership(
                        containingDecks = mojiPracticeRepository.getDecksContainingMoji(character),
                        deckCount = mojiPracticeRepository.getDecks().size
                    )
                }
                .flowOn(Dispatchers.IO)
                .stateIn(coroutineScope),
            vocabulary = KanjiInfoVocabulary(
                catalogEntries = appDataRepository.getKanjiVocabularyEntries(character),
                selectedIds = kanjiVocabularySelections.observe(character),
                loadWords = appDataRepository::getKanjiVocabularyWords,
                selectWord = { kanjiVocabularySelections.select(character, it) },
                userWords = userVocabulary.observe().map { words ->
                    words.filter { it.reading.kanjiReading?.contains(character) == true }
                }.distinctUntilChanged()
            ),
            sentences = getPaginateableSentences(character, coroutineScope)
        )
    }

    private suspend fun getStrokes(character: String) = parseKanjiStrokes(
        appDataRepository.getStrokes(character)
    ).also { require(it.isNotEmpty()) { NoStrokesErrorMessage } }

    private suspend fun getRadicals(character: String) = appDataRepository
        .getRadicalsInCharacter(character)
        .sortedBy { it.strokesCount }

    private suspend fun getPaginateableVocab(
        moji: String,
        coroutineScope: CoroutineScope
    ) = paginateable(
        coroutineScope = coroutineScope,
        limit = appDataRepository.getWordsWithTextCount(moji),
        load = { offset ->
            appDataRepository.getWordsWithText(
                text = moji,
                offset = offset,
                limit = InfoScreenContract.ListPageItemsCount
            )
        }
    )

    private suspend fun getPaginateableSentences(
        character: String,
        coroutineScope: CoroutineScope
    ): Paginateable<Sentence> = paginateable(
        coroutineScope,
        limit = appDataRepository.getSentencesWithTextCount(character),
        load = { offset ->
            appDataRepository.getSentencesWithText(
                text = character,
                offset = offset,
                limit = InfoScreenContract.ListPageItemsCount
            )
        }
    )

}
