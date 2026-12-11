package com.magpiny.notafo.presentation.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.magpiny.notafo.core.*
import com.magpiny.notafo.core.security.VaultSession
import com.magpiny.notafo.domain.model.*
import com.magpiny.notafo.domain.usecase.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class EditorUiState(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val color: Long = 0xFFFFFFFFL,
    val isPinned: Boolean = false,
    val isLocked: Boolean = false,
    val labels: List<String> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val isLoading: Boolean = false,
    val wordCount: Int = 0,
    val charCount: Int = 0,
    val isRecording: Boolean = false,
    val isSpeaking: Boolean = false,
    val isAudioPlaying: Boolean = false,
    val ttsSpeed: Float = 1.0f,
    val recordingWaveform: List<Float> = emptyList()
)

sealed interface EditorUiEvent {
    data object NavigateBack : EditorUiEvent
    data class ShowSnackbar(val message: String) : EditorUiEvent
}

data class EditSession(val title: String, val content: String)

/** The user-editable fields that are persisted. Used to skip no-op saves. */
private data class NoteDraft(
    val title: String,
    val content: String,
    val color: Long,
    val isPinned: Boolean,
    val labels: List<String>,
)

private fun EditorUiState.toDraft() = NoteDraft(title, content, color, isPinned, labels)

