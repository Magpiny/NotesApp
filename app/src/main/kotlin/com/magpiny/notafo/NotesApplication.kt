package com.magpiny.notafo

import android.app.Application
import com.magpiny.notafo.widget.NoteWidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class NotesApplication : Application() {

    @Inject
    lateinit var noteWidgetUpdater: NoteWidgetUpdater

    override fun onCreate() {
        super.onCreate()
        noteWidgetUpdater.start()
    }
}
