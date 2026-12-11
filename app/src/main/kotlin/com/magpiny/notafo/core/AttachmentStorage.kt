package com.magpiny.notafo.core

import android.content.Context
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns attachment files. Everything lives in app-private `filesDir/attachments`, which (unlike
 * `cacheDir`) is never evicted by the system, and (unlike picker `content://` URIs) doesn't lose
 * its read grant after process death.
 */
interface AttachmentStorage {
    /** Creates a new, empty file for a voice recording. */
    fun newAudioFile(): File

    /** Copies the content behind [sourceUri] into app storage and returns the new absolute path. */
    suspend fun importImage(sourceUri: String): String

    /** Deletes [path] if (and only if) it is owned by this storage. */
    suspend fun delete(path: String)
}

@Singleton
class LocalAttachmentStorage @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : AttachmentStorage {

    private val root: File get() = File(context.filesDir, "attachments")

    override fun newAudioFile(): File {
        val dir = File(root, "audio").apply { mkdirs() }
        return File(dir, "audio_${UUID.randomUUID()}.m4a")
    }

    override suspend fun importImage(sourceUri: String): String = withContext(Dispatchers.IO) {
        val uri = sourceUri.toUri()
        val extension = context.contentResolver.getType(uri)
            ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?: "jpg"
        val dir = File(root, "images").apply { mkdirs() }
        val destination = File(dir, "img_${UUID.randomUUID()}.$extension")

        context.contentResolver.openInputStream(uri)?.use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IOException("Unable to open $sourceUri")

        destination.absolutePath
    }

    override suspend fun delete(path: String) {
        withContext(Dispatchers.IO) {
            val file = File(path)
            // Never delete anything outside our own folder (e.g. legacy content:// or shared paths).
            if (file.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
                file.delete()
            }
        }
    }
}
