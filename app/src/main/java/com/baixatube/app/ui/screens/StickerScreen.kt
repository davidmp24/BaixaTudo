package com.baixatube.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.baixatube.app.core.media.StickerPackInfo
import com.baixatube.app.ui.StickerUiState
import com.baixatube.app.ui.theme.AccentTeal
import com.baixatube.app.ui.theme.PrimaryRed
import kotlinx.coroutines.delay
import java.util.Locale

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun StickerScreen(
    uiState: StickerUiState,
    onPickVideo: (Uri, String) -> Unit,
    onStartChange: (Long) -> Unit,
    onClipDurationChange: (Long) -> Unit,
    onZoomScaleChange: (Float, Float) -> Unit,
    onPanWindow: (Long) -> Unit,
    onToggleCropSquare: () -> Unit,
    onImageTransformChange: (Float, Float, Float) -> Unit,
    onResetImageTransform: () -> Unit,
    onGenerateSticker: () -> Unit
) {
    val context = LocalContext.current
    var waStatusMessage by remember { mutableStateOf<String?>(null) }
    var waStatusError by remember { mutableStateOf<String?>(null) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            waStatusMessage = null
            waStatusError = null
            onPickVideo(uri, uri.lastPathSegment ?: "video_figurinha")
        }
    }

    val whatsappStickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val validationError = result.data?.getStringExtra("validation_error")
        when {
            !validationError.isNullOrBlank() -> {
                waStatusError = "WhatsApp recusou o pacote: $validationError"
                waStatusMessage = null
            }
            result.resultCode == Activity.RESULT_OK -> {
                waStatusMessage = "Figurinha animada salva na bandeja \"Figurinhas BaixaTube\" do WhatsApp!"
                waStatusError = null
            }
            else -> {
                waStatusMessage = "Verifique a bandeja \"Figurinhas BaixaTube\" dentro de qualquer conversa do WhatsApp."
                waStatusError = null
            }
        }
    }

    val previewPlayer = remember(context) {
        ExoPlayer.Builder(context).build()
    }

    DisposableEffect(previewPlayer) {
        onDispose { previewPlayer.release() }
    }

    LaunchedEffect(uiState.sourceFile) {
        val file = uiState.sourceFile
        if (file != null && file.exists()) {
            previewPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            previewPlayer.prepare()
            previewPlayer.playWhenReady = true
        } else {
            previewPlayer.stop()
        }
    }

    LaunchedEffect(previewPlayer) {
        previewPlayer.volume = 0f
    }

    LaunchedEffect(uiState.sourceFile, uiState.startMs, uiState.clipDurationMs) {
        val file = uiState.sourceFile ?: return@LaunchedEffect
        if (!file.exists()) return@LaunchedEffect
        val endMs = uiState.startMs + uiState.clipDurationMs
        previewPlayer.seekTo(uiState.startMs)
        while (true) {
            val pos = previewPlayer.currentPosition
            if (pos >= endMs || pos < uiState.startMs) {
                previewPlayer.seekTo(uiState.startMs)
            }
            delay(80L)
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
            text = "Criador de Figurinhas (WhatsApp)",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Selecione até 4 segundos da cena, converta em figurinha WebP animada (512x512) e salve direto na bandeja de figurinhas do WhatsApp",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedButton(
            onClick = { videoPicker.launch(arrayOf("video/*")) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.VideoFile, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (uiState.sourceTitle.isBlank()) "Selecionar Vídeo do Celular"
                else "Trocar Vídeo (${uiState.sourceTitle})",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (uiState.isLoadingVideo) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text("Extraindo quadros da cena...", style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (uiState.sourceFile != null) {
            // Prévia 1:1 interativa com pinça (zoom) e arraste (enquadramento do recorte)
            val currentImgZoom by rememberUpdatedState(uiState.imageZoom)
            val currentImgOffX by rememberUpdatedState(uiState.imageOffsetX)
            val currentImgOffY by rememberUpdatedState(uiState.imageOffsetY)
            var previewBoxPx by remember { mutableFloatStateOf(0f) }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .border(2.dp, AccentTeal.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .onSizeChanged { previewBoxPx = it.width.toFloat().coerceAtLeast(1f) }
                        .pointerInput(uiState.sourceFile) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newZoom = (currentImgZoom * zoom).coerceIn(1f, 4f)
                                val maxT = (previewBoxPx * (newZoom - 1f)) / 2f
                                if (maxT <= 1f) {
                                    onImageTransformChange(1f, 0f, 0f)
                                } else {
                                    val prevMaxT = (previewBoxPx * (currentImgZoom - 1f)) / 2f
                                    val curTx = currentImgOffX * prevMaxT
                                    val curTy = currentImgOffY * prevMaxT
                                    val nextOffX = ((curTx + pan.x) / maxT).coerceIn(-1f, 1f)
                                    val nextOffY = ((curTy + pan.y) / maxT).coerceIn(-1f, 1f)
                                    onImageTransformChange(newZoom, nextOffX, nextOffY)
                                }
                            }
                        }
                ) {
                    val maxT = (previewBoxPx * (uiState.imageZoom - 1f)) / 2f
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = previewPlayer
                                useController = false
                                resizeMode = if (uiState.cropSquare) {
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                } else {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            }
                        },
                        update = { pv ->
                            pv.resizeMode = if (uiState.cropSquare) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } else {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = uiState.imageZoom
                                scaleY = uiState.imageZoom
                                translationX = uiState.imageOffsetX * maxT
                                translationY = uiState.imageOffsetY * maxT
                            }
                    )

                    if (uiState.imageZoom > 1.02f) {
                        Text(
                            text = String.format(Locale.US, "%.1fx", uiState.imageZoom),
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentTeal,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Text(
                        text = "WEBP 512x512",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Controle de Zoom e Enquadramento do Recorte da Imagem
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Zoom da Imagem (${String.format(Locale.US, "%.1fx", uiState.imageZoom)})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentTeal
                        )
                        if (uiState.imageZoom > 1.02f || uiState.imageOffsetX != 0f || uiState.imageOffsetY != 0f) {
                            TextButton(
                                onClick = onResetImageTransform,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Resetar", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                onImageTransformChange(
                                    (uiState.imageZoom - 0.25f).coerceAtLeast(1f),
                                    uiState.imageOffsetX,
                                    uiState.imageOffsetY
                                )
                            },
                            enabled = uiState.imageZoom > 1f,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.ZoomOut, contentDescription = "Afastar imagem", modifier = Modifier.size(16.dp))
                        }

                        Slider(
                            value = uiState.imageZoom,
                            onValueChange = { z ->
                                onImageTransformChange(z, uiState.imageOffsetX, uiState.imageOffsetY)
                            },
                            valueRange = 1f..4f,
                            modifier = Modifier.weight(1f)
                        )

                        FilledTonalIconButton(
                            onClick = {
                                onImageTransformChange(
                                    (uiState.imageZoom + 0.25f).coerceAtMost(4f),
                                    uiState.imageOffsetX,
                                    uiState.imageOffsetY
                                )
                            },
                            enabled = uiState.imageZoom < 4f,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.ZoomIn, contentDescription = "Aproximar imagem", modifier = Modifier.size(16.dp))
                        }
                    }

                    Text(
                        text = "Use pinça na imagem ou o controle acima para dar zoom e arraste para enquadrar o recorte.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val viewStart = uiState.viewStartMs.coerceIn(0L, uiState.durationMs)
            val viewEnd = uiState.viewEndMs.coerceIn((viewStart + 1000L).coerceAtMost(uiState.durationMs), uiState.durationMs)

            // Ilha de Edição de Quadros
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
                                onClick = { onZoomScaleChange(uiState.zoomLevel / 2f, 0.5f) },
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
                                onClick = { onZoomScaleChange(uiState.zoomLevel * 2f, 0.5f) },
                                enabled = uiState.zoomLevel < 16f,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.ZoomIn, contentDescription = "Aumentar zoom", modifier = Modifier.size(18.dp))
                            }
                        }

                        Text(
                            text = "${formatMs(uiState.startMs)} → ${formatMs(uiState.startMs + uiState.clipDurationMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = PrimaryRed,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    val currentZoom by rememberUpdatedState(uiState.zoomLevel)
                    val currentViewStart by rememberUpdatedState(viewStart)
                    val currentViewEnd by rememberUpdatedState(viewEnd)
                    val currentClipDur by rememberUpdatedState(uiState.clipDurationMs)

                    // Filmstrip interativa com pinça (zoom) + arraste + toque
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF10121A))
                            .pointerInput(uiState.durationMs) {
                                detectTapGestures { offset ->
                                    val span = (currentViewEnd - currentViewStart).coerceAtLeast(1L)
                                    val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val tappedMs = currentViewStart + (span * ratio).toLong()
                                    onStartChange(tappedMs - currentClipDur / 2L)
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
                                        val deltaMs = ((-pan.x / size.width.toFloat()) * span).toLong()
                                        if (currentZoom > 1.02f) {
                                            onPanWindow(deltaMs)
                                        } else {
                                            onStartChange(uiState.startMs - deltaMs)
                                        }
                                    }
                                }
                            }
                    ) {
                        if (uiState.frames.isNotEmpty() && uiState.durationMs > 0L) {
                            val totalFrames = uiState.frames.size
                            val sIdx = ((viewStart.toFloat() / uiState.durationMs) * totalFrames).toInt().coerceIn(0, totalFrames - 1)
                            val eIdx = ((viewEnd.toFloat() / uiState.durationMs) * totalFrames).toInt().coerceIn(sIdx + 1, totalFrames)
                            Row(modifier = Modifier.fillMaxSize()) {
                                uiState.frames.subList(sIdx, eIdx).forEach { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val span = (viewEnd - viewStart).coerceAtLeast(1L).toFloat()
                            val selStartRatio = ((uiState.startMs - viewStart).toFloat() / span).coerceIn(0f, 1f)
                            val selEndRatio = (((uiState.startMs + uiState.clipDurationMs) - viewStart).toFloat() / span).coerceIn(0f, 1f)
                            val leftX = size.width * selStartRatio
                            val rightX = size.width * selEndRatio
                            if (rightX > leftX) {
                                drawRect(
                                    color = PrimaryRed.copy(alpha = 0.22f),
                                    topLeft = Offset(leftX, 0f),
                                    size = Size(rightX - leftX, size.height)
                                )
                                drawRect(
                                    color = AccentTeal,
                                    topLeft = Offset(leftX, 0f),
                                    size = Size(rightX - leftX, size.height),
                                    style = Stroke(width = 4f)
                                )
                            }
                        }
                    }

                    Text(
                        text = "Pinça para zoom • Arraste para mover • Toque para escolher a cena",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val maxStart = (uiState.durationMs - uiState.clipDurationMs).coerceAtLeast(1L)
                    Slider(
                        value = uiState.startMs.toFloat().coerceIn(0f, maxStart.toFloat()),
                        onValueChange = { onStartChange(it.toLong()) },
                        valueRange = 0f..maxStart.toFloat()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onStartChange(uiState.startMs - 500L) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) { Text("-0.5s", style = MaterialTheme.typography.labelSmall) }
                        FilledTonalButton(
                            onClick = { onStartChange(uiState.startMs + 500L) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) { Text("+0.5s", style = MaterialTheme.typography.labelSmall) }
                        listOf(2000L, 3000L, 4000L).forEach { dur ->
                            FilterChip(
                                selected = uiState.clipDurationMs == dur,
                                onClick = { onClipDurationChange(dur) },
                                label = { Text("${dur / 1000}s") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = uiState.cropSquare,
                            onClick = onToggleCropSquare,
                            label = { Text("Recorte 1:1 (Preencher)") }
                        )
                        Text(
                            text = "WebP Animado • <= 500 KB",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentTeal
                        )
                    }

                    Button(
                        onClick = onGenerateSticker,
                        enabled = !uiState.isGenerating,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (uiState.isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Convertendo em figurinha WebP...")
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Criar Figurinha")
                        }
                    }
                }
            }

            uiState.generatedStickerFile?.let { stickerFile ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AccentTeal.copy(alpha = 0.14f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Figurinha animada pronta!",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = AccentTeal
                        )
                        Text(
                            text = "WebP Animado 512x512 • ${(stickerFile.length() / 1024).coerceAtLeast(1)} KB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            uiState.stickerPackInfo?.let { pack ->
                                Button(
                                    onClick = {
                                        waStatusError = null
                                        val intent = buildWhatsAppStickerPackIntent(context, pack)
                                        if (intent != null) {
                                            whatsappStickerLauncher.launch(intent)
                                        } else {
                                            waStatusError = "WhatsApp não encontrado neste aparelho."
                                        }
                                    },
                                    modifier = Modifier.weight(1.35f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentTeal,
                                        contentColor = Color.Black
                                    )
                                ) {
                                    Icon(Icons.Default.LibraryAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Salvar no WhatsApp", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedButton(
                                onClick = { openWhatsAppApp(context) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Abrir WA", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        waStatusMessage?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentTeal,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        waStatusError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = PrimaryRed
                            )
                        }

                        Text(
                            text = "Salve no WhatsApp para enviar como figurinha animada real pela bandeja de figurinhas da conversa (o Android não permite enviar figurinhas via compartilhamento comum de imagem).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = AccentTeal,
                        modifier = Modifier.size(42.dp)
                    )
                    Text(
                        "Nenhum vídeo selecionado",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Escolha um vídeo acima ou toque em \"Figurinha\" em qualquer vídeo da sua Biblioteca.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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

private fun buildWhatsAppStickerPackIntent(
    context: Context,
    pack: StickerPackInfo
): Intent? {
    val pm = context.packageManager
    val packages = listOf("com.whatsapp", "com.whatsapp.w4b")
    for (pkg in packages) {
        val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            setPackage(pkg)
            putExtra("sticker_pack_id", pack.identifier)
            putExtra("sticker_pack_authority", pack.authority)
            putExtra("sticker_pack_name", pack.name)
        }
        if (intent.resolveActivity(pm) != null) {
            return intent
        }
    }
    return null
}

private fun openWhatsAppApp(context: Context) {
    val pm = context.packageManager
    val packages = listOf("com.whatsapp", "com.whatsapp.w4b")
    for (pkg in packages) {
        val launch = pm.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            context.startActivity(launch)
            return
        }
    }
    Toast.makeText(
        context,
        "WhatsApp não encontrado neste aparelho.",
        Toast.LENGTH_SHORT
    ).show()
}
