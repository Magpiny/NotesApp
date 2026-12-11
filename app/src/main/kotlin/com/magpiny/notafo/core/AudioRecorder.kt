package com.magpiny.notafo.core

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioRecorder @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private var recorder: MediaRecorder? = null

    private fun createRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }
    }

    fun start(outputFile: File) {
        createRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            // Pass the File directly: MediaRecorder manages the descriptor, nothing leaks.
            setOutputFile(outputFile)

            prepare()
            start()

            recorder = this
        }
    }

    val isRecording: Boolean get() = recorder != null

    fun stop() {
        val current = recorder ?: return
        recorder = null
        try {
            current.stop()
        } finally {
            current.release()
        }
    }

    fun getMaxAmplitude(): Int {
        return recorder?.maxAmplitude ?: 0
    }
}
