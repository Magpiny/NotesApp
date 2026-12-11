package com.magpiny.notafo.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.magpiny.notafo.domain.repository.NoteRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pushes widget refreshes while the app process is alive, but only when the rows the widget
 * actually shows change (not on every keystroke-driven auto-save).
 */
@Singleton
class NoteWidgetUpdater @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val noteRepository: NoteRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        noteRepository.getActiveNotes()
            .map { it.toWidgetNotes() }
            .distinctUntilChanged()
            .drop(1) // The widget renders fresh data itself on first placement / process start.
            .debounce(DEBOUNCE_MS)
            .onEach {
                try {
                    NoteGlanceWidget().updateAll(context)
                } catch (e: Exception) {
                    Log.w("NoteWidgetUpdater", "Widget refresh failed", e)
                }
            }
            .launchIn(scope)
    }

    private companion object {
        const val DEBOUNCE_MS = 1_000L
    }
}