/**
 * ViewModel managing the Note Editor, auto-saving, and undo/redo stacks.
 *
 * Saving always starts from the note as it was loaded ([persistedNote]) so that fields the
 * editor doesn't own (`isLocked`, `isArchived`, `createdAt`, `position`, `notebookId`) are
 * preserved. Opening a note just to read it never writes to the database.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class EditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getNoteByIdUseCase: GetNoteByIdUseCase,
    private val saveNoteUseCase: SaveNoteUseCase,
    private val moveNoteToTrashUseCase: MoveNoteToTrashUseCase,
    private val saveTaskUseCase: SaveTaskUseCase,
    private val linkTaskToNoteUseCase: LinkTaskToNoteUseCase,
    private val getTasksForNoteUseCase: GetTasksForNoteUseCase,
    private val getAttachmentsUseCase: GetAttachmentsUseCase,
    private val saveAttachmentUseCase: SaveAttachmentUseCase,
    private val deleteAttachmentUseCase: DeleteAttachmentUseCase,
    private val attachmentStorage: AttachmentStorage,
    private val audioRecorder: AudioRecorder,
    private val audioPlayer: AudioPlayer,
    private val ttsManager: TextToSpeechManager,
    private val vaultSession: VaultSession,
) : ViewModel() {

    private val noteId: String? = savedStateHandle.get<String>(ARG_NOTE_ID)?.takeIf { it.isNotBlank() }
    val isExistingNote = noteId != null

    /** True when the editor was opened from the Vault: new notes created here are locked. */
    private val openedFromVault: Boolean = savedStateHandle.get<Boolean>(ARG_VAULT) ?: false

    private val _uiState = MutableStateFlow(
        EditorUiState(id = noteId ?: UUID.randomUUID().toString(), isLocked = openedFromVault)
    )
    val uiState = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<EditorUiEvent>()
    val events = _events.asSharedFlow()

    private val undoStack = ArrayDeque<EditSession>()
    private val redoStack = ArrayDeque<EditSession>()

    private var lastPushedSession: EditSession? = null
    private var isUndoingRedoing = false
    private var currentRecordingFile: File? = null

    /** The note as it currently exists in the database (null for a brand-new, never-saved note). */
    private var persistedNote: Note? = null
    private var lastSavedDraft: NoteDraft? = null
    private val saveMutex = Mutex()
    private val createdAt = System.currentTimeMillis()

    /** Auto-save is suspended until an existing note has finished loading. */
    private var isReady = !isExistingNote

    init {
        loadNote()
        setupAutoSave()
        setupUndoRedo()
        observeAttachments()
        observeAudioPlayback()
        observeVaultLock()
    }

    private fun observeAudioPlayback() {
        audioPlayer.isPlaying.onEach { isPlaying ->
            _uiState.update { it.copy(isAudioPlaying = isPlaying) }
        }.launchIn(viewModelScope)

        audioPlayer.waveform.onEach { waveform ->
            if (_uiState.value.isAudioPlaying) {
                _uiState.update { it.copy(recordingWaveform = waveform) }
            }
        }.launchIn(viewModelScope)
    }

    /** Closes a vault note as soon as the vault re-locks (e.g. app was in the background too long). */
    private fun observeVaultLock() {
        vaultSession.isUnlocked
            .drop(1)
            .filter { unlocked -> !unlocked && _uiState.value.isLocked }
            .onEach {
                if (isReady) saveCurrentNote(_uiState.value)
                _events.emit(EditorUiEvent.NavigateBack)
            }
            .launchIn(viewModelScope)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeAttachments() {
        _uiState
            .map { it.id }
            .distinctUntilChanged()
            .flatMapLatest { id -> getAttachmentsUseCase(id) }
            .onEach { attachments ->
                _uiState.update { it.copy(attachments = attachments) }
            }
            .launchIn(viewModelScope)
    }

    private fun loadNote() {
        val id = noteId
        if (id == null) {
            pushUndoState("", "")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            getNoteByIdUseCase(id).onSuccess { note ->
                if (note.isLocked && !vaultSession.isUnlocked.value) {
                    // Defense in depth: vault notes are only viewable after authentication.
                    _events.emit(EditorUiEvent.NavigateBack)
                    return@onSuccess
                }
                val cleanContent = note.content.replace(RAW_IMAGE_MARKDOWN_REGEX, "").trimEnd()
                persistedNote = note
                _uiState.update {
                    it.copy(
                        id = note.id,
                        title = note.title,
                        content = cleanContent,
                        color = note.color,
                        isPinned = note.isPinned,
                        isLocked = note.isLocked,
                        labels = note.labels,
                        wordCount = countWords(cleanContent),
                        charCount = cleanContent.length,
                        isLoading = false
                    )
                }
                lastSavedDraft = _uiState.value.toDraft()
                pushUndoState(note.title, note.content)
                isReady = true
            }.onFailure {
                _events.emit(EditorUiEvent.ShowSnackbar("Failed to load note"))
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun setupAutoSave() {
        _uiState
            .map { it.toDraft() }
            .distinctUntilChanged()
            .debounce(Constants.DEBOUNCE_AUTO_SAVE_MS)
            .onEach { saveCurrentNote(_uiState.value) }
            .launchIn(viewModelScope)
    }

    private fun setupUndoRedo() {
        _uiState
            .debounce(UNDO_SNAPSHOT_DELAY_MS) // Push to undo stack after 1 second of inactivity
            .onEach { state ->
                if (!isUndoingRedoing) {
                    pushUndoState(state.title, state.content)
                }
            }
            .launchIn(viewModelScope)
    }

    fun onTitleChange(newTitle: String) {
        _uiState.update { it.copy(title = newTitle) }
    }

    fun onContentChange(newContent: String) {
        val oldContent = _uiState.value.content
        var finalContent = newContent

        // Auto-listing logic (basic implementation for typing at the end)
        if (newContent.length > oldContent.length && newContent.endsWith("\n")) {
            val lines = oldContent.split("\n")
            val lastLine = lines.lastOrNull() ?: ""

            when {
                // Empty list item - remove the marker and end the list
                lastLine == "- " || lastLine == "* " -> {
                    finalContent = oldContent.dropLast(2) + "\n"
                }
                // Bullet list continuation
                lastLine.startsWith("- ") -> {
                    finalContent = newContent + "- "
                }
                lastLine.startsWith("* ") -> {
                    finalContent = newContent + "* "
                }
                // Numbered list continuation
                else -> {
                    val match = Regex("^(\\d+)\\. ").find(lastLine)
                    if (match != null) {
                        if (lastLine == match.value) {
                            // Empty numbered item - remove and end
                            finalContent = oldContent.dropLast(match.value.length) + "\n"
                        } else {
                            val currentNumber = match.groupValues[1].toIntOrNull() ?: 1
                            finalContent = newContent + "${currentNumber + 1}. "
                        }
                    }
                }
            }
        }

        _uiState.update {
            it.copy(content = finalContent, wordCount = countWords(finalContent), charCount = finalContent.length)
        }
    }

    fun togglePin() {
        _uiState.update { it.copy(isPinned = !it.isPinned) }
    }

    fun onColorChange(newColor: Long) {
        _uiState.update { it.copy(color = newColor) }
    }

    fun addLabel(label: String) {
        val trimmed = label.trim()
        if (trimmed.isBlank()) return
        _uiState.update { state ->
            if (state.labels.contains(trimmed)) state else state.copy(labels = state.labels + trimmed)
        }
    }

    fun removeLabel(label: String) {
        _uiState.update { it.copy(labels = it.labels - label) }
    }

    private suspend fun ensureReady() {
        while (!isReady) {
            delay(50)
        }
    }

    /** Copies a picked image into app storage, then attaches it to the note. */
    fun addImage(sourceUri: String) {
        viewModelScope.launch {
            try {
                val path = attachmentStorage.importImage(sourceUri)
                attach(path, AttachmentType.IMAGE)
            } catch (e: Exception) {
                _events.emit(EditorUiEvent.ShowSnackbar("Failed to add image"))
            }
        }
    }

    private suspend fun attach(path: String, type: AttachmentType) {
        ensureReady()
        if (!saveCurrentNote(_uiState.value, force = true)) {
            attachmentStorage.delete(path)
            _events.emit(EditorUiEvent.ShowSnackbar("Failed to save attachment"))
            return
        }
        val targetNoteId = persistedNote?.id ?: _uiState.value.id
        val attachment = Attachment(
            id = UUID.randomUUID().toString(),
            noteId = targetNoteId,
            localPath = path,
            type = type,
            createdAt = System.currentTimeMillis()
        )
        saveAttachmentUseCase(attachment)
            .onSuccess {
                _uiState.update { state ->
                    if (state.attachments.any { it.id == attachment.id }) state
                    else state.copy(attachments = state.attachments + attachment)
                }
            }
            .onFailure {
                attachmentStorage.delete(path)
                _events.emit(EditorUiEvent.ShowSnackbar("Failed to save attachment"))
            }
    }

    fun deleteAttachment(attachment: Attachment) {
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(attachments = state.attachments.filterNot { it.id == attachment.id })
            }
            deleteAttachmentUseCase(attachment)
        }
    }

    fun startRecording() {
        try {
            val file = attachmentStorage.newAudioFile()
            currentRecordingFile = file
            audioRecorder.start(file)
            _uiState.update { it.copy(isRecording = true, recordingWaveform = emptyList()) }

            // Start amplitude tracking (bounded so long recordings don't grow memory unbounded)
            viewModelScope.launch {
                while (_uiState.value.isRecording) {
                    val amplitude = audioRecorder.getMaxAmplitude()
                    val normalized = (amplitude.toFloat() / 32767f).coerceIn(0f, 1f)
                    _uiState.update {
                        it.copy(recordingWaveform = (it.recordingWaveform + normalized).takeLast(MAX_WAVEFORM_POINTS))
                    }
                    delay(100)
                }
            }
        } catch (e: Exception) {
            currentRecordingFile?.delete()
            currentRecordingFile = null
            viewModelScope.launch {
                _events.emit(EditorUiEvent.ShowSnackbar("Failed to start recording"))
            }
        }
    }

    fun stopRecording() {
        val file = currentRecordingFile
        currentRecordingFile = null
        _uiState.update { it.copy(isRecording = false) }
        try {
            audioRecorder.stop()
            if (file != null) viewModelScope.launch { attach(file.absolutePath, AttachmentType.AUDIO) }
        } catch (e: Exception) {
            file?.delete()
            viewModelScope.launch {
                _events.emit(EditorUiEvent.ShowSnackbar("Failed to stop recording"))
            }
        }
    }

    fun stopPlayback() {
        audioPlayer.stop()
    }

    fun playAudio(attachment: Attachment) {
        val file = File(attachment.localPath)
        if (file.exists()) {
            audioPlayer.playFile(file)
        } else {
            viewModelScope.launch {
                _events.emit(EditorUiEvent.ShowSnackbar("Audio file not found"))
            }
        }
    }

    fun toggleReadAloud() {
        if (_uiState.value.isSpeaking) {
            ttsManager.stop()
            _uiState.update { it.copy(isSpeaking = false) }
        } else {
            val textToSpeak = "${_uiState.value.title}. ${_uiState.value.content}"
            if (textToSpeak.isNotBlank()) {
                ttsManager.speak(textToSpeak, _uiState.value.ttsSpeed)
                _uiState.update { it.copy(isSpeaking = true) }
            }
        }
    }

    fun onTtsSpeedChange(speed: Float) {
        _uiState.update { it.copy(ttsSpeed = speed) }
        val state = _uiState.value
        if (state.isSpeaking) {
            // Restart with new speed
            val textToSpeak = "${state.title}. ${state.content}"
            ttsManager.speak(textToSpeak, speed)
        }
    }

    private fun pushUndoState(title: String, content: String) {
        val session = EditSession(title, content)
        if (lastPushedSession == session) return

        if (!isUndoingRedoing) {
            redoStack.clear()
        }

        undoStack.addLast(session)
        lastPushedSession = session

        if (undoStack.size > Constants.MAX_UNDO_STACK_SIZE) {
            undoStack.removeFirst()
        }
    }

    fun undo() {
        if (undoStack.size > 1) {
            isUndoingRedoing = true
            val current = undoStack.removeLast()
            redoStack.addLast(current)

            val previous = undoStack.last()
            _uiState.update { it.copy(title = previous.title, content = previous.content) }
            lastPushedSession = previous
            isUndoingRedoing = false
        }
    }

    fun redo() {
        if (redoStack.isNotEmpty()) {
            isUndoingRedoing = true
            val next = redoStack.removeLast()
            undoStack.addLast(next)

            _uiState.update { it.copy(title = next.title, content = next.content) }
            lastPushedSession = next
            isUndoingRedoing = false
        }
    }

    fun saveAndExit() {
        viewModelScope.launch {
            if (isReady) saveCurrentNote(_uiState.value)
            _events.emit(EditorUiEvent.NavigateBack)
        }
    }

    fun archiveNote() {
        viewModelScope.launch {
            if (!isReady) return@launch
            val result = saveMutex.withLock {
                val note = buildNote(_uiState.value).copy(isArchived = true)
                saveNoteUseCase(note).onSuccess {
                    persistedNote = note
                    lastSavedDraft = _uiState.value.toDraft()
                }
            }
            result.onSuccess { _events.emit(EditorUiEvent.NavigateBack) }
                .onFailure { _events.emit(EditorUiEvent.ShowSnackbar("Failed to archive note")) }
        }
    }

    fun deleteNote() {
        viewModelScope.launch {
            if (persistedNote != null) moveNoteToTrashUseCase(_uiState.value.id)
            _events.emit(EditorUiEvent.NavigateBack)
        }
    }

    private suspend fun syncInlineTasks(content: String, noteId: String) {
        val taskRegex = Regex("- \\[([ x])] (.*)")
        val matches = taskRegex.findAll(content).toList()
        if (matches.isEmpty()) return

        val existingTasks = runCatching { getTasksForNoteUseCase(noteId).first() }.getOrDefault(emptyList())
        val existingTaskMap = existingTasks.associateBy { it.title.trim() }

        matches.forEach { match ->
            val isCompleted = match.groupValues[1] == "x"
            val title = match.groupValues[2].trim()
            if (title.isBlank()) return@forEach

            val newStatus = if (isCompleted) TaskStatus.COMPLETED else TaskStatus.TODO
            val existingTask = existingTaskMap[title]

            if (existingTask != null) {
                if (existingTask.status != newStatus) {
                    saveTaskUseCase(existingTask.copy(status = newStatus, updatedAt = System.currentTimeMillis()))
                }
            } else {
                val task = Task(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    description = "Linked from note: ${_uiState.value.title}",
                    status = newStatus,
                    priority = TaskPriority.MEDIUM,
                    dueDate = null,
                    position = 0,
                    projectId = null,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )

                saveTaskUseCase(task).onSuccess {
                    linkTaskToNoteUseCase(task.id, noteId)
                }
            }
        }
    }

    /** Builds the note to persist, starting from the stored note so unrelated fields are preserved. */
    private fun buildNote(state: EditorUiState): Note {
        val now = System.currentTimeMillis()
        val base = persistedNote ?: Note(
            id = state.id,
            title = "",
            content = "",
            createdAt = createdAt,
            updatedAt = now,
            color = state.color,
            isPinned = false,
            isTrashed = false,
            isArchived = false,
            isLocked = openedFromVault,
            labels = emptyList(),
            notebookId = null,
        )
        return base.copy(
            title = state.title,
            content = state.content,
            color = state.color,
            isPinned = state.isPinned,
            labels = state.labels,
            updatedAt = now,
        )
    }

    /**
     * Persists the current state. Returns true if the note exists in the database afterwards.
     * Skips the write when nothing changed (or when a new note is still empty) unless [force] is set.
     */
    private suspend fun saveCurrentNote(state: EditorUiState, force: Boolean = false): Boolean =
        saveMutex.withLock {
            if (!isReady) return@withLock false
            val draft = state.toDraft()
            val unchanged = draft == lastSavedDraft
            val isEmptyNewNote = persistedNote == null && state.title.isBlank() && state.content.isBlank()
            if (!force && (unchanged || isEmptyNewNote)) return@withLock persistedNote != null
            if (force && unchanged && persistedNote != null) return@withLock true

            val note = buildNote(state)
            saveNoteUseCase(note)
                .onSuccess {
                    persistedNote = note
                    lastSavedDraft = draft
                    syncInlineTasks(state.content, note.id)
                }
                .onFailure { _events.emit(EditorUiEvent.ShowSnackbar("Failed to save note")) }
                .isSuccess
        }

    private fun countWords(text: String): Int =
        if (text.isBlank()) 0 else text.trim().split(WHITESPACE).size

    override fun onCleared() {
        super.onCleared()
        // TextToSpeechManager is an app-wide singleton: stop, never shut it down from a screen.
        ttsManager.stop()
        if (_uiState.value.isRecording) {
            runCatching { audioRecorder.stop() }
        }
        // audioPlayer is intentionally not stopped to allow background playback.
    }

    companion object {
        const val ARG_NOTE_ID = "noteId"
        const val ARG_VAULT = "vault"
        private const val UNDO_SNAPSHOT_DELAY_MS = 1000L
        private const val MAX_WAVEFORM_POINTS = 200
        private val WHITESPACE = "\\s+".toRegex()
        private val RAW_IMAGE_MARKDOWN_REGEX = Regex("\n?!\\[image\\]\\(file://.*?\\)\n?")
    }
}
