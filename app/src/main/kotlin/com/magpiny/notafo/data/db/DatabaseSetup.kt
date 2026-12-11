package com.magpiny.notafo.data.db

import android.util.Log
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Central registry of schema migrations.
 *
 * Schemas are exported to `app/schemas/` by the Room Gradle plugin. When bumping
 * [NoteDatabase] version, add either an `@AutoMigration` on the database or a manual
 * [Migration] here, and cover it with a `MigrationTestHelper` test in `androidTest`.
 */
object DatabaseMigrations {
    val ALL: Array<Migration> = emptyArray()
}

/**
 * Makes sure the external-content FTS index (`notes_fts`) is in sync with `notes`.
 *
 * Room keeps the index up to date via triggers, but rows written before the FTS table existed
 * (or restored from an old backup) were never indexed. Comparing row counts is cheap, so we
 * only pay for a full `rebuild` when the index is actually out of sync.
 */
object FtsIntegrityCallback : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        try {
            db.query(
                "SELECT (SELECT COUNT(*) FROM notes) - (SELECT COUNT(*) FROM notes_fts_docsize)"
            ).use { cursor ->
                if (cursor.moveToFirst() && cursor.getLong(0) != 0L) {
                    db.execSQL("INSERT INTO notes_fts(notes_fts) VALUES('rebuild')")
                }
            }
        } catch (e: Exception) {
            Log.w("FtsIntegrityCallback", "Unable to verify FTS index", e)
        }
    }
}
