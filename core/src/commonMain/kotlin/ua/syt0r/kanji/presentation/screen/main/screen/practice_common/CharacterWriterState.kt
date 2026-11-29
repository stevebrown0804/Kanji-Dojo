package ua.syt0r.kanji.presentation.screen.main.screen.practice_common

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import ua.syt0r.kanji.core.launchUnit
import ua.syt0r.kanji.core.stroke_evaluator.KanjiStrokeEvaluator
import kotlin.math.max


interface CharacterWriterState {

    val character: String
    val strokes: List<Path>
    val configuration: CharacterWriterConfiguration
    val content: State<CharacterWriterContent>
    val progress: State<CharacterWritingProgress>
    val isFlawless: Boolean

    fun submit(inputData: CharacterInputData)
    fun restartDrawing()
    fun toggleAnimationState()

}

sealed interface CharacterWriterConfiguration {

    data class StrokeInput(
        val isStudyMode: Boolean
    ) : CharacterWriterConfiguration

    object CharacterInput : CharacterWriterConfiguration

}

sealed interface CharacterInputData {

    data class MultipleStrokes(
        val characterStrokes: List<Path>,
        val inputStrokes: List<Path>
    ) : CharacterInputData

    data class SingleStroke(
        val userPath: Path,
        val kanjiPath: Path
    ) : CharacterInputData
}

sealed interface StrokeProcessingResult {

    data class Correct(
        val userPath: Path,
        val kanjiPath: Path
    ) : StrokeProcessingResult

    data class Mistake(
        val hintStroke: Path,
        val isAutomaticHint: Boolean = false
    ) : StrokeProcessingResult

}

sealed interface CharacterWriterContent {

    interface SingleStrokeInput : CharacterWriterContent {

        val isStudyMode: Boolean
        val drawnStrokesCount: State<Int>
        val currentStrokeMistakes: State<Int>
        val totalMistakes: State<Int>
        val hintClicksSharedFlow: SharedFlow<Unit>
        val inputProcessingResults: SharedFlow<StrokeProcessingResult>

        suspend fun notifyHintClick()
        fun notifyAutomaticHintShown()
        fun skipRemainingStrokes()

    }

    sealed interface MultipleStrokeInput : CharacterWriterContent {

        data class Writing(
            val strokes: MutableState<List<Path>>
        ) : MultipleStrokeInput

        data class Processing(
            val strokes: List<Path>
        ) : MultipleStrokeInput

        data class Processed(
            val strokeProcessingResults: List<StrokeProcessingResult>,
            val mistakes: Int,
            val completedAnimation: MutableState<Boolean>
        ) : MultipleStrokeInput

    }

    data class Animation(
        val previousState: CharacterWriterContent
    ) : CharacterWriterContent

}

sealed interface CharacterWritingProgress {

    data object Writing : CharacterWritingProgress

    sealed interface Completed : CharacterWritingProgress {
        val isCorrect: Boolean
        val mistakes: Int

        data class Idle(
            override val isCorrect: Boolean,
            override val mistakes: Int
        ) : Completed

        data class Animating(
            override val isCorrect: Boolean,
            override val mistakes: Int
        ) : Completed
    }

}

