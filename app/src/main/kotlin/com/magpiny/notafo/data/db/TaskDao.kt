package com.magpiny.notafo.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    // Tasks
    @Transaction
    @Query("SELECT * FROM tasks ORDER BY position ASC")
    fun getAllTasks(): Flow<List<TaskWithSubtasks>>

    @Transaction
    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTaskById(id: String): TaskWithSubtasks?

    @Upsert
    suspend fun insertTask(task: TaskEntity)

    @Upsert
    suspend fun insertSubtask(subtask: SubtaskEntity)

    @Query("DELETE FROM subtasks WHERE taskId = :taskId")
    suspend fun deleteSubtasksForTask(taskId: String)

    @Query("DELETE FROM subtasks WHERE taskId = :taskId AND id NOT IN (:keepIds)")
    suspend fun deleteSubtasksExcept(taskId: String, keepIds: List<String>)

    /**
     * Atomically saves a task and makes its subtasks match [subtasks] exactly
     * (new ones inserted, edited ones updated, removed ones deleted).
     */
    @Transaction
    suspend fun upsertTaskWithSubtasks(task: TaskEntity, subtasks: List<SubtaskEntity>) {
        insertTask(task)
        if (subtasks.isEmpty()) {
            deleteSubtasksForTask(task.id)
        } else {
            deleteSubtasksExcept(task.id, subtasks.map { it.id })
            subtasks.forEach { insertSubtask(it) }
        }
    }

    @Update
    suspend fun updateTask(task: TaskEntity)

    @Update
    suspend fun updateTasks(tasks: List<TaskEntity>)

    @Delete
    suspend fun deleteTask(task: TaskEntity)

    // Projects
    @Query("SELECT * FROM projects")
    fun getAllProjects(): Flow<List<ProjectEntity>>

    // Upsert (not REPLACE) so re-saving a project doesn't SET NULL every task's projectId.
    @Upsert
    suspend fun insertProject(project: ProjectEntity)

    // Focus Sessions
    @Insert
    suspend fun insertFocusSession(session: FocusSessionEntity)

    @Query("SELECT COUNT(*) FROM focus_sessions WHERE isBreak = 0 AND startTime >= :since")
    fun getFocusSessionCount(since: Long): Flow<Int>

    // Links (Bi-directional linking)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTaskNoteLink(ref: TaskNoteCrossRef)

    @Delete
    suspend fun deleteTaskNoteLink(ref: TaskNoteCrossRef)

    @Query("""
        SELECT notes.* FROM notes
        JOIN task_note_cross_ref ON notes.id = task_note_cross_ref.noteId
        WHERE task_note_cross_ref.taskId = :taskId
        AND notes.isLocked = 0
    """)
    fun getNotesForTask(taskId: String): Flow<List<NoteEntity>>

    @Transaction
    @Query("""
        SELECT tasks.* FROM tasks
        JOIN task_note_cross_ref ON tasks.id = task_note_cross_ref.taskId
        WHERE task_note_cross_ref.noteId = :noteId
    """)
    fun getTasksForNote(noteId: String): Flow<List<TaskWithSubtasks>>

    @Transaction
    @Query("""
        SELECT * FROM tasks 
        WHERE (title LIKE '%' || :query || '%' OR description LIKE '%' || :query || '%')
        AND status != 'CANCELLED'
        ORDER BY updatedAt DESC
    """)
    fun searchTasks(query: String): Flow<List<TaskWithSubtasks>>
}
