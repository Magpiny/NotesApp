package com.magpiny.notafo.data.mapper

import com.magpiny.notafo.data.db.Converters
import com.magpiny.notafo.data.db.NoteEntity
import com.magpiny.notafo.domain.model.Note

private val converters = Converters()

/**
 * Maps [NoteEntity] to [Note] domain model.
 */
fun NoteEntity.toDomain(): Note = Note(
    id = id,
    title = title,
    content = content,
    createdAt = createdAt,
    updatedAt = updatedAt,
    color = color,
    isPinned = isPinned,
    isTrashed = isTrashed,
    isArchived = isArchived,
    isLocked = isLocked,
    labels = converters.toListString(labels),
    notebookId = notebookId,
    position = position
)

/**
 * Maps [Note] domain model to [NoteEntity].
 */
fun Note.toEntity(): NoteEntity = NoteEntity(
    id = id,
    title = title,
    content = content,
    createdAt = createdAt,
    updatedAt = updatedAt,
    color = color,
    isPinned = isPinned,
    isTrashed = isTrashed,
    isArchived = isArchived,
    isLocked = isLocked,
    labels = converters.fromListString(labels),
    notebookId = notebookId,
    position = position
)
