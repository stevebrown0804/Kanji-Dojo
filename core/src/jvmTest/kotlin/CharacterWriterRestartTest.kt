import androidx.compose.ui.graphics.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import ua.syt0r.kanji.core.stroke_evaluator.KanjiStrokeEvaluator
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.CharacterInputData
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.CharacterWriterConfiguration
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.CharacterWriterContent
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.CharacterWritingProgress
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.DefaultCharacterWriterState
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.StrokeProcessingResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CharacterWriterRestartTest {

    @Test
    fun restartClearsAcceptedStrokesAndAllMistakesBeforeRedrawing() = withWriter { writer, scope ->
        writer.submitStroke()
        scope.awaitProcessing()
        val original = assertIs<CharacterWriterContent.SingleStrokeInput>(writer.content.value)
        assertEquals(1, original.drawnStrokesCount.value)
        original.notifyHintClick()
        assertEquals(1, original.currentStrokeMistakes.value)
        assertEquals(1, original.totalMistakes.value)

        writer.restartDrawing()

        val restarted = assertIs<CharacterWriterContent.SingleStrokeInput>(writer.content.value)
        assertNotSame(original, restarted)
        assertEquals(0, restarted.drawnStrokesCount.value)
        assertEquals(0, restarted.currentStrokeMistakes.value)
        assertEquals(0, restarted.totalMistakes.value)
        assertEquals(CharacterWritingProgress.Writing, writer.progress.value)

        original.notifyHintClick()
        assertEquals(0, restarted.totalMistakes.value)
        assertEquals(0, restarted.currentStrokeMistakes.value)

        repeat(writer.strokes.size) {
            writer.submitStroke()
            scope.awaitProcessing()
        }
        val completed = assertIs<CharacterWritingProgress.Completed>(writer.progress.value)
        assertEquals(0, completed.mistakes)
        assertTrue(completed.isCorrect)
        assertFalse(writer.isFlawless)
    }

    @Test
    fun ordinaryRejectionsAndStartOverAllowAFlawlessReview() = withWriter(
        strokeCount = 2, evaluator = MatchingPathsEvaluator
    ) { writer, scope ->
        writer.submitStroke()
        scope.awaitProcessing()
        repeat(2) { assertFalse(writer.rejectStroke(scope).isAutomaticHint) }
        writer.restartDrawing()
        repeat(writer.strokes.size) {
            writer.submitStroke()
            scope.awaitProcessing()
        }
        assertTrue(writer.isFlawless)

        writer.toggleAnimationState()
        writer.toggleAnimationState()
        assertFalse(writer.isFlawless)
    }

    @Test
    fun ordinaryRejectionsAllowAFlawlessReviewWithoutRestarting() = withWriter(
        strokeCount = 1, evaluator = MatchingPathsEvaluator
    ) { writer, scope ->
        repeat(2) { assertFalse(writer.rejectStroke(scope).isAutomaticHint) }
        writer.submitStroke()
        scope.awaitProcessing()
        assertTrue(writer.isFlawless)
    }

    @Test
    fun automaticHintBreaksFlawlessnessWhenShownAndSurvivesStartOver() {
        listOf(false, true).forEach { shown ->
            withWriter(strokeCount = 1, evaluator = MatchingPathsEvaluator) { writer, scope ->
                repeat(2) { writer.rejectStroke(scope) }
                val result = writer.rejectStroke(scope)
                assertTrue(result.isAutomaticHint)
                assertSame(writer.strokes.single(), result.hintStroke)
                if (shown) {
                    val input = assertIs<CharacterWriterContent.SingleStrokeInput>(writer.content.value)
                    input.notifyAutomaticHintShown()
                }
                writer.restartDrawing()
                writer.submitStroke()
                scope.awaitProcessing()
                assertEquals(!shown, writer.isFlawless)
            }
        }
    }

    @Test
    fun skippingRemainingStrokesCompletesTheReviewWithoutFlawlessness() = withWriter { writer, scope ->
        writer.submitStroke()
        scope.awaitProcessing()
        val input = assertIs<CharacterWriterContent.SingleStrokeInput>(writer.content.value)
        input.skipRemainingStrokes()
        assertIs<CharacterWritingProgress.Completed>(writer.progress.value)
        assertFalse(writer.isFlawless)
    }

    @Test
    fun wholeCharacterRequiresEverySubmittedStrokeToMatchInOrder() {
        fun checkSubmission(expectedFlawless: Boolean, submission: (List<Path>) -> List<Path>) {
            withWriter(
                strokeCount = 4,
                configuration = CharacterWriterConfiguration.CharacterInput,
                evaluator = MatchingPathsEvaluator
            ) { writer, scope ->
                writer.submit(CharacterInputData.MultipleStrokes(writer.strokes, submission(writer.strokes)))
                scope.awaitProcessing()
                assertIs<CharacterWritingProgress.Completed>(writer.progress.value)
                assertEquals(expectedFlawless, writer.isFlawless)
            }
        }

        checkSubmission(true) { it }
        checkSubmission(false) { it.take(3) }
        checkSubmission(false) { it + Path() }
        checkSubmission(false) { it.take(3) + Path() }
        checkSubmission(false) { listOf(it[1], it[0], it[2], it[3]) }
    }

    @Test
    fun restartLeavesCompletedAndWholeCharacterInputUnchanged() {
        withWriter(strokeCount = 1) { writer, scope ->
            writer.submitStroke()
            scope.awaitProcessing()
            val completedContent = writer.content.value
            assertIs<CharacterWritingProgress.Completed>(writer.progress.value)

            writer.restartDrawing()

            assertSame(completedContent, writer.content.value)
            assertIs<CharacterWritingProgress.Completed>(writer.progress.value)
        }

        withWriter(configuration = CharacterWriterConfiguration.CharacterInput) { writer, _ ->
            val input = assertIs<CharacterWriterContent.MultipleStrokeInput.Writing>(writer.content.value)
            input.strokes.value = listOf(Path())

            writer.restartDrawing()

            assertSame(input, writer.content.value)
            assertEquals(1, input.strokes.value.size)
        }
    }

    @Test
    fun finishingEvaluationsCannotChangeRestartedInput() {
        listOf(true, false).forEach { evaluatorResult ->
            val evaluationStarted = CountDownLatch(1)
            val releaseEvaluation = CountDownLatch(1)
            val evaluator = object : KanjiStrokeEvaluator {
                override fun areStrokesSimilar(first: Path, second: Path): Boolean {
                    evaluationStarted.countDown()
                    check(releaseEvaluation.await(5, TimeUnit.SECONDS))
                    return evaluatorResult
                }
            }

            withWriter(evaluator = evaluator) { writer, scope ->
                try {
                    val original = assertIs<CharacterWriterContent.SingleStrokeInput>(writer.content.value)
                    original.notifyHintClick()
                    writer.submitStroke()
                    assertTrue(evaluationStarted.await(5, TimeUnit.SECONDS))
                    val processingJobs = scope.coroutineContext[Job]!!.children.toList()

                    writer.restartDrawing()
                    val restarted = assertIs<CharacterWriterContent.SingleStrokeInput>(writer.content.value)
                    val receivedResults = mutableListOf<StrokeProcessingResult>()
                    val collector = scope.launch {
                        restarted.inputProcessingResults.collect { receivedResults.add(it) }
                    }
                    try {
                        releaseEvaluation.countDown()
                        withTimeout(5_000) { processingJobs.joinAll() }

                        assertSame(restarted, writer.content.value)
                        assertEquals(0, restarted.drawnStrokesCount.value)
                        assertEquals(0, restarted.currentStrokeMistakes.value)
                        assertEquals(0, restarted.totalMistakes.value)
                        assertEquals(CharacterWritingProgress.Writing, writer.progress.value)
                        assertTrue(receivedResults.isEmpty())
                    } finally {
                        collector.cancelAndJoin()
                    }
                } finally {
                    releaseEvaluation.countDown()
                }
            }
        }
    }

    private fun withWriter(
        strokeCount: Int = 3,
        configuration: CharacterWriterConfiguration = CharacterWriterConfiguration.StrokeInput(isStudyMode = false),
        evaluator: KanjiStrokeEvaluator = AlwaysCorrectEvaluator,
        block: suspend (DefaultCharacterWriterState, CoroutineScope) -> Unit
    ) = runBlocking {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        val writer = DefaultCharacterWriterState(
            coroutineScope = scope,
            strokeEvaluator = evaluator,
            character = "日",
            strokes = List(strokeCount) { Path() },
            configuration = configuration
        )
        try {
            block(writer, scope)
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun DefaultCharacterWriterState.submitStroke(matchesExpected: Boolean = true) {
        val input = assertIs<CharacterWriterContent.SingleStrokeInput>(content.value)
        val expected = strokes[input.drawnStrokesCount.value]
        submit(CharacterInputData.SingleStroke(userPath = if (matchesExpected) expected else Path(), kanjiPath = expected))
    }

    private suspend fun DefaultCharacterWriterState.rejectStroke(scope: CoroutineScope): StrokeProcessingResult.Mistake {
        val input = assertIs<CharacterWriterContent.SingleStrokeInput>(content.value)
        val result = scope.async(start = CoroutineStart.UNDISPATCHED) { input.inputProcessingResults.first() }
        submitStroke(matchesExpected = false)
        return assertIs<StrokeProcessingResult.Mistake>(withTimeout(5_000) { result.await() })
    }

    private suspend fun CoroutineScope.awaitProcessing() {
        val processingJobs = coroutineContext[Job]!!.children.toList()
        withTimeout(5_000) { processingJobs.joinAll() }
    }

    private object AlwaysCorrectEvaluator : KanjiStrokeEvaluator {
        override fun areStrokesSimilar(first: Path, second: Path): Boolean = true
    }

    private object MatchingPathsEvaluator : KanjiStrokeEvaluator {
        override fun areStrokesSimilar(first: Path, second: Path): Boolean = first === second
    }
}
