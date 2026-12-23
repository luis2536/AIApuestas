package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.FrameDetectionEntity
import com.example.data.local.RoiCalibrationEntity
import com.example.domain.TelemetryState
import com.example.ui.TelemetryUiState
import com.example.ui.components.MetricTile
import com.example.ui.components.PrimaryLimeButton
import com.example.ui.components.SecondaryVioletButton
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TelemetryHeroHeader
import com.example.ui.theme.BgObsidian
import com.example.ui.theme.DangerMagenta
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PrimaryLime
import com.example.ui.theme.SafeCyan
import com.example.ui.theme.SecondaryPurpleBorder
import com.example.ui.theme.SecondaryPurpleFill
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber

@Composable
fun BrowserLiveScreen(
    uiState: TelemetryUiState,
    rois: List<RoiCalibrationEntity>,
    detections: List<FrameDetectionEntity>,
    onBitmapSelected: (android.graphics.Bitmap) -> Unit,
    onCaptureAnalyze: () -> Unit,
    onToggleAutoSample: () -> Unit,
    onToggleCalibrate: () -> Unit,
    onSelectRoi: (String) -> Unit,
    onNudgeRoi: (Float, Float, Float, Float) -> Unit,
    onSamplingChanged: (Float, Int) -> Unit,
) {
    val context = LocalContext.current
    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()?.let(onBitmapSelected)
        }
    }

    val isCalibrating = uiState.fsmState == TelemetryState.CALIBRATING
    val isLocked = uiState.fsmState == TelemetryState.LOCKED_STOP_LOSS

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            TelemetryHeroHeader(
                title = "Browser & Live",
                subtitle = "Ingesta muestreada, dHash64 y overlay ROI desacoplado",
                state = uiState.fsmState,
            )
        }

        item {
            TelemetryCard(
                borderColor = if (isCalibrating) SecondaryPurpleBorder else SurfaceBorder,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isCalibrating) "Modo calibración de ROIs" else "Lienzo de frame + Overlay ROI",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Cola ${uiState.queueSnapshot.queued}/${uiState.queueSnapshot.capacity} · Drop ${uiState.queueSnapshot.dropped}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SafeCyan,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF090B12))
                        .border(1.dp, SurfaceBorder, RoundedCornerShape(12.dp)),
                ) {
                    val bmp = uiState.selectedBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Frame cargado para análisis ROI",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        // Subtle synthetic calibration grid backdrop when no image is loaded
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stepX = size.width / 12f
                            val stepY = size.height / 7f
                            for (i in 1..11) {
                                drawLine(
                                    color = Color(0xFF1A2033),
                                    start = Offset(i * stepX, 0f),
                                    end = Offset(i * stepX, size.height),
                                    strokeWidth = 1f,
                                )
                            }
                            for (j in 1..6) {
                                drawLine(
                                    color = Color(0xFF1A2033),
                                    start = Offset(0f, j * stepY),
                                    end = Offset(size.width, j * stepY),
                                    strokeWidth = 1f,
                                )
                            }
                        }
                        Text(
                            text = "Sin frame cargado · Usa Photo Picker",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp),
                        )
                    }

                    // Decoupled ROI overlay layer
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        rois.forEach { roi ->
                            val isSelected = roi.roiKey == uiState.selectedRoiKey
                            val color = when (roi.roiKey) {
                                "saldo_ves" -> PrimaryLime
                                "multiplicador_lateral" -> SafeCyan
                                "matriz_portales" -> SecondaryPurpleBorder
                                "selector_portales_malos" -> WarningAmber
                                "tamano_tablero" -> Color(0xFF38BDF8)
                                else -> DangerMagenta
                            }
                            drawRect(
                                color = color.copy(alpha = if (isSelected) 0.22f else 0.08f),
                                topLeft = Offset(roi.xNorm * size.width, roi.yNorm * size.height),
                                size = Size(roi.wNorm * size.width, roi.hNorm * size.height),
                            )
                            drawRect(
                                color = color,
                                topLeft = Offset(roi.xNorm * size.width, roi.yNorm * size.height),
                                size = Size(roi.wNorm * size.width, roi.hNorm * size.height),
                                style = Stroke(width = if (isSelected) 5f else 2.5f),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrimaryLimeButton(
                        text = "Capturar / Analizar",
                        icon = Icons.Filled.CameraAlt,
                        testTag = "btn_capture_analyze",
                        enabled = !isLocked,
                        modifier = Modifier.weight(1f),
                        onClick = onCaptureAnalyze,
                    )
                    SecondaryVioletButton(
                        text = if (isCalibrating) "Cerrar ROI" else "Calibrar ROIs",
                        icon = Icons.Filled.CropFree,
                        testTag = "btn_calibrate_rois",
                        enabled = !isLocked,
                        onClick = onToggleCalibrate,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SecondaryVioletButton(
                        text = if (uiState.isAutoSampling) "Detener Auto (${String.format("%.1f", uiState.targetFps)} FPS)" else "Auto-Muestreo FPS",
                        testTag = "btn_toggle_auto_sample",
                        enabled = !isLocked,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleAutoSample,
                    )
                    SecondaryVioletButton(
                        text = "Photo Picker",
                        icon = Icons.Filled.AddPhotoAlternate,
                        testTag = "btn_pick_frame",
                        onClick = {
                            pickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    )
                }

                Surface(
                    color = BgObsidian,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = uiState.lastFrameMessage,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = SafeCyan,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }

        if (isCalibrating || rois.isNotEmpty()) {
            item {
                TelemetryCard {
                    Text(
                        text = "ROIs persistentes en SQLite",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rois.forEach { roi ->
                            val selected = roi.roiKey == uiState.selectedRoiKey
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectRoi(roi.roiKey) },
                                label = {
                                    Text(
                                        text = roi.roiKey.replace("_", " "),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SecondaryPurpleFill,
                                    selectedLabelColor = TextPrimary,
                                    labelColor = TextMuted,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = SurfaceBorder,
                                    selectedBorderColor = SecondaryPurpleBorder,
                                ),
                            )
                        }
                    }

                    if (isCalibrating) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { onNudgeRoi(-0.02f, 0f, 0f, 0f) },
                                modifier = Modifier.testTag("roi_left_btn"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mover ROI izquierda", tint = SafeCyan)
                            }
                            IconButton(
                                onClick = { onNudgeRoi(0f, -0.02f, 0f, 0f) },
                                modifier = Modifier.testTag("roi_up_btn"),
                            ) {
                                Icon(Icons.Filled.KeyboardArrowUp, "Mover ROI arriba", tint = SafeCyan)
                            }
                            IconButton(
                                onClick = { onNudgeRoi(0f, 0.02f, 0f, 0f) },
                                modifier = Modifier.testTag("roi_down_btn"),
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, "Mover ROI abajo", tint = SafeCyan)
                            }
                            IconButton(
                                onClick = { onNudgeRoi(0.02f, 0f, 0f, 0f) },
                                modifier = Modifier.testTag("roi_right_btn"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mover ROI derecha", tint = SafeCyan)
                            }
                            SecondaryVioletButton(
                                text = "+W",
                                testTag = "roi_w_plus",
                                onClick = { onNudgeRoi(0f, 0f, 0.03f, 0f) },
                            )
                            SecondaryVioletButton(
                                text = "-W",
                                testTag = "roi_w_minus",
                                onClick = { onNudgeRoi(0f, 0f, -0.03f, 0f) },
                            )
                        }
                    }

                    Text(
                        text = "Frecuencia muestreo: ${String.format("%.1f", uiState.targetFps)} FPS",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Slider(
                        value = uiState.targetFps,
                        onValueChange = { onSamplingChanged(it, uiState.dhashThreshold) },
                        valueRange = 0.5f..5.0f,
                        steps = 8,
                        colors = SliderDefaults.colors(
                            thumbColor = PrimaryLime,
                            activeTrackColor = PrimaryLime,
                        ),
                    )
                    Text(
                        text = "Umbral diferencia perceptual dHash: ${uiState.dhashThreshold} bits",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Slider(
                        value = uiState.dhashThreshold.toFloat(),
                        onValueChange = { onSamplingChanged(uiState.targetFps, it.toInt()) },
                        valueRange = 0f..24f,
                        colors = SliderDefaults.colors(
                            thumbColor = SafeCyan,
                            activeTrackColor = SafeCyan,
                        ),
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricTile(
                    label = "dHash64",
                    value = uiState.lastDhashHex?.take(8)?.uppercase() ?: "—",
                    accent = SafeCyan,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Luma media",
                    value = uiState.lastMeanLuma?.let { String.format("%.1f", it) } ?: "—",
                    accent = PrimaryLime,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Detecciones",
                    value = detections.size.toString(),
                    accent = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        items(detections.take(6), key = { it.id }) { det ->
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SurfaceBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = det.detectedState,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (det.skippedDuplicate) WarningAmber else PrimaryLime,
                        )
                        Text(
                            text = "dHash=${det.dhashHex.take(12)}… · Δ=${det.hammingDelta} · ${det.parserSource}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                    Text(
                        text = "${(det.confidence * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = SafeCyan,
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

private fun BorderStroke(width: androidx.compose.ui.unit.Dp, color: Color) =
    androidx.compose.foundation.BorderStroke(width, color)
