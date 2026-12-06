package com.baixatube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.baixatube.app.core.database.DownloadEntity
import com.baixatube.app.core.database.DownloadMode
import com.baixatube.app.core.database.DownloadStatus
import com.baixatube.app.ui.DownloadUiState
import com.baixatube.app.ui.theme.AccentTeal
import com.baixatube.app.ui.theme.PrimaryRed
import com.baixatube.app.ui.theme.SecondaryAmber

@Composable
fun DownloadScreen(
    uiState: DownloadUiState,
    downloads: List<DownloadEntity>,
    onUrlChange: (String) -> Unit,
    onAnalyze: () -> Unit,
    onModeSelect: (DownloadMode) -> Unit,
    onQualitySelect: (Int) -> Unit,
    onBitrateSelect: (Int) -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: (DownloadEntity) -> Unit,
    onAcceptClipboard: () -> Unit,
    onDismissClipboard: () -> Unit,
    onOpenCutter: (String, String) -> Unit,
    onOpenInAppBrowser: (String?) -> Unit,
    onCloseInAppBrowser: () -> Unit,
    onSyncBrowserCookies: () -> Unit,
    onDownloadSniffedMedia: (SniffedMedia) -> Unit,
    onExtractFromBrowserPage: (String) -> Unit,
    onClearBrowserSessions: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    uiState.browserInitialUrl?.let { initialUrl ->
        InAppBrowserDialog(
            initialUrl = initialUrl,
            userAgent = uiState.browserUserAgent,
            onSyncCookies = onSyncBrowserCookies,
            onDownloadSniffedMedia = onDownloadSniffedMedia,
            onExtractCurrentPage = onExtractFromBrowserPage,
            onDismiss = onCloseInAppBrowser
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Baixar Vídeo + Converter MP3",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "YouTube, Instagram, TikTok, Facebook, Kwai, X e +1000 sites",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = { onOpenInAppBrowser(null) },
                    shape = RoundedCornerShape(12.dp),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            tint = AccentTeal,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        val connectedText = if (uiState.connectedNetworks.isNotEmpty()) {
                            "Navegador (${uiState.connectedNetworks.joinToString(", ")})"
                        } else {
                            "Abrir Navegador / Login Redes"
                        }
                        Text(
                            text = connectedText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.connectedNetworks.isNotEmpty()) AccentTeal else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )

                if (uiState.connectedNetworks.isNotEmpty()) {
                    TextButton(
                        onClick = onClearBrowserSessions,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Sair", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = uiState.urlInput,
                onValueChange = onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Cole o link do vídeo aqui") },
                placeholder = { Text("https://...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                trailingIcon = {
                    Row {
                        if (uiState.urlInput.isNotEmpty()) {
                            IconButton(onClick = { onUrlChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Limpar")
                            }
                        }
                        IconButton(onClick = {
                            clipboard.getText()?.text?.let { onUrlChange(it) }
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Colar")
                        }
                    }
                }
            )
        }

        uiState.clipboardSuggestion?.let { suggestedUrl ->
            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = null,
                                tint = AccentTeal,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Link copiado detectado",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = suggestedUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onDismissClipboard,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("Dispensar")
                            }
                            Spacer(Modifier.width(6.dp))
                            Button(
                                onClick = onAcceptClipboard,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Analisar")
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onAnalyze,
                    enabled = !uiState.isExtracting && uiState.urlInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (uiState.isExtracting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Analisando...")
                    } else {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Analisar Link")
                    }
                }

                Button(
                    onClick = onStartDownload,
                    enabled = uiState.urlInput.isNotBlank() || uiState.preview != null,
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Baixar Agora")
                }
            }
        }

        uiState.extractError?.let { error ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = PrimaryRed.copy(alpha = 0.16f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = error,
                            color = PrimaryRed,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(
                            onClick = { onOpenInAppBrowser(uiState.urlInput) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Abrir no Navegador (Login / Capturar)")
                        }
                    }
                }
            }
        }

        if (uiState.isExtracting && uiState.preview == null) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 88.dp, height = 52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Carregando miniatura do vídeo...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Identificando título e formatos",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        uiState.preview?.let { meta ->
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (meta.thumbnailUrl.isNotBlank()) {
                            AsyncImage(
                                model = meta.thumbnailUrl,
                                contentDescription = meta.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 96.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(width = 96.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Movie, contentDescription = null)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = meta.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${meta.author} • ${formatDuration(meta.durationSeconds)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Modo de Download",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModeChip(
                            label = "Vídeo + MP3",
                            selected = uiState.selectedMode == DownloadMode.SIMULTANEOUS,
                            onClick = { onModeSelect(DownloadMode.SIMULTANEOUS) },
                            modifier = Modifier.weight(1.25f)
                        )
                        ModeChip(
                            label = "Só Vídeo",
                            selected = uiState.selectedMode == DownloadMode.VIDEO_ONLY,
                            onClick = { onModeSelect(DownloadMode.VIDEO_ONLY) },
                            modifier = Modifier.weight(1f)
                        )
                        ModeChip(
                            label = "Só MP3",
                            selected = uiState.selectedMode == DownloadMode.MP3_ONLY,
                            onClick = { onModeSelect(DownloadMode.MP3_ONLY) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (uiState.selectedMode != DownloadMode.MP3_ONLY) {
                        val qualities = uiState.preview?.availableQualities ?: listOf(1080, 720, 480, 360)
                        Text(
                            text = "Qualidade do Vídeo",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            qualities.take(4).forEach { q ->
                                FilterChip(
                                    selected = uiState.selectedQuality == q,
                                    onClick = { onQualitySelect(q) },
                                    label = { Text("${q}p") }
                                )
                            }
                        }
                    }

                    if (uiState.selectedMode != DownloadMode.VIDEO_ONLY) {
                        Text(
                            text = "Qualidade do MP3",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(128, 192, 320).forEach { br ->
                                FilterChip(
                                    selected = uiState.selectedBitrate == br,
                                    onClick = { onBitrateSelect(br) },
                                    label = { Text("${br} kbps") }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (downloads.isNotEmpty()) {
            item {
                Text(
                    text = "Fila e Recentes",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(downloads.take(8), key = { it.id }) { item ->
                DownloadTaskCard(
                    item = item,
                    onCancelDownload = onCancelDownload,
                    onOpenCutter = onOpenCutter
                )
            }
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium
            )
        }
    )
}

@Composable
private fun DownloadTaskCard(
    item: DownloadEntity,
    onCancelDownload: (DownloadEntity) -> Unit,
    onOpenCutter: (String, String) -> Unit
) {
    val isInProgress = item.status == DownloadStatus.QUEUED ||
        item.status == DownloadStatus.EXTRACTING ||
        item.status == DownloadStatus.DOWNLOADING_VIDEO ||
        item.status == DownloadStatus.CONVERTING_MP3

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val badgeText = when (item.mode) {
                    DownloadMode.SIMULTANEOUS -> "MP4 + MP3"
                    DownloadMode.VIDEO_ONLY -> "MP4"
                    DownloadMode.MP3_ONLY -> "MP3"
                    DownloadMode.AUDIO_CUT -> "CORTE"
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentTeal,
                    modifier = Modifier
                        .background(AccentTeal.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                if (isInProgress) {
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = { onCancelDownload(item) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancelar download",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            val statusLabel = when (item.status) {
                DownloadStatus.QUEUED -> "Na fila..."
                DownloadStatus.EXTRACTING -> "Extraindo informações..."
                DownloadStatus.DOWNLOADING_VIDEO -> "Baixando vídeo (${item.progress}%)"
                DownloadStatus.CONVERTING_MP3 -> "Convertendo para MP3 (${item.progress}%)"
                DownloadStatus.COMPLETED -> "Concluído"
                DownloadStatus.FAILED -> "Falhou: ${item.errorMessage ?: "Erro"}"
                DownloadStatus.CANCELLED -> "Cancelado"
            }

            Text(
                text = statusLabel,
                style = MaterialTheme.typography.bodySmall,
                color = when (item.status) {
                    DownloadStatus.FAILED -> PrimaryRed
                    DownloadStatus.COMPLETED -> AccentTeal
                    DownloadStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> SecondaryAmber
                }
            )

            if (isInProgress) {
                LinearProgressIndicator(
                    progress = { (item.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            if (item.status == DownloadStatus.COMPLETED && item.audioPath != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { onOpenCutter(item.audioPath, item.title) }) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cortar este MP3")
                    }
                }
            }
        }
    }
}

fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "--:--"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
