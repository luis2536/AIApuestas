package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.net.Uri
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.local.FrameDetectionEntity
import com.example.domain.NeuroAdaptiveSnapshot
import com.example.domain.SignalSeverity
import com.example.domain.TelemetryState
import com.example.ui.TelemetryUiState
import com.example.ui.components.FsmStatusBadge
import com.example.ui.components.MetricTile
import com.example.ui.components.PrimaryLimeButton
import com.example.ui.components.SecondaryVioletButton
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.BgObsidian
import com.example.ui.theme.DangerMagenta
import com.example.ui.theme.PrimaryLime
import com.example.ui.theme.SafeCyan
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun BrowserLiveScreen(
    uiState: TelemetryUiState,
    neuroSnapshot: NeuroAdaptiveSnapshot,
    detections: List<FrameDetectionEntity>,
    onUrlSubmitted: (String) -> Unit,
    onCaptureBitmap: (Bitmap) -> Unit,
    onLiveFrameBitmap: (Bitmap) -> Unit,
    onToggleLiveAgent: () -> Unit,
    onToggleOverlay: () -> Unit,
    onResetHeatmap: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current

    var urlText by remember(uiState.browserUrl) { mutableStateOf(uiState.browserUrl) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var pageProgress by remember { mutableIntStateOf(100) }
    var currentPageUrl by remember { mutableStateOf(uiState.browserUrl) }
    var captureError by remember { mutableStateOf<String?>(null) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val bmp = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
            if (bmp != null) {
                captureError = null
                onCaptureBitmap(bmp)
            } else {
                captureError = "No se pudo abrir esa imagen. Prueba con otra captura."
            }
        }
    }

    fun captureLiveBitmap(maxW: Int = 900): Bitmap? {
        val wv = webViewRef ?: return null
        if (wv.width <= 0 || wv.height <= 0) return null
        return runCatching {
            val scale = if (wv.width > maxW) maxW.toFloat() / wv.width.toFloat() else 1f
            val bmpW = (wv.width * scale).toInt().coerceAtLeast(1)
            val bmpH = (wv.height * scale).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(bmp)
            canvas.scale(scale, scale)
            wv.draw(canvas)
            bmp
        }.getOrNull()
    }

    fun captureManualWebView() {
        val bmp = captureLiveBitmap(900)
        if (bmp != null) {
            captureError = null
            onCaptureBitmap(bmp)
        } else {
            val fallback = uiState.selectedBitmap
            if (fallback != null) {
                onCaptureBitmap(fallback)
            } else {
                captureError = "Espera a que cargue la página o usa «Subir captura»."
            }
        }
    }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    LaunchedEffect(uiState.browserUrl) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (wv.url != uiState.browserUrl && uiState.browserUrl.startsWith("http")) {
            wv.loadUrl(uiState.browserUrl)
        }
    }

    // Real-time live analyzer agent loop watching the embedded WebView every 2.2s
    LaunchedEffect(uiState.isLiveAgentWatching) {
        while (isActive && uiState.isLiveAgentWatching) {
            val bmp = captureLiveBitmap(640)
            if (bmp != null) {
                onLiveFrameBitmap(bmp)
            }
            delay(2200L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef = null
        }
    }

    val isLocked = uiState.fsmState == TelemetryState.LOCKED_STOP_LOSS

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Compact header with clear everyday language
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Jugar y Capturar",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                    )
                    Text(
                        text = "1) Abre Google o el juego  ·  2) Activa Agente en vivo  ·  3) Analiza",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                FsmStatusBadge(state = uiState.fsmState)
            }
        }

        // URL Bar + Full Navigation + Up/Down WebView Scroll Controls
        item {
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SurfaceBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedTextField(
                            value = urlText,
                            onValueChange = { urlText = it },
                            placeholder = { Text("Buscar en Google o pegar enlace del juego", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = TextPrimary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = {
                                keyboard?.hide()
                                onUrlSubmitted(urlText)
                            }),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("browser_url_input"),
                        )
                        IconButton(
                            onClick = {
                                keyboard?.hide()
                                onUrlSubmitted(urlText)
                            },
                            modifier = Modifier.testTag("btn_browser_go"),
                        ) {
                            Icon(Icons.Filled.Language, contentDescription = "Abrir enlace", tint = PrimaryLime)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { webViewRef?.goBack() },
                                enabled = canGoBack,
                                modifier = Modifier.testTag("btn_browser_back"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Atrás",
                                    tint = if (canGoBack) TextPrimary else TextMuted.copy(alpha = 0.4f),
                                )
                            }
                            IconButton(
                                onClick = { webViewRef?.goForward() },
                                enabled = canGoForward,
                                modifier = Modifier.testTag("btn_browser_forward"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Adelante",
                                    tint = if (canGoForward) TextPrimary else TextMuted.copy(alpha = 0.4f),
                                )
                            }
                            IconButton(
                                onClick = { webViewRef?.reload() },
                                modifier = Modifier.testTag("btn_browser_reload"),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Recargar", tint = SafeCyan)
                            }
                            IconButton(
                                onClick = {
                                    webViewRef?.let { wv ->
                                        val step = (wv.height * 0.65f).toInt().coerceAtLeast(240)
                                        wv.scrollBy(0, -step)
                                    }
                                },
                                modifier = Modifier.testTag("btn_scroll_up"),
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowUp,
                                    contentDescription = "Subir página",
                                    tint = PrimaryLime,
                                )
                            }
                            IconButton(
                                onClick = {
                                    webViewRef?.let { wv ->
                                        val step = (wv.height * 0.65f).toInt().coerceAtLeast(240)
                                        wv.scrollBy(0, step)
                                    }
                                },
                                modifier = Modifier.testTag("btn_scroll_down"),
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "Bajar página",
                                    tint = PrimaryLime,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    urlText = "https://www.google.com"
                                    onUrlSubmitted("https://www.google.com")
                                },
                                modifier = Modifier.testTag("btn_browser_google"),
                            ) {
                                Text("Google", color = PrimaryLime, style = MaterialTheme.typography.labelLarge)
                            }
                            IconButton(
                                onClick = {
                                    runCatching {
                                        val target = currentPageUrl.ifBlank { uiState.browserUrl }
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target))
                                        context.startActivity(intent)
                                    }
                                },
                                modifier = Modifier.testTag("btn_open_external"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = "Abrir afuera",
                                    tint = TextMuted,
                                )
                            }
                        }
                    }
                    if (pageProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { pageProgress / 100f },
                            color = PrimaryLime,
                            trackColor = SurfaceBorder,
                            modifier = Modifier.fillMaxWidth().height(2.dp),
                        )
                    }
                }
            }
        }

        // Main Embedded WebView Canvas (with nested-scroll touch handoff & zero distracting overlays)
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(470.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF090B12))
                    .border(
                        width = if (uiState.isLiveAgentWatching) 1.5.dp else 1.dp,
                        color = if (uiState.isLiveAgentWatching) PrimaryLime.copy(alpha = 0.7f) else SurfaceBorder,
                        shape = RoundedCornerShape(16.dp),
                    ),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().testTag("embedded_webview"),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.userAgentString = settings.userAgentString
                                .replace("; wv", "")
                                .replace("Version/4.0 ", "")
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            // Prevent outer LazyColumn from hijacking vertical scroll gestures inside the WebView
                            setOnTouchListener { v, event ->
                                if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                }
                                false
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase() ?: return true
                                    return !(scheme == "http" || scheme == "https")
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                    if (!url.isNullOrBlank()) {
                                        currentPageUrl = url
                                        urlText = url
                                    }
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    pageProgress = newProgress
                                }
                            }
                            loadUrl(uiState.browserUrl)
                            webViewRef = this
                        }
                    },
                )
            }
        }

        // Primary One-Tap Actions + Real-Time Live Agent Toggle
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrimaryLimeButton(
                        text = if (uiState.isAnalyzingVision) "Analizando..." else "Capturar y Analizar",
                        icon = Icons.Filled.CameraAlt,
                        testTag = "btn_capture_analyze",
                        enabled = !isLocked && !uiState.isAnalyzingVision,
                        modifier = Modifier.weight(1.25f),
                        onClick = { captureManualWebView() },
                    )
                    SecondaryVioletButton(
                        text = "Subir captura",
                        icon = Icons.Filled.AddPhotoAlternate,
                        testTag = "btn_pick_frame",
                        enabled = !isLocked && !uiState.isAnalyzingVision,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            pickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    )
                }

                SecondaryVioletButton(
                    text = if (uiState.isLiveAgentWatching) {
                        "Grabando y vigilando (${uiState.liveFramesWatched}) · Tocar para pausar"
                    } else {
                        "Vigilar en vivo (Agente Analizador)"
                    },
                    icon = if (uiState.isLiveAgentWatching) Icons.Filled.StopCircle else Icons.Filled.FiberManualRecord,
                    testTag = "btn_toggle_live_agent",
                    enabled = !isLocked,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onToggleLiveAgent,
                )
            }
            captureError?.let { err ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(err, style = MaterialTheme.typography.bodySmall, color = WarningAmber)
            }
            if (isLocked) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Llegaste a tu límite de pérdida. Ve a la pestaña «Guía» si deseas liberarlo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DangerMagenta,
                )
            }
        }

        // Real-Time Behavioral & Intent Analyzer Agent Card
        item {
            val tiltColor = when {
                neuroSnapshot.tiltRiskScore >= 65 -> DangerMagenta
                neuroSnapshot.tiltRiskScore >= 38 -> WarningAmber
                else -> PrimaryLime
            }
            TelemetryCard(
                borderColor = if (uiState.isLiveAgentWatching) PrimaryLime.copy(alpha = 0.65f) else SafeCyan.copy(alpha = 0.45f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Psychology,
                            contentDescription = null,
                            tint = if (uiState.isLiveAgentWatching) PrimaryLime else SafeCyan,
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text(
                                text = "Agente Analizador en Tiempo Real",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = "${neuroSnapshot.levelTitle} · ${uiState.liveAgentPhase.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SafeCyan,
                            )
                        }
                    }
                    Surface(
                        color = tiltColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, tiltColor.copy(alpha = 0.6f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(tiltColor),
                            )
                            Text(
                                text = "Tensión ${neuroSnapshot.tiltRiskScore}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = tiltColor,
                            )
                        }
                    }
                }

                LinearProgressIndicator(
                    progress = { (neuroSnapshot.tiltRiskScore / 100f).coerceIn(0f, 1f) },
                    color = tiltColor,
                    trackColor = SurfaceBorder,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                )

                Text(
                    text = "Intención principal: ${neuroSnapshot.dominantIntent.label} · ${neuroSnapshot.calmnessLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                )

                if (uiState.liveAgentSignals.isEmpty()) {
                    Text(
                        text = "Activa «Vigilar en vivo» mientras juegas o navegas: el agente analiza cambios de pantalla, tu ritmo de juego, intención de riesgo y actualiza la Neuro-IA local automáticamente.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        uiState.liveAgentSignals.forEach { sig ->
                            val sigColor = when (sig.severity) {
                                SignalSeverity.CALM -> PrimaryLime
                                SignalSeverity.CAUTION -> WarningAmber
                                SignalSeverity.ALERT -> DangerMagenta
                            }
                            Surface(
                                color = BgObsidian,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sigColor.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = sig.title,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = sigColor,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${(sig.confidence * 100).toInt()}% · ${sig.timestampLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted,
                                        )
                                    }
                                    Text(text = sig.detail, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                    Text(text = "Sugerencia: ${sig.actionAdvice}", style = MaterialTheme.typography.labelSmall, color = SafeCyan)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Friendly Analysis Card (Gemini Vision + Local Scanner)
        item {
            val report = uiState.lastGeminiVision
            val scan = uiState.lastPortalScan
            TelemetryCard(
                borderColor = when {
                    report?.usedGemini == true -> PrimaryLime.copy(alpha = 0.7f)
                    scan != null -> SafeCyan.copy(alpha = 0.6f)
                    else -> SurfaceBorder
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = if (report?.usedGemini == true) PrimaryLime else SafeCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (report?.usedGemini == true) "Resumen de Gemini IA" else "Análisis rápido de la pantalla",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                    }
                    if (uiState.isAnalyzingVision) {
                        CircularProgressIndicator(
                            color = PrimaryLime,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else if (report != null) {
                        Text(
                            text = "${report.latencyMs} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                }

                Text(
                    text = report?.clearSummary ?: uiState.lastFrameMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )

                if (report != null) {
                    val hasDetails = report.detectedBalanceVes != null || report.detectedBetVes != null || report.detectedBadPortals != null
                    if (hasDetails) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            report.detectedBalanceVes?.let {
                                MetricTile("Saldo", String.format("%.2f", it), PrimaryLime, Modifier.weight(1f))
                            }
                            report.detectedBetVes?.let {
                                MetricTile("Apuesta", String.format("%.2f", it), SafeCyan, Modifier.weight(1f))
                            }
                            report.detectedBadPortals?.let {
                                MetricTile("Malos", it.toString(), DangerMagenta, Modifier.weight(1f))
                            }
                        }
                    }

                    if (report.observedPatterns.isNotEmpty()) {
                        Surface(
                            color = BgObsidian,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SurfaceBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Lo observado en tu historial:", style = MaterialTheme.typography.labelMedium, color = SafeCyan)
                                report.observedPatterns.forEach { bullet ->
                                    Text("• $bullet", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                }
                            }
                        }
                    }

                    Text(
                        text = "Consejo: ${report.carefulAdvice}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PrimaryLime,
                    )
                    Text(
                        text = report.rngReminder,
                        style = MaterialTheme.typography.labelSmall,
                        color = WarningAmber,
                    )
                } else {
                    Text(
                        text = "Tip: Usa los botones Subir/Bajar arriba para desplazarte por la página sin perder el encuadre del juego. Si quieres resumen con Gemini, pega tu clave temporal en la pestaña «IA».",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
        }

        // Captured Thumbnail Preview with optional Portal Dots Overlay
        if (uiState.selectedBitmap != null) {
            item {
                val bmp = uiState.selectedBitmap
                val scan = uiState.lastPortalScan
                TelemetryCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Última captura revisada", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        TextButton(
                            onClick = onToggleOverlay,
                            modifier = Modifier.testTag("btn_toggle_overlay"),
                        ) {
                            Icon(
                                imageVector = if (uiState.showOverlayOnPreview) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = SafeCyan,
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (uiState.showOverlayOnPreview) "Ocultar marcas" else "Ver marcas",
                                style = MaterialTheme.typography.labelMedium,
                                color = SafeCyan,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 10f)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, SurfaceBorder, RoundedCornerShape(12.dp)),
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Última captura analizada",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (uiState.showOverlayOnPreview && scan != null) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                scan.detectedPoints.forEach { pt ->
                                    drawCircle(
                                        color = if (pt.isBadPortal) DangerMagenta.copy(alpha = 0.85f) else SafeCyan.copy(alpha = 0.9f),
                                        radius = 6f,
                                        center = Offset(pt.colNorm * size.width, pt.rowNorm * size.height),
                                    )
                                }
                            }
                        }
                    }
                    scan?.let {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Zonas rojas", it.badPortalsDetected.toString(), DangerMagenta, Modifier.weight(1f))
                            MetricTile("Zonas azules", it.safePortalsDetected.toString(), SafeCyan, Modifier.weight(1f))
                            MetricTile("Guardadas", detections.size.toString(), TextPrimary, Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Historical 5x5 Bad-Portal Heatmap
        item {
            val heat = uiState.badPortalHeatmap5x5
            val maxHeat = (heat.maxOrNull() ?: 0).coerceAtLeast(1)
            TelemetryCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mapa de portales rojos vistos", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(
                            text = "Capturas comparadas: ${uiState.capturesAnalyzedCount} · Solo historial ya visto",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                    IconButton(
                        onClick = onResetHeatmap,
                        modifier = Modifier.testTag("btn_reset_heatmap"),
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Limpiar mapa", tint = TextMuted)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (r in 0 until 5) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (c in 0 until 5) {
                                val count = heat.getOrElse(r * 5 + c) { 0 }
                                val intensity = if (uiState.capturesAnalyzedCount == 0) 0f else (count.toFloat() / maxHeat.toFloat()).coerceIn(0f, 1f)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (count == 0) BgObsidian else DangerMagenta.copy(alpha = 0.16f + intensity * 0.65f),
                                        )
                                        .border(1.dp, if (count == 0) SurfaceBorder else DangerMagenta.copy(alpha = 0.5f), RoundedCornerShape(6.dp)),
                                ) {
                                    Text(
                                        text = if (count == 0) "·" else count.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (count == 0) TextMuted else TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = "Recuerda: aunque una zona haya salido roja antes, en la próxima ronda el juego vuelve a sortear todo al azar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarningAmber,
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
