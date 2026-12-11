package com.magpiny.notafo.presentation

import android.content.Intent

/**
 * External navigation requests (e.g. from notifications or home screen widget) delivered to `MainActivity`.
 */
sealed interface LaunchRequest {
    data object NewNote : LaunchRequest
    data class OpenNote(val noteId: String) : LaunchRequest
    data class OpenTask(val taskId: String) : LaunchRequest

    companion object {
        const val ACTION_NEW_NOTE = "com.magpiny.notafo.action.NEW_NOTE"
        const val ACTION_OPEN_NOTE = "com.magpiny.notafo.action.OPEN_NOTE"
        const val ACTION_OPEN_TASK = "com.magpiny.notafo.action.OPEN_TASK"
        const val EXTRA_NOTE_ID = "com.magpiny.notafo.extra.NOTE_ID"
        const val EXTRA_TASK_ID = "com.magpiny.notafo.extra.TASK_ID"

        fun from(intent: Intent?): LaunchRequest? = when (intent?.action) {
            ACTION_NEW_NOTE -> NewNote
            ACTION_OPEN_NOTE -> intent.getStringExtra(EXTRA_NOTE_ID)?.takeIf { it.isNotBlank() }?.let(::OpenNote)
            ACTION_OPEN_TASK -> intent.getStringExtra(EXTRA_TASK_ID)?.takeIf { it.isNotBlank() }?.let(::OpenTask)
            else -> null
        }
    }
}
