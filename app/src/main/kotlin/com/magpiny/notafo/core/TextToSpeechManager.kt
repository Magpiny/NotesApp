package com.magpiny.notafo.core

import android.content.Context
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-scoped Text-to-Speech wrapper.
 *
 * Because this is a `@Singleton`, screens must call [stop] (not [shutdown]) when they go away.
 * The engine is created lazily and re-created if it was shut down, so Read Aloud keeps working
 * for the whole app session.
 */
@Singleton
class TextToSpeechManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var pending: Pair<String, Float>? = null

    @Synchronized
    fun speak(text: String, speed: Float = 1.0f) {
        val engine = tts
        if (engine != null && isInitialized) {
            engine.setSpeechRate(speed)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
        } else {
            // Queue the request until the engine finishes initializing.
            pending = text to speed
            if (engine == null) initialize()
        }
    }

    @Synchronized
    fun stop() {
        pending = null
        tts?.stop()
    }

    @Synchronized
    fun shutdown() {
        pending = null
        tts?.shutdown()
        tts = null
        isInitialized = false
    }

    private fun initialize() {
        tts = TextToSpeech(context) { status ->
            synchronized(this) {
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.getDefault()
                    isInitialized = true
                    pending?.let { (text, speed) ->
                        pending = null
                        tts?.setSpeechRate(speed)
                        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
                    }
                } else {
                    tts = null
                    pending = null
                }
            }
        }
    }

    private companion object {
        const val UTTERANCE_ID = "notafo_read_aloud"
    }
}
