package com.magpiny.notafo.data.repository

import com.magpiny.notafo.core.AttachmentStorage
import com.magpiny.notafo.core.security.NoteCipher
import com.magpiny.notafo.data.db.AttachmentDao
import com.magpiny.notafo.data.db.FtsQuery
import com.magpiny.notafo.data.db.NoteDao
import com.magpiny.notafo.data.db.NoteEntity
import com.magpiny.notafo.data.mapper.toDomain
import com.magpiny.notafo.data.mapper.toEntity
import com.magpiny.notafo.domain.model.Note
import com.magpiny.notafo.domain.repository.NoteRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of [NoteRepository] using Room database.
 *
 * Vault notes (`isLocked = true`) have their title and content encrypted with [NoteCipher]
 * before they hit the database, and are transparently decrypted on read.
 */
@Singleton
class NoteRepositoryImpl @Inject constructor(
    private val dao: NoteDao,
    private val attachmentDao: AttachmentDao,
    private val cipher: NoteCipher,
    private val attachmentStorage: AttachmentStorage,
) : NoteRepository {

    private val legacyVaultSecured = AtomicBoolean(false)

    override fun getActiveNotes(): Flow<List<Note>> = dao.getActiveNotes().toDomainList()

    override fun getArchivedNotes(): Flow<List<Note>> = dao.getArchivedNotes().toDomainList()

    override fun getTrashedNotes(): Flow<List<Note>> = dao.getTrashedNotes()
        .map { list ->
            list.map { entity ->
                // Trash isn't behind the vault prompt, so never decrypt vault notes here.
                if (entity.isLocked) entity.toDomain().copy(title = "", content = "") else entity.toDecryptedDomain()
            }
        }
        .flowOn(Dispatchers.Default)

    override fun getLockedNotes(): Flow<List<Note>> = dao.getLockedNotes()
        .onStart { secureLegacyVaultNotes() }
        .toDomainList()

    override fun searchNotes(query: String): Flow<List<Note>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return flowOf(emptyList())

        val source = if (FtsQuery.requiresSubstringSearch(trimmed)) {
            dao.searchNotesLike(trimmed)
        } else {
            val ftsQuery = FtsQuery.build(trimmed) ?: return flowOf(emptyList())
            dao.searchNotesFts(ftsQuery)
        }
        return source.toDomainList()
    }

    override suspend fun getNoteById(id: String): Result<Note> = withContext(Dispatchers.IO) {
        runCatchingResult {
            dao.getNoteById(id)?.toDecryptedDomain() ?: throw NoSuchElementException("Note not found")
        }
    }

    override suspend fun saveNote(note: Note): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingResult { dao.upsertNote(note.toProtectedEntity()) }
    }

    override suspend fun updateNotes(notes: List<Note>): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingResult { dao.updateNotes(notes.map { it.toProtectedEntity() }) }
    }

    override fun getAllLabels(): Flow<List<String>> {
        val converters = com.magpiny.notafo.data.db.Converters()
        return dao.getAllLabels().map { labelsList ->
            labelsList
                .flatMap { converters.toListString(it) }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
    }

    override suspend fun moveToTrash(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingResult { dao.moveToTrash(id, System.currentTimeMillis()) }
    }

    override suspend fun restoreFromTrash(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingResult { dao.restoreFromTrash(id, System.currentTimeMillis()) }
    }

    override suspend fun deleteNote(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingResult {
            val attachments = attachmentDao.getAttachmentsForNotes(listOf(id))
            dao.deleteNote(id) // attachment rows are removed by ON DELETE CASCADE
            attachments.forEach { attachmentStorage.delete(it.localPath) }
        }
    }

    override suspend fun cleanOldTrash(thresholdMillis: Long): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingResult {
            val ids = dao.getOldTrashedNoteIds(thresholdMillis)
            if (ids.isNotEmpty()) {
                val attachments = attachmentDao.getAttachmentsForNotes(ids)
                dao.deleteOldTrashedNotes(thresholdMillis)
                attachments.forEach { attachmentStorage.delete(it.localPath) }
            }
        }
    }

    /** Encrypts vault notes that were stored in plaintext by older app versions. Runs once per process. */
    private suspend fun secureLegacyVaultNotes() {
        if (!legacyVaultSecured.compareAndSet(false, true)) return
        withContext(Dispatchers.IO) {
            try {
                val plaintext = dao.getAllLockedNotesSnapshot().filter {
                    it.title.needsEncryption() || it.content.needsEncryption()
                }
                if (plaintext.isNotEmpty()) {
                    dao.updateNotes(plaintext.map { it.copy(title = it.title.protect(), content = it.content.protect()) })
                }
            } catch (_: Exception) {
                legacyVaultSecured.set(false) // retry on next subscription
            }
        }
    }

    private fun Flow<List<NoteEntity>>.toDomainList(): Flow<List<Note>> =
        map { list -> list.map { it.toDecryptedDomain() } }.flowOn(Dispatchers.Default)

    private fun Note.toProtectedEntity(): NoteEntity {
        val entity = toEntity()
        return if (isLocked) {
            entity.copy(title = title.protect(), content = content.protect())
        } else {
            entity
        }
    }

    private fun NoteEntity.toDecryptedDomain(): Note {
        val note = toDomain()
        if (!cipher.isEncrypted(title) && !cipher.isEncrypted(content)) return note
        // Undecryptable values (e.g. the Keystore key didn't survive a restore to a new device)
        // are surfaced as empty instead of leaking ciphertext into the UI.
        return note.copy(
            title = cipher.decrypt(title).orEmpty(),
            content = cipher.decrypt(content).orEmpty(),
        )
    }

    private fun String.needsEncryption(): Boolean = isNotEmpty() && !cipher.isEncrypted(this)

    private fun String.protect(): String = if (needsEncryption()) cipher.encrypt(this) else this

    private inline fun <T> runCatchingResult(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: Exception) {
        Result.failure(e)
    }
}
