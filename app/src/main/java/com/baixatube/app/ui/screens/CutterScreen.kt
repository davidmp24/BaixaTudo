package com.baixatube.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baixatube.app.core.media.AudioCutMode
import com.baixatube.app.core.player.PlayerState
import com.baixatube.app.ui.CutterUiState
import com.baixatube.app.ui.theme.AccentTeal
import com.baixatube.app.ui.theme.PrimaryRed
import com.baixatube.app.ui.theme.SecondaryAmber

@Composable
fun CutterScreen(
    uiState: CutterUiState,
    playerState: PlayerState,
    onPickFile: (Uri, String) -> Unit,
    onRangeChange: (Long, Long) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomScaleChange: (Float, Float) -> Unit,
    onPanWindow: (Int) -> Unit,
    onPanByMs: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleLoop: () -> Unit,
    onCutModeChange: (AudioCutMode) -> Unit,
    onToggleFadeIn: () -> Unit,
    onToggleFadeOut: () -> Unit,
    onBitrateChange: (Int) -> Unit,
    onOutputNameChange: (String) -> Unit,
    onExecuteCut: () -> Unit,
    onApproveCut: () -> Unit,
    onDiscardCut: () -> Unit
) {
    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onPickFile(uri, uri.lastPathSegment ?: "audio_selecionado")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Editor e Cortador de MP3",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Corte qualquer faixa em pontos exatos com zoom e prévia antes de salvar",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedButton(
            onClick = { audioPicker.launch(arrayOf("audio/*")) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.AudioFile, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (uiState.sourceTitle.isBlank()) "Selecionar Áudio do Celular"
                else "Trocar Áudio (${uiState.sourceTitle})",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (uiState.isLoadingAudio) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text("Analisando forma de onda do áudio...", style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (uiState.pendingCutFile != null) {
            // Etapa de Aprovação: exibe apenas o novo áudio cortado
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Aprovação do Novo Áudio",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = AccentTeal
                            )
                            Text(
                                text = "${uiState.pendingCutName}.mp3 • ${formatMs(uiState.pendingCutDurationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "PRÉVIA",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentTeal,
                            modifier = Modifier
                                .background(AccentTeal.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    WaveformView(
                        bars = uiState.pendingCutWaveform,
                        durationMs = uiState.pendingCutDurationMs,
                        viewStartMs = 0L,
                        viewEndMs = uiState.pendingCutDurationMs,
                        startMs = 0L,
                        endMs = uiState.pendingCutDurationMs,
                        playheadMs = playerState.positionMs,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(78.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatMs(playerState.positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = SecondaryAmber
                        )
                        Text(
                            text = formatMs(uiState.pendingCutDurationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = onTogglePlay,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (playerState.isPlaying) "Pausar Prévia do Corte" else "Ouvir Apenas o Corte")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDiscardCut,
                            enabled = !uiState.isProcessing,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ajustar")
                        }
                        Button(
                            onClick = onApproveCut,
                            enabled = !uiState.isProcessing,
                            modifier = Modifier.weight(1.3f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Aprovar e Salvar MP3", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else if (uiState.sourceFile != null) {
            val viewStart = uiState.viewStartMs.coerceIn(0L, uiState.durationMs)
            val viewEnd = uiState.viewEndMs.coerceIn((viewStart + 500L).coerceAtMost(uiState.durationMs), uiState.durationMs)

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Barra de Zoom da Ilha de Edição
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalIconButton(
                                onClick = onZoomOut,
                                enabled = uiState.zoomLevel > 1f,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.ZoomOut, contentDescription = "Diminuir zoom", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "Zoom ${uiState.zoomLevel.toInt()}x",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentTeal
                            )
                            FilledTonalIconButton(
                                onClick = onZoomIn,
                                enabled = uiState.zoomLevel < 16f,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.ZoomIn, contentDescription = "Aumentar zoom", modifier = Modifier.size(18.dp))
                            }
                        }

                        if (uiState.zoomLevel > 1f) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilledTonalIconButton(
                                    onClick = { onPanWindow(-1) },
                                    enabled = viewStart > 0L,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.ChevronLeft, contentDescription = "Mover para trás", modifier = Modifier.size(18.dp))
                                }
                                Text(
                                    text = "${formatMs(viewStart)} - ${formatMs(viewEnd)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalIconButton(
                                    onClick = { onPanWindow(1) },
                                    enabled = viewEnd < uiState.durationMs,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Mover para frente", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    val currentZoom by rememberUpdatedState(uiState.zoomLevel)
                    val currentViewStart by rememberUpdatedState(viewStart)
                    val currentViewEnd by rememberUpdatedState(viewEnd)

                    WaveformView(
                        bars = uiState.waveform,
                        durationMs = uiState.durationMs,
                        viewStartMs = viewStart,
                        viewEndMs = viewEnd,
                        startMs = uiState.startMs,
                        endMs = uiState.endMs,
                        playheadMs = playerState.positionMs,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp)
                            .pointerInput(uiState.durationMs) {
                                detectTapGestures { offset ->
                                    val span = (currentViewEnd - currentViewStart).coerceAtLeast(1L)
                                    val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val targetMs = currentViewStart + (span * ratio).toLong()
                                    onSeek(targetMs)
                                }
                            }
                            .pointerInput(uiState.durationMs) {
                                detectTransformGestures { centroid, pan, zoom, _ ->
                                    val span = (currentViewEnd - currentViewStart).coerceAtLeast(1L)
                                    if (zoom != 1f) {
                                        val focusRatio = (centroid.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        onZoomScaleChange(currentZoom * zoom, focusRatio)
                                    }
                                    if (pan.x != 0f && size.width > 0) {
                                        if (currentZoom > 1.02f) {
                                            val deltaMs = ((-pan.x / size.width.toFloat()) * span).toLong()
                                            onPanByMs(deltaMs)
                                        } else {
                                            val ratio = (centroid.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            onSeek(currentViewStart + (span * ratio).toLong())
                                        }
                                    }
                                }
                            }
                    )

                    Text(
                        text = "Pinça com 2 dedos para zoom • Arraste na onda para navegar/posicionar",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val sliderMin = viewStart.toFloat()
                    val sliderMax = viewEnd.coerceAtLeast(viewStart + 500L).toFloat()
                    val clampedStart = uiState.startMs.toFloat().coerceIn(sliderMin, sliderMax)
                    val clampedEnd = uiState.endMs.toFloat().coerceIn(clampedStart, sliderMax)

                    RangeSlider(
                        value = clampedStart..clampedEnd,
                        onValueChange = { range ->
                            onRangeChange(range.start.toLong(), range.endInclusive.toLong())
                        },
                        valueRange = sliderMin..sliderMax
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Início: ${formatMs(uiState.startMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentTeal
                        )
                        Text(
                            text = "Trecho: ${formatMs((uiState.endMs - uiState.startMs).coerceAtLeast(0L))}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Fim: ${formatMs(uiState.endMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = PrimaryRed
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { onRangeChange(uiState.startMs - 1000L, uiState.endMs) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("-1s Início", style = MaterialTheme.typography.labelSmall) }

                        FilledTonalButton(
                            onClick = { onRangeChange(uiState.startMs + 1000L, uiState.endMs) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("+1s Início", style = MaterialTheme.typography.labelSmall) }

                        FilledTonalButton(
                            onClick = { onRangeChange(uiState.startMs, uiState.endMs - 1000L) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("-1s Fim", style = MaterialTheme.typography.labelSmall) }

                        FilledTonalButton(
                            onClick = { onRangeChange(uiState.startMs, uiState.endMs + 1000L) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("+1s Fim", style = MaterialTheme.typography.labelSmall) }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onTogglePlay,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (playerState.isPlaying) "Pausar" else "Ouvir Trecho")
                        }

                        OutlinedButton(
                            onClick = { onSeek(uiState.startMs) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Replay, contentDescription = "Ir ao início")
                        }

                        FilterChip(
                            selected = uiState.loopSelection,
                            onClick = onToggleLoop,
                            label = { Text("Loop") }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onRangeChange(playerState.positionMs, uiState.endMs) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Marcar Início Aqui", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { onRangeChange(uiState.startMs, playerState.positionMs) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Marcar Fim Aqui", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Modo de Corte", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = uiState.cutMode == AudioCutMode.KEEP_SELECTION,
                            onClick = { onCutModeChange(AudioCutMode.KEEP_SELECTION) },
                            label = { Text("Manter Seleção") }
                        )
                        FilterChip(
                            selected = uiState.cutMode == AudioCutMode.REMOVE_SELECTION,
                            onClick = { onCutModeChange(AudioCutMode.REMOVE_SELECTION) },
                            label = { Text("Remover Meio") }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = uiState.fadeIn,
                            onClick = onToggleFadeIn,
                            label = { Text("Fade In") }
                        )
                        FilterChip(
                            selected = uiState.fadeOut,
                            onClick = onToggleFadeOut,
                            label = { Text("Fade Out") }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(128, 192, 320).forEach { br ->
                            FilterChip(
                                selected = uiState.bitrateKbps == br,
                                onClick = { onBitrateChange(br) },
                                label = { Text("${br}k") }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = uiState.outputName,
                        onValueChange = onOutputNameChange,
                        label = { Text("Nome do arquivo MP3 final") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Button(
                        onClick = onExecuteCut,
                        enabled = !uiState.isProcessing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (uiState.isProcessing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Gerando prévia do corte...")
                        } else {
                            Icon(Icons.Default.ContentCut, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Cortar e Salvar MP3")
                        }
                    }
                }
            }
        } else {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = AccentTeal,
                        modifier = Modifier.size(42.dp)
                    )
                    Text(
                        "Nenhum áudio carregado",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Selecione um arquivo acima ou toque em \"Cortar MP3\" em qualquer música da sua Biblioteca.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        uiState.resultMessage?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = AccentTeal.copy(alpha = 0.16f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(msg, color = AccentTeal, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        uiState.errorMessage?.let { err ->
            Card(
                colors = CardDefaults.cardColors(containerColor = PrimaryRed.copy(alpha = 0.16f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(err, color = PrimaryRed, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun WaveformView(
    bars: List<Float>,
    durationMs: Long,
    viewStartMs: Long,
    viewEndMs: Long,
    startMs: Long,
    endMs: Long,
    playheadMs: Long,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (bars.isEmpty() || durationMs <= 0L) return@Canvas
        val totalBars = bars.size
        val startIdx = ((viewStartMs.toFloat() / durationMs.toFloat()) * totalBars).toInt().coerceIn(0, totalBars - 1)
        val endIdx = ((viewEndMs.toFloat() / durationMs.toFloat()) * totalBars).toInt().coerceIn(startIdx + 1, totalBars)
        val visibleBars = bars.subList(startIdx, endIdx)
        val visibleCount = visibleBars.size
        val windowSpan = (viewEndMs - viewStartMs).coerceAtLeast(1L).toFloat()

        val slotWidth = size.width / visibleCount
        val barWidth = (slotWidth * 0.65f).coerceAtLeast(2f)

        visibleBars.forEachIndexed { idx, amp ->
            val timeAtBar = viewStartMs + ((idx.toFloat() / visibleCount) * windowSpan)
            val inSelection = timeAtBar >= startMs && timeAtBar <= endMs
            val color = if (inSelection) PrimaryRed else Color(0xFF3E445B)
            val barHeight = (size.height * amp).coerceAtLeast(6f)
            val x = idx * slotWidth
            val y = (size.height - barHeight) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(4f, 4f)
            )
        }

        if (playheadMs in viewStartMs..viewEndMs) {
            val playRatio = ((playheadMs - viewStartMs).toFloat() / windowSpan).coerceIn(0f, 1f)
            val playX = size.width * playRatio
            drawLine(
                color = SecondaryAmber,
                start = Offset(playX, 0f),
                end = Offset(playX, size.height),
                strokeWidth = 3f
            )
        }
    }
}

fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val tenths = ((ms % 1000L) / 100L).coerceAtLeast(0L)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%02d:%02d.%d".format(m, s, tenths)
}
