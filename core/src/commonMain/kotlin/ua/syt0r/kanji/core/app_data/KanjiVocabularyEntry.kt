package ua.syt0r.kanji.core.app_data

data class KanjiVocabularyEntry(
    val id: Long,
    val displaySpelling: String,
    val searchForms: List<String>,
    val categories: Set<String>
)
