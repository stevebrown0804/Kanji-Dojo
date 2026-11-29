import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import ua.syt0r.kanji.presentation.common.ui.parseReviewDays

class DeckDefaultDaysInputTest {

    @Test
    fun acceptsDecimalDigitsFromMultipleWritingSystems() {
        assertEquals(1234, parseReviewDays("1\u0662\u0969\uFF14"))
        assertEquals(9999, parseReviewDays("\uFF19\uFF19\uFF19\uFF19"))
        assertEquals(19, parseReviewDays("\uD801\uDCA1\uD835\uDFD7"))
    }

    @Test
    fun treatsEmptyInputAndLeadingZerosAsNumericValues() {
        assertEquals(0, parseReviewDays(""))
        assertEquals(12, parseReviewDays("00012"))
    }

    @Test
    fun rejectsNonDigitsAndValuesAboveTheMaximum() {
        listOf("10000", "99999999999999999999", "-1", "1.5", "1 2", "\u00B2", "\uD835").forEach {
            assertNull(parseReviewDays(it), it)
        }
    }
}
