package com.magpiny.notafo.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Notes.
 */
@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE isTrashed = 0 AND isArchived = 0 AND isLocked = 0 ORDER BY isPinned DESC, position ASC, updatedAt DESC")
    fun getActiveNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isTrashed = 0 AND isArchived = 1 AND isLocked = 0 ORDER BY isPinned DESC, position ASC, updatedAt DESC")
    fun getArchivedNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isTrashed = 1 ORDER BY updatedAt DESC")
    fun getTrashedNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isTrashed = 0 AND isLocked = 1 ORDER BY updatedAt DESC")
    fun getLockedNotes(): Flow<List<NoteEntity>>

    /** One-shot read of every vault note (including trashed ones), used to encrypt legacy plaintext rows. */
    @Query("SELECT * FROM notes WHERE isLocked = 1")
    suspend fun getAllLockedNotesSnapshot(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNoteById(id: String): NoteEntity?

    /**
     * Inserts or updates a note **in place**.
     *
     * Do NOT use `OnConflictStrategy.REPLACE` here: SQLite implements REPLACE as DELETE + INSERT,
     * which fires `ON DELETE CASCADE` on `attachments` and silently wipes every attachment of the note.
     */
    @Upsert
    suspend fun upsertNote(note: NoteEntity)

    @Update
    suspend fun updateNote(note: NoteEntity)

    @Update
    suspend fun updateNotes(notes: List<NoteEntity>)

    @Query("SELECT labels FROM notes WHERE isTrashed = 0")
    fun getAllLabels(): Flow<List<String>>

    @Query("UPDATE notes SET isTrashed = 1, updatedAt = :timestamp WHERE id = :id")
    suspend fun moveToTrash(id: String, timestamp: Long)

    @Query("UPDATE notes SET isTrashed = 0, updatedAt = :timestamp WHERE id = :id")
    suspend fun restoreFromTrash(id: String, timestamp: Long)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNote(id: String)

    /**
     * Full-text search backed by the `notes_fts` FTS4 index.
     * [ftsQuery] must be a sanitized MATCH expression (see [FtsQuery.build]).
     */
    @Query(
        """
        SELECT notes.* FROM notes
        JOIN notes_fts ON notes.rowid = notes_fts.rowid
        WHERE notes_fts MATCH :ftsQuery
        AND notes.isTrashed = 0 AND notes.isLocked = 0
        ORDER BY notes.isPinned DESC, notes.updatedAt DESC
        """
    )
    fun searchNotesFts(ftsQuery: String): Flow<List<NoteEntity>>

    /**
     * Substring search fallback for scripts the FTS4 `simple` tokenizer cannot segment
     * (Chinese, Japanese, Korean).
     */
    @Query(
        """
        SELECT * FROM notes
        WHERE (title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%')
        AND isTrashed = 0 AND isLocked = 0
        ORDER BY isPinned DESC, updatedAt DESC
        """
    )
    fun searchNotesLike(query: String): Flow<List<NoteEntity>>

    @Query("SELECT id FROM notes WHERE isTrashed = 1 AND updatedAt < :threshold")
    suspend fun getOldTrashedNoteIds(threshold: Long): List<String>

    @Query("DELETE FROM notes WHERE isTrashed = 1 AND updatedAt < :threshold")
    suspend fun deleteOldTrashedNotes(threshold: Long)
}
