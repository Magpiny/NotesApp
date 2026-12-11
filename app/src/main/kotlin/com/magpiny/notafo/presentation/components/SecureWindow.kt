package com.magpiny.notafo.presentation.components

import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Applies `FLAG_SECURE` while this composable is in composition: blocks screenshots and screen
 * recording, and blanks the app thumbnail in Recents.
 *
 * Reference counted so overlapping screens (e.g. the vault list animating out while a vault
 * note animates in) don't clear the flag on each other.
 */
@Composable
fun SecureWindowEffect(enabled: Boolean = true) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, enabled) {
        if (enabled) SecureFlagController.acquire(window)
        onDispose {
            if (enabled) SecureFlagController.release(window)
        }
    }
}

private object SecureFlagController {
    private var holders = 0

    fun acquire(window: Window) {
        if (holders++ == 0) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun release(window: Window) {
        holders = (holders - 1).coerceAtLeast(0)
        if (holders == 0) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
