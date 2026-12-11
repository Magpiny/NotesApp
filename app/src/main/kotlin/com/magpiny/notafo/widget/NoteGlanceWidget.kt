package com.magpiny.notafo.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.magpiny.notafo.MainActivity
import com.magpiny.notafo.R
import com.magpiny.notafo.domain.repository.NoteRepository
import com.magpiny.notafo.presentation.LaunchRequest
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first

/** Lightweight projection of a note for the widget. Vault notes are never included. */
data class WidgetNote(val id: String, val title: String)

@EntryPoint
@InstallIn(SingletonComponent::class)
interface NoteWidgetEntryPoint {
    fun noteRepository(): NoteRepository
}

/**
 * Home screen widget: a "New note" shortcut plus the most recent (non-vault) notes.
 * Refreshed by [NoteWidgetUpdater] whenever the visible notes change.
 */
class NoteGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = EntryPointAccessors
            .fromApplication(context.applicationContext, NoteWidgetEntryPoint::class.java)
            .noteRepository()

        val notes = runCatching { repository.getActiveNotes().first() }
            .getOrDefault(emptyList())
            .toWidgetNotes()

        provideContent {
            GlanceTheme {
                WidgetContent(context, notes)
            }
        }
    }

    @Composable
    private fun WidgetContent(context: Context, notes: List<WidgetNote>) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(16.dp)
                .padding(12.dp)
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = context.getString(R.string.app_name),
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    ),
                    modifier = GlanceModifier.defaultWeight(),
                )
                Text(
                    text = "+ " + context.getString(R.string.new_note),
                    style = TextStyle(color = GlanceTheme.colors.onPrimary, fontWeight = FontWeight.Medium),
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.primary)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .clickable(actionStartActivity(newNoteIntent(context))),
                )
            }

            Spacer(GlanceModifier.height(8.dp))

            if (notes.isEmpty()) {
                Text(
                    text = context.getString(R.string.widget_empty),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                )
            } else {
                LazyColumn {
                    items(notes, itemId = { it.id.hashCode().toLong() }) { note ->
                        Column {
                            Text(
                                text = note.title,
                                maxLines = 1,
                                style = TextStyle(color = GlanceTheme.colors.onSecondaryContainer),
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .background(GlanceTheme.colors.secondaryContainer)
                                    .cornerRadius(8.dp)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .clickable(actionStartActivity(openNoteIntent(context, note.id))),
                            )
                            Spacer(GlanceModifier.height(4.dp))
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val MAX_NOTES = 5

        fun newNoteIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).setAction(LaunchRequest.ACTION_NEW_NOTE)

        fun openNoteIntent(context: Context, noteId: String): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(LaunchRequest.ACTION_OPEN_NOTE)
                .putExtra(LaunchRequest.EXTRA_NOTE_ID, noteId)
    }
}

/** Maps notes to widget rows: vault notes excluded, untitled notes fall back to their first line. */
internal fun List<com.magpiny.notafo.domain.model.Note>.toWidgetNotes(): List<WidgetNote> =
    asSequence()
        .filter { !it.isLocked && !it.isTrashed && !it.isArchived }
        .mapNotNull { note ->
            val label = note.title.ifBlank { note.content.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty() }
                .trim()
            if (label.isEmpty()) null else WidgetNote(note.id, label)
        }
        .take(NoteGlanceWidget.MAX_NOTES)
        .toList()

class NoteGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NoteGlanceWidget()
}
