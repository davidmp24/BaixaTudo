package com.baixatube.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.baixatube.app.core.database.DownloadEntity
import com.baixatube.app.core.database.DownloadMode
import com.baixatube.app.core.database.DownloadStatus
import com.baixatube.app.core.player.PlayerState
import com.baixatube.app.ui.theme.AccentTeal
import com.baixatube.app.ui.theme.PrimaryRed
import java.io.File

private enum class LibraryFilter(val label: String) {
    ALL("Todos"),
    MP3("MP3"),
    VIDEO("Vídeos"),
    CUTS("Cortes")
}

@Composable
fun LibraryScreen(
    downloads: List<DownloadEntity>,
    playerState: PlayerState,
    isUpdatingEngine: Boolean,
    engineMessage: String?,
    onPlayAudio: (String, String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onStopPlayer: () -> Unit,
    onOpenCutter: (String, String) -> Unit,
    onOpenSticker: (String, String) -> Unit,
    onDelete: (DownloadEntity) -> Unit,
    onUpdateEngine: () -> Unit,
    onDismissEngineMessage: () -> Unit
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }

    val completed = remember(downloads, filter) {
        downloads.filter { it.status == DownloadStatus.COMPLETED }.filter { item ->
            when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.MP3 -> item.audioPath != null && item.mode != DownloadMode.AUDIO_CUT
                LibraryFilter.VIDEO -> item.videoPath != null
                LibraryFilter.CUTS -> item.mode == DownloadMode.AUDIO_CUT
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Biblioteca",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${completed.size} itens salvos",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(
                onClick = onUpdateEngine,
                enabled = !isUpdatingEngine,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                if (isUpdatingEngine) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("Atualizar Extrator", style = MaterialTheme.typography.labelSmall)
            }
        }

        engineMessage?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = AccentTeal.copy(alpha = 0.16f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(msg, color = AccentTeal, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismissEngineMessage, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Fechar", tint = AccentTeal)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LibraryFilter.entries.forEach { itemFilter ->
                FilterChip(
                    selected = filter == itemFilter,
                    onClick = { filter = itemFilter },
                    label = { Text(itemFilter.label) }
                )
            }
        }

        if (playerState.currentUri != null) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = PrimaryRed.copy(alpha = 0.18f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = PrimaryRed)
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playerState.currentTitle,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${formatMs(playerState.positionMs)} / ${formatMs(playerState.durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onTogglePlayPause) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause"
                        )
                    }
                    IconButton(onClick = onStopPlayer) {
                        Icon(Icons.Default.Close, contentDescription = "Parar")
                    }
                }
            }
        }

        if (completed.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Nenhuma mídia concluída ainda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(completed, key = { it.id }) { item ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    if (item.author.isNotBlank()) append("${item.author} • ")
                                    append(formatDuration(item.durationSeconds))
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                item.audioPath?.let { audio ->
                                    FilledTonalButton(
                                        onClick = { onPlayAudio(audio, item.title) },
                                        contentPadding = PaddingValues(horizontal = 10.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("MP3", style = MaterialTheme.typography.labelSmall)
                                    }
                                    FilledTonalButton(
                                        onClick = { onOpenCutter(audio, item.title) },
                                        contentPadding = PaddingValues(horizontal = 10.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Cortar", style = MaterialTheme.typography.labelSmall)
                                    }
                                }

                                item.videoPath?.let { video ->
                                    FilledTonalButton(
                                        onClick = {
                                            runCatching {
                                                val uri = if (video.startsWith("content://")) {
                                                    Uri.parse(video)
                                                } else {
                                                    FileProvider.getUriForFile(
                                                        context,
                                                        "${context.packageName}.fileprovider",
                                                        File(video)
                                                    )
                                                }
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(uri, "video/mp4")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(intent)
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp)
                                    ) {
                                        Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Vídeo", style = MaterialTheme.typography.labelSmall)
                                    }
                                    FilledTonalButton(
                                        onClick = { onOpenSticker(video, item.title) },
                                        contentPadding = PaddingValues(horizontal = 10.dp)
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Figurinha", style = MaterialTheme.typography.labelSmall)
                                    }
                                }

                                Spacer(Modifier.weight(1f))

                                val hasAudio = item.audioPath != null
                                val hasVideo = item.videoPath != null
                                if (hasAudio || hasVideo) {
                                    var shareMenuOpen by remember(item.id) { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = {
                                            if (hasAudio && hasVideo) {
                                                shareMenuOpen = true
                                            } else if (hasVideo) {
                                                shareMediaFile(context, item.videoPath!!, "video/mp4", item.title)
                                            } else if (hasAudio) {
                                                shareMediaFile(context, item.audioPath!!, "audio/mpeg", item.title)
                                            }
                                        }) {
                                            Icon(
                                                Icons.Default.Share,
                                                contentDescription = "Compartilhar",
                                                tint = AccentTeal
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = shareMenuOpen,
                                            onDismissRequest = { shareMenuOpen = false }
                                        ) {
                                            item.videoPath?.let { vPath ->
                                                DropdownMenuItem(
                                                    text = { Text("Compartilhar Vídeo (MP4)") },
                                                    leadingIcon = { Icon(Icons.Default.Movie, contentDescription = null) },
                                                    onClick = {
                                                        shareMenuOpen = false
                                                        shareMediaFile(context, vPath, "video/mp4", item.title)
                                                    }
                                                )
                                            }
                                            item.audioPath?.let { aPath ->
                                                DropdownMenuItem(
                                                    text = { Text("Compartilhar Áudio (MP3)") },
                                                    leadingIcon = { Icon(Icons.Default.MusicNote, contentDescription = null) },
                                                    onClick = {
                                                        shareMenuOpen = false
                                                        shareMediaFile(context, aPath, "audio/mpeg", item.title)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                IconButton(onClick = { onDelete(item) }) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Remover",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shareMediaFile(
    context: android.content.Context,
    pathOrUri: String,
    mimeType: String,
    title: String
) {
    runCatching {
        val uri = if (pathOrUri.startsWith("content://")) {
            Uri.parse(pathOrUri)
        } else {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                File(pathOrUri)
            )
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartilhar \"$title\""))
    }
}