class DefaultCharacterWriterState(
    private val coroutineScope: CoroutineScope,
    private val strokeEvaluator: KanjiStrokeEvaluator,
    override val character: String,
    override val strokes: List<Path>,
    override val configuration: CharacterWriterConfiguration
) : CharacterWriterState {

    private val _content = mutableStateOf(createInputState())
    override val content: State<CharacterWriterContent> = _content

    override val progress: State<CharacterWritingProgress> = derivedStateOf {
        content.value.toWritingProgress()
    }

    // Start over replaces the drawing, but assistance applies to the entire review.
    private var usedWritingAid by mutableStateOf(
        configuration is CharacterWriterConfiguration.StrokeInput && configuration.isStudyMode
    )
    override val isFlawless: Boolean
        get() {
            val completed = progress.value as? CharacterWritingProgress.Completed ?: return false
            return !usedWritingAid &&
                    (configuration != CharacterWriterConfiguration.CharacterInput || completed.mistakes == 0)
        }

    private inner class MutableSingleStrokeInputWriterContent(
        override val isStudyMode: Boolean
    ) : CharacterWriterContent.SingleStrokeInput {

        override val drawnStrokesCount = mutableStateOf(0)
        override val currentStrokeMistakes = mutableStateOf(0)
        override val totalMistakes = mutableStateOf(0)
        override val hintClicksSharedFlow = MutableSharedFlow<Unit>()
        override val inputProcessingResults = MutableSharedFlow<StrokeProcessingResult>()

        override suspend fun notifyHintClick() {
            if (content.value !== this) return
            usedWritingAid = true
            currentStrokeMistakes.value += 1
            totalMistakes.value += 1
            hintClicksSharedFlow.emit(Unit)
        }

        override fun notifyAutomaticHintShown() {
            if (content.value === this) usedWritingAid = true
        }

        override fun skipRemainingStrokes() {
            if (content.value !== this || drawnStrokesCount.value >= strokes.size) return
            usedWritingAid = true
            totalMistakes.value += strokes.size - drawnStrokesCount.value
            drawnStrokesCount.value = strokes.size
        }
    }

    override fun submit(inputData: CharacterInputData) {
        val submittedContent = content.value
        coroutineScope.launchUnit {
            when (inputData) {
                is CharacterInputData.SingleStroke -> {
                    val inputState = submittedContent as? MutableSingleStrokeInputWriterContent
                        ?: return@launchUnit
                    if (content.value === inputState) {
                        handleSingleStrokeInput(inputData, inputState)
                    }
                }

                is CharacterInputData.MultipleStrokes -> {
                    handleMultipleStrokeInput(inputData)
                }
            }
        }
    }

    override fun restartDrawing() {
        val inputState = content.value as? CharacterWriterContent.SingleStrokeInput ?: return
        if (inputState.drawnStrokesCount.value < strokes.size) {
            _content.value = createInputState()
        }
    }

    override fun toggleAnimationState() {
        val currentContent = content.value
        _content.value = when (currentContent) {
            is CharacterWriterContent.Animation -> currentContent.previousState
            else -> {
                usedWritingAid = true
                CharacterWriterContent.Animation(currentContent)
            }
        }
    }

    private fun createInputState(): CharacterWriterContent {
        return when (configuration) {
            is CharacterWriterConfiguration.StrokeInput -> {
                MutableSingleStrokeInputWriterContent(configuration.isStudyMode)
            }

            CharacterWriterConfiguration.CharacterInput -> {
                CharacterWriterContent.MultipleStrokeInput.Writing(
                    strokes = mutableStateOf(emptyList())
                )
            }
        }
    }

    private suspend fun handleSingleStrokeInput(
        inputData: CharacterInputData.SingleStroke,
        inputState: MutableSingleStrokeInputWriterContent,
    ) {
        val isDrawnCorrectly = withContext(Dispatchers.IO) {
            strokeEvaluator.areStrokesSimilar(inputData.kanjiPath, inputData.userPath)
        }
        if (content.value !== inputState) return

        val result = if (isDrawnCorrectly) {
            inputState.drawnStrokesCount.value += 1
            StrokeProcessingResult.Correct(
                userPath = inputData.userPath,
                kanjiPath = inputData.kanjiPath
            )
        } else {
            val currentStrokeMistakes = inputState.run {
                currentStrokeMistakes.value += 1
                totalMistakes.value += 1
                currentStrokeMistakes.value
            }
            val isAutomaticHint = currentStrokeMistakes > 2
            StrokeProcessingResult.Mistake(
                hintStroke = if (isAutomaticHint) inputData.kanjiPath else inputData.userPath,
                isAutomaticHint = isAutomaticHint
            )
        }
        inputState.inputProcessingResults.emit(result)
    }

    private suspend fun handleMultipleStrokeInput(
        inputData: CharacterInputData.MultipleStrokes
    ) {
        _content.value = CharacterWriterContent.MultipleStrokeInput.Processing(
            strokes = inputData.inputStrokes
        )

        val processedState = withContext(Dispatchers.IO) {
            val strokesCount = max(inputData.characterStrokes.size, inputData.inputStrokes.size)
            val results = (0 until strokesCount).map { index ->
                val input = inputData.inputStrokes.getOrNull(index)
                val stroke = inputData.characterStrokes.getOrNull(index)

                if (input == null || stroke == null) {
                    StrokeProcessingResult.Mistake(
                        hintStroke = input ?: stroke!!
                    )
                } else {
                    val similar = strokeEvaluator.areStrokesSimilar(stroke, input)
                    if (similar) {
                        StrokeProcessingResult.Correct(input, stroke)
                    } else {
                        StrokeProcessingResult.Mistake(hintStroke = stroke)
                    }
                }
            }

            CharacterWriterContent.MultipleStrokeInput.Processed(
                strokeProcessingResults = results.take(inputData.characterStrokes.size),
                mistakes = results.count { it is StrokeProcessingResult.Mistake },
                completedAnimation = mutableStateOf(false)
            )
        }

        _content.value = processedState
    }

    private fun CharacterWriterContent.toWritingProgress(): CharacterWritingProgress {
        return when (this) {
            is CharacterWriterContent.SingleStrokeInput -> {
                when (drawnStrokesCount.value == strokes.size) {
                    false -> CharacterWritingProgress.Writing
                    true -> {
                        val mistakes = totalMistakes.value
                        CharacterWritingProgress.Completed.Idle(
                            isCorrect = isResultCorrect(mistakes),
                            mistakes = mistakes
                        )
                    }
                }
            }

            is CharacterWriterContent.MultipleStrokeInput.Writing,
            is CharacterWriterContent.MultipleStrokeInput.Processing -> {
                CharacterWritingProgress.Writing
            }

            is CharacterWriterContent.MultipleStrokeInput.Processed -> {
                CharacterWritingProgress.Completed.Idle(
                    isCorrect = isResultCorrect(mistakes),
                    mistakes = mistakes
                )
            }

            is CharacterWriterContent.Animation -> {
                val completedProgress = previousState.toWritingProgress()
                completedProgress as CharacterWritingProgress.Completed
                CharacterWritingProgress.Completed.Animating(
                    isCorrect = completedProgress.isCorrect,
                    mistakes = completedProgress.mistakes
                )
            }
        }
    }

    private fun isResultCorrect(characterMistakes: Int): Boolean {
        return when (strokes.size) {
            1 -> characterMistakes == 0
            2, 3 -> characterMistakes < 2
            else -> characterMistakes <= 2
        }
    }

}
