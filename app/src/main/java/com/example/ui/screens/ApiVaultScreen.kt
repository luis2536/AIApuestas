package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Webhook
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.ConnectorDeliveryEntity
import com.example.domain.VaultSessionConfig
import com.example.ui.TelemetryUiState
import com.example.ui.components.PrimaryLimeButton
import com.example.ui.components.SecondaryVioletButton
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TelemetryHeroHeader
import com.example.ui.theme.BgObsidian
import com.example.ui.theme.DangerMagenta
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PrimaryLime
import com.example.ui.theme.SafeCyan
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber

@Composable
fun ApiVaultScreen(
    uiState: TelemetryUiState,
    deliveries: List<ConnectorDeliveryEntity>,
    onUpdateConfig: ((VaultSessionConfig) -> VaultSessionConfig) -> Unit,
    onCheckHealth: () -> Unit,
    onSyncSession: () -> Unit,
    onTestGemini: () -> Unit,
    onSendWebhook: () -> Unit,
    onSendWhatsApp: (String) -> Unit,
) {
    val cfg = uiState.vaultConfig
    var revealKey by remember { mutableStateOf(false) }
    val models = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash-lite")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            TelemetryHeroHeader(
                title = "API Vault & Conectores",
                subtitle = "Proxy seguro en Rust · Credenciales solo en memoria de sesión",
                state = uiState.fsmState,
            )
        }

        item {
            TelemetryCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Gemini AI Vault (proxy Rust)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Icon(Icons.Filled.Key, contentDescription = "Vault seguro", tint = SafeCyan)
                }
                Text(
                    text = "Ninguna clave se guarda en el APK, BuildConfig, SharedPreferences ni logs. Si el backend no responde o falta clave, el sistema usa el parser perceptual local.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                OutlinedTextField(
                    value = cfg.backendBaseUrl,
                    onValueChange = { v -> onUpdateConfig { it.copy(backendBaseUrl = v) } },
                    label = { Text("URL Backend Rust (Axum)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_backend_url_input"),
                )
                OutlinedTextField(
                    value = cfg.geminiKeyMaskedInput,
                    onValueChange = { v -> onUpdateConfig { it.copy(geminiKeyMaskedInput = v) } },
                    label = { Text("GEMINI_API_KEY (enmascarada, solo sesión)") },
                    singleLine = true,
                    visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { revealKey = !revealKey }) {
                            Icon(
                                imageVector = if (revealKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (revealKey) "Ocultar clave" else "Mostrar clave",
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_gemini_key_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    models.forEach { m ->
                        FilterChip(
                            selected = cfg.geminiModel == m,
                            onClick = { onUpdateConfig { it.copy(geminiModel = m) } },
                            label = { Text(m.removePrefix("gemini-"), style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SecondaryVioletButton(
                        text = "Ping /health",
                        testTag = "btn_backend_health",
                        enabled = !uiState.isBusy,
                        modifier = Modifier.weight(1f),
                        onClick = onCheckHealth,
                    )
                    SecondaryVioletButton(
                        text = "Sync sesión",
                        testTag = "btn_sync_session",
                        enabled = !uiState.isBusy,
                        onClick = onSyncSession,
                    )
                }
                uiState.backendHealth?.let { h ->
                    Surface(
                        color = BgObsidian,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (h.reachable) PrimaryLime else WarningAmber),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "${h.message} · Req=${h.requestsTotal} · CB=${if (h.circuitOpen) "OPEN" else "CLOSED"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = if (h.reachable) PrimaryLime else WarningAmber,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                PrimaryLimeButton(
                    text = if (uiState.isBusy) "Probando..." else "Probar conexión",
                    icon = Icons.Filled.CloudSync,
                    testTag = "btn_test_gemini",
                    enabled = !uiState.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onTestGemini,
                )
                uiState.lastGeminiProbe?.let { probe ->
                    Surface(
                        color = BgObsidian,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (probe.connected) PrimaryLime else WarningAmber),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Estado: ${probe.detectedState} · Modelo: ${probe.modelUsed}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = if (probe.connected) PrimaryLime else WarningAmber,
                            )
                            Text(
                                text = "Confianza: ${(probe.confidence * 100).toInt()}% · Latencia: ${probe.latencyMs}ms · Fallback: ${probe.fallbackUsed}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                            )
                        }
                    }
                }
            }
        }

        item {
            TelemetryCard {
                Text("telemetry_bus · Webhook HMAC-SHA256", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                OutlinedTextField(
                    value = cfg.webhookUrl,
                    onValueChange = { v -> onUpdateConfig { it.copy(webhookUrl = v) } },
                    label = { Text("URL pública HTTPS") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cfg.hmacSecretMaskedInput,
                    onValueChange = { v -> onUpdateConfig { it.copy(hmacSecretMaskedInput = v) } },
                    label = { Text("Secreto HMAC-SHA256 (solo sesión)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                SecondaryVioletButton(
                    text = "Enviar auditoría firmada",
                    icon = Icons.Filled.Webhook,
                    testTag = "btn_send_webhook",
                    enabled = !uiState.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onSendWebhook,
                )
            }
        }

        item {
            TelemetryCard {
                Text("WhatsApp Cloud API (solo bajo demanda)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    text = "Política activa: envío automático por ronda BLOQUEADO por defecto. Solo resúmenes de sesión o alertas stop-loss manuales.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarningAmber,
                )
                OutlinedTextField(
                    value = cfg.whatsappPhoneId,
                    onValueChange = { v -> onUpdateConfig { it.copy(whatsappPhoneId = v) } },
                    label = { Text("Phone Number ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cfg.whatsappRecipient,
                    onValueChange = { v -> onUpdateConfig { it.copy(whatsappRecipient = v) } },
                    label = { Text("Destinatario (E.164)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cfg.whatsappTokenMaskedInput,
                    onValueChange = { v -> onUpdateConfig { it.copy(whatsappTokenMaskedInput = v) } },
                    label = { Text("Token de sesión (proxy Rust)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SecondaryVioletButton(
                        text = "Resumen sesión",
                        icon = Icons.AutoMirrored.Filled.Send,
                        testTag = "btn_whatsapp_summary",
                        modifier = Modifier.weight(1f),
                        onClick = { onSendWhatsApp("session_summary") },
                    )
                    SecondaryVioletButton(
                        text = "Alerta stop-loss",
                        testTag = "btn_whatsapp_stoploss",
                        onClick = { onSendWhatsApp("stop_loss_alert") },
                    )
                }
            }
        }

        uiState.vaultStatusMessage?.let { msg ->
            item {
                Surface(
                    color = BgObsidian,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SafeCyan.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeCyan,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        item {
            Text(
                text = "Auditoría connector_deliveries (${deliveries.size})",
                style = MaterialTheme.typography.titleSmall,
                color = TextMuted,
            )
        }

        items(deliveries.take(12), key = { it.id }) { d ->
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
                            text = "${d.connectorType} · ${d.eventType}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                        Text(
                            text = "${d.targetMasked} · ${d.latencyMs}ms" + (d.hmacSignature?.let { " · HMAC:$it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                    Text(
                        text = when {
                            d.fallbackUsed -> "FALLBACK"
                            d.success -> "OK"
                            else -> "ERR"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = when {
                            d.fallbackUsed -> WarningAmber
                            d.success -> PrimaryLime
                            else -> DangerMagenta
                        },
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
