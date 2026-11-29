package ua.syt0r.kanji.presentation.screen.main.screen.deck_settings

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.dsl.module
import ua.syt0r.kanji.core.logger.Logger
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingRepository.Companion.MAX_DEFAULT_DAYS
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingSettings
import ua.syt0r.kanji.core.user_data.database.MojiDeckSchedulingType
import ua.syt0r.kanji.presentation.multiplatformViewModel
import ua.syt0r.kanji.presentation.common.ui.parseReviewDays

val deckSettingsScreenModule = module {
    multiplatformViewModel<DeckSettingsViewModel> { parameters ->
        DeckSettingsViewModel(
            viewModelScope = parameters.component1(),
            deckId = parameters.component2(),
            repository = get()
        )
    }
}

class DeckSettingsViewModel(
    private val viewModelScope: CoroutineScope,
    private val deckId: Long,
    private val repository: MojiDeckSchedulingRepository
) {
    val daysField = TextFieldState()
    var selectedType by mutableStateOf<MojiDeckSchedulingType?>(null)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set
    var closing by mutableStateOf(false)
        private set

    private val saveMutex = Mutex()
    private var savedSettings: MojiDeckSchedulingSettings? = null
    private var committedDays = 0

    init {
        load()
    }

    fun load() {
        loadFailed = false
        viewModelScope.launch {
            try {
                val settings = repository.getSettings(deckId)
                if (settings == null) {
                    loadFailed = true
                    return@launch
                }
                savedSettings = settings
                committedDays = settings.defaultDays
                daysField.setTextAndPlaceCursorAtEnd(settings.defaultDays.toString())
                selectedType = settings.type
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Logger.e("Could not load settings for deck $deckId: $error")
                loadFailed = true
            }
        }
    }

    fun selectType(type: MojiDeckSchedulingType) {
        if (closing || selectedType == type) return
        selectedType = type
        retrySave()
    }

    fun changeDaysBy(delta: Int) {
        if (closing) return
        val days = parseReviewDays(daysField.text) ?: return
        val updatedDays = (days + delta).coerceIn(0, MAX_DEFAULT_DAYS)
        daysField.setTextAndPlaceCursorAtEnd(updatedDays.toString())
    }

    fun commitDays() {
        if (closing) return
        commitDaysField()
        retrySave()
    }

    fun retrySave() {
        if (closing) return
        viewModelScope.launch { saveChanges() }
    }

    fun close(onSaved: () -> Unit) {
        if (closing) return
        closing = true
        commitDaysField()
        viewModelScope.launch {
            if (saveChanges()) {
                onSaved()
            } else {
                closing = false
            }
        }
    }

    private fun commitDaysField() {
        val days = parseReviewDays(daysField.text) ?: return
        committedDays = days
        val canonical = days.toString()
        if (daysField.text.toString() != canonical) {
            daysField.setTextAndPlaceCursorAtEnd(canonical)
        }
    }

    private suspend fun saveChanges(): Boolean = saveMutex.withLock {
        val type = selectedType ?: return@withLock true
        val days = committedDays
        var saved = checkNotNull(savedSettings)
        try {
            if (saved.type != type) {
                repository.setType(deckId, type)
                saved = saved.copy(type = type)
                savedSettings = saved
            }
            if (saved.defaultDays != days) {
                repository.setDefaultDays(deckId, days)
                savedSettings = saved.copy(defaultDays = days)
            }
            saveFailed = false
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Logger.e("Could not save settings for deck $deckId: $error")
            saveFailed = true
            false
        }
    }
}
