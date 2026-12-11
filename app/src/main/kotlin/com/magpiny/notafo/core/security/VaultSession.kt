package com.magpiny.notafo.core.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-wide vault authentication state.
 *
 * - Unlocked only after a successful biometric / device-credential prompt.
 * - Re-locks when the user leaves the vault area (see `MainScreen`).
 * - Re-locks when the app has been in the background for at least [relockTimeoutMs].
 *   A short grace period avoids re-prompting after quick trips to the image picker or
 *   the system permission dialog.
 */
@Singleton
class VaultSession(
    private val clock: () -> Long,
    private val relockTimeoutMs: Long = DEFAULT_RELOCK_TIMEOUT_MS,
) {
    @Inject
    constructor() : this(System::currentTimeMillis)

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private var backgroundedAt: Long? = null

    fun unlock() {
        _isUnlocked.value = true
    }

    fun lock() {
        _isUnlocked.value = false
    }

    fun onAppBackgrounded() {
        backgroundedAt = clock()
    }

    fun onAppForegrounded() {
        val since = backgroundedAt ?: return
        backgroundedAt = null
        if (clock() - since >= relockTimeoutMs) lock()
    }

    companion object {
        const val DEFAULT_RELOCK_TIMEOUT_MS = 30_000L
    }
}
