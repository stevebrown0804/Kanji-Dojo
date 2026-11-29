import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runSkikoComposeUiTest
import io.mockk.coEvery
import io.mockk.mockk
import kotlin.test.Test
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingSettings
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState
import ua.syt0r.kanji.presentation.screen.main.screen.deck_settings.DeckSettingsScreen
import ua.syt0r.kanji.presentation.screen.main.screen.deck_settings.DeckSettingsViewModel

@OptIn(ExperimentalTestApi::class)
class DeckSettingsScreenTest {

    @Test
    fun openingSrsDeckShowsDisabledDaysField() = checkDaysField(MojiDeckSchedulingType.Srs)

    @Test
    fun openingFixedDeckAllowsEditingDays() = checkDaysField(MojiDeckSchedulingType.Fixed)

    private fun checkDaysField(type: MojiDeckSchedulingType) = runSkikoComposeUiTest {
        val deckId = 2L
        val repository = mockk<MojiDeckSchedulingRepository>()
        val savedDays = if (type == MojiDeckSchedulingType.Srs) 0 else 5
        coEvery { repository.getSettings(deckId) } returns MojiDeckSchedulingSettings(type, savedDays)
        val navigation = mockk<MainNavigationState>()

        setAppContent {
            val scope = rememberCoroutineScope()
            val viewModel = remember { DeckSettingsViewModel(scope, deckId, repository) }
            DeckSettingsScreen(navigation, deckId, "JLPT • N5", viewModel)
        }

        val field = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
        field.assertIsDisplayed().assertTextEquals(savedDays.toString())
        when (type) {
            MojiDeckSchedulingType.Srs -> field.assertIsNotEnabled()
            MojiDeckSchedulingType.Fixed -> {
                field.assertIsEnabled().performTextReplacement("１４")
                field.assertTextEquals("１４")
            }
        }
        Unit
    }
}
