package ua.syt0r.kanji.core.app_data

internal const val SelectedVocabularyCategory = "selected"
internal const val UserVocabularyCategory = "user-vocabulary"

data class KanjiVocabularyEntry(
    val id: Long,
    val displaySpelling: String,
    val searchForms: List<String>,
    val categories: Set<String>
)
