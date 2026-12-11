package com.magpiny.notafo.presentation.trash

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.magpiny.notafo.R
import com.magpiny.notafo.core.dimensions
import com.magpiny.notafo.presentation.components.EmptyState
import com.magpiny.notafo.presentation.home.NoteCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    onNavigateBack: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Trash") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (state.notes.isNotEmpty()) {
                        IconButton(onClick = viewModel::emptyTrash) {
                            Icon(Icons.Default.DeleteForever, contentDescription = "Empty Trash")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (state.isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (state.notes.isEmpty()) {
            EmptyState(
                icon = Icons.Default.Delete,
                title = "Trash is Empty",
                message = "Deleted notes will appear here before permanent deletion.",
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                contentPadding = PaddingValues(MaterialTheme.dimensions.paddingMedium),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.dimensions.paddingSmall),
                verticalItemSpacing = MaterialTheme.dimensions.paddingSmall,
                modifier = Modifier.padding(padding).fillMaxSize()
            ) {
                items(state.notes, key = { it.id }) { note ->
                    NoteCard(
                        note = if (note.isLocked) note.copy(title = "🔒 Vault note") else note,
                        onClick = { },
                        onCopy = { },
                        onLock = { },
                        onDelete = { viewModel.deletePermanently(note) },
                        onArchive = { viewModel.restoreNote(note) },
                        onMoveUp = null,
                        onMoveDown = null
                    )
                }
            }
        }
    }
}
