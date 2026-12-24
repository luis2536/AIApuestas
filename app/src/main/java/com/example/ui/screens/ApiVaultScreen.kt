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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.ui.theme.PrimaryLimeInk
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
    var showAdvanced by remember { mutableStateOf(false) }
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
                title = "Conectar IA",
                subtitle = "Usa tu clave de Gemini para leer y resumir tus capturas",
                state = uiState.fsmState,
            )
        }

        // Main friendly Gemini connection card
        item {
            TelemetryCard(borderColor = SafeCyan.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Tu clave temporal de Gemini", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Icon(Icons.Filled.Key, contentDescription = "Clave privada temporal", tint = SafeCyan)
                }
                Text(
                    text = "Tu clave solo vive en la memoria del teléfono mientras la app está abierta. Nunca se guarda en el archivo APK ni se envía a otros servidores. Si no la pegas, igual puedes usar el escáner de colores sin internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Conectar directo a Gemini",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = TextPrimary,
                        )
                        Text(
                            text = if (cfg.useDirectGeminiWhenKeyPresent) "Recomendado: funciona solo con tu teléfono" else "Usando servidor Rust externo",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                    Switch(
                        checked = cfg.useDirectGeminiWhenKeyPresent,
                        onCheckedChange = { checked -> onUpdateConfig { it.copy(useDirectGeminiWhenKeyPresent = checked) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PrimaryLimeInk,
                            checkedTrackColor = PrimaryLime,
                        ),
                        modifier = Modifier.testTag("switch_direct_gemini"),
                    )
                }

                OutlinedTextField(
                    value = cfg.geminiKeyMaskedInput,
                    onValueChange = { v -> onUpdateConfig { it.copy(geminiKeyMaskedInput = v) } },
                    label = { Text("Pega tu clave de Gemini aquí") },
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

                Text("Elige velocidad del modelo:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    models.forEach { m ->
                        val shortLabel = when (m) {
                            "gemini-2.5-flash" -> "Rápido"
                            "gemini-2.5-pro" -> "Detallado"
                            else -> "Ligero"
                        }
                        FilterChip(
                            selected = cfg.geminiModel == m,
                            onClick = { onUpdateConfig { it.copy(geminiModel = m) } },
                            label = { Text(shortLabel, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                PrimaryLimeButton(
                    text = if (uiState.isBusy) "Probando..." else "Probar conexión IA",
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
                                text = "${probe.detectedState} · ${probe.modelUsed}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (probe.connected) PrimaryLime else WarningAmber,
                            )
                            Text(
                                text = if (probe.connected) "Tiempo de respuesta: ${probe.latencyMs} ms" else probe.warnings.firstOrNull().orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                    }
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

        // Expandable advanced options (Rust backend, Webhook, WhatsApp)
        item {
            TextButton(
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier.fillMaxWidth().testTag("btn_toggle_advanced_vault"),
            ) {
                Icon(
                    imageVector = if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = TextMuted,
                )
                Text(
                    text = if (showAdvanced) "Ocultar opciones avanzadas (servidor / avisos)" else "Opciones avanzadas (servidor Rust / avisos)",
                    color = TextMuted,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        if (showAdvanced) {
            item {
                TelemetryCard {
                    Text("Servidor local Rust (opcional)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    OutlinedTextField(
                        value = cfg.backendBaseUrl,
                        onValueChange = { v -> onUpdateConfig { it.copy(backendBaseUrl = v) } },
                        label = { Text("Dirección del servidor") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_backend_url_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryVioletButton(
                            text = "Probar servidor",
                            testTag = "btn_backend_health",
                            enabled = !uiState.isBusy,
                            modifier = Modifier.weight(1f),
                            onClick = onCheckHealth,
                        )
                        SecondaryVioletButton(
                            text = "Subir sesión",
                            testTag = "btn_sync_session",
                            enabled = !uiState.isBusy,
                            onClick = onSyncSession,
                        )
                    }
                    uiState.backendHealth?.let { h ->
                        Text(
                            text = h.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (h.reachable) PrimaryLime else WarningAmber,
                        )
                    }
                }
            }

            item {
                TelemetryCard {
                    Text("Avisos externos (Webhook HTTPS)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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
                        label = { Text("Clave de firma (solo sesión)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SecondaryVioletButton(
                        text = "Enviar resumen firmado",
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
                    Text("WhatsApp (solo manual)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        text = "Por seguridad, no envía mensajes automáticos por ronda.",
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
                        label = { Text("Número destino (+58...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cfg.whatsappTokenMaskedInput,
                        onValueChange = { v -> onUpdateConfig { it.copy(whatsappTokenMaskedInput = v) } },
                        label = { Text("Token temporal") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryVioletButton(
                            text = "Enviar resumen",
                            icon = Icons.AutoMirrored.Filled.Send,
                            testTag = "btn_whatsapp_summary",
                            modifier = Modifier.weight(1f),
                            onClick = { onSendWhatsApp("session_summary") },
                        )
                        SecondaryVioletButton(
                            text = "Alerta límite",
                            testTag = "btn_whatsapp_stoploss",
                            onClick = { onSendWhatsApp("stop_loss_alert") },
                        )
                    }
                }
            }

            if (deliveries.isNotEmpty()) {
                item {
                    Text(
                        text = "Registro de envíos (${deliveries.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextMuted,
                    )
                }
                items(deliveries.take(8), key = { it.id }) { d ->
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
                                    text = "${d.targetMasked} · ${d.latencyMs} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                )
                            }
                            Text(
                                text = when {
                                    d.fallbackUsed -> "SIN IA"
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
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
