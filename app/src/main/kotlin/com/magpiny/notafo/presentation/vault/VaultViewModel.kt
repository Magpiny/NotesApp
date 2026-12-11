package com.magpiny.notafo.presentation.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.magpiny.notafo.core.security.VaultSession
import com.magpiny.notafo.domain.model.Note
import com.magpiny.notafo.domain.usecase.GetLockedNotesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import javax.inject.Inject

data class VaultUiState(
    val isLoading: Boolean = false,
    val notes: List<Note> = emptyList(),
    val isAuthenticated: Boolean = false,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class VaultViewModel @Inject constructor(
    getLockedNotesUseCase: GetLockedNotesUseCase,
    private val vaultSession: VaultSession,
) : ViewModel() {

    /**
     * Vault notes are only queried (and decrypted) while the session is unlocked. As soon as it
     * re-locks, the decrypted list is dropped from memory and from the UI.
     */
    val uiState: StateFlow<VaultUiState> = vaultSession.isUnlocked
        .flatMapLatest { unlocked ->
            if (unlocked) {
                getLockedNotesUseCase()
                    .map { notes -> VaultUiState(notes = notes, isAuthenticated = true) }
                    .onStart { emit(VaultUiState(isAuthenticated = true, isLoading = true)) }
            } else {
                flowOf(VaultUiState(isAuthenticated = false))
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = VaultUiState(isAuthenticated = vaultSession.isUnlocked.value, isLoading = true)
        )

    fun onAuthSuccess() {
        vaultSession.unlock()
    }
}
