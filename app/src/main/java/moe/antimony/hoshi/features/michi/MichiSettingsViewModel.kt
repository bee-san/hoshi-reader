package moe.antimony.hoshi.features.michi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.antimony.hoshi.features.settings.SettingsLoadState
import moe.antimony.hoshi.features.settings.settingsLoadStates

internal data class MichiSettingsUiState(
    val loadState: SettingsLoadState<MichiSettings> = SettingsLoadState.Loading,
    val sending: Boolean = false,
    val tested: MichiTest? = null,
)

@HiltViewModel
internal class MichiSettingsViewModel internal constructor(
    settings: Flow<SettingsLoadState<MichiSettings>>,
    sending: Flow<Int>,
    tested: Flow<MichiTest?>,
    private val saveAddress: suspend (String) -> Unit,
    private val setOn: suspend (Boolean) -> Unit,
    private val sendNow: () -> Unit,
    private val test: () -> Unit,
) : ViewModel() {
    @Inject
    constructor(manager: MichiManager) : this(
        settings = manager.settings.settingsLoadStates(),
        sending = manager.sending,
        tested = manager.tested,
        saveAddress = manager::saveAddress,
        setOn = manager::setOn,
        sendNow = manager::sendNow,
        test = manager::test,
    )

    val uiState: StateFlow<MichiSettingsUiState> = combine(
        settings,
        sending,
        tested,
    ) { loadState, active, tried ->
        MichiSettingsUiState(loadState = loadState, sending = active > 0, tested = tried)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MichiSettingsUiState())

    /** Keeps [typed] as the address when it is one Michi can be at; says whether it was. */
    fun saveAddress(typed: String): Boolean {
        val checked = MichiAddress.read(typed)
        if (checked !is MichiAddress.Good) return false
        viewModelScope.launch { saveAddress(checked.url) }
        return true
    }

    fun setOn(on: Boolean) {
        viewModelScope.launch { setOn(on) }
    }

    fun sendNow() = sendNow.invoke()

    fun test() = test.invoke()
}
