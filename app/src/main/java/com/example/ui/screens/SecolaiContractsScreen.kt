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
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Verified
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
import androidx.compose.ui.unit.dp
import com.example.data.local.SecolaiContractEntity
import com.example.domain.SecolaiJohnsonEngine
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
fun SecolaiContractsScreen(
    uiState: TelemetryUiState,
    contracts: List<SecolaiContractEntity>,
    onCreateContract: (String, String, Double, Int) -> Unit,
    onValidateContract: (SecolaiContractEntity, Boolean) -> Unit,
) {
    var version by remember { mutableStateOf("1.0.0") }
    var ruleDesc by remember { mutableStateOf("Auditoría OCR: error absoluto medio <= 5% frente a ground truth") }
    var maxOcr by remember { mutableStateOf("0.05") }
    var showSchema by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            TelemetryHeroHeader(
                title = "Secolai Johnson",
                subtitle = "Namespace secolai_johnson_contracts · Checksum SHA-256",
                state = uiState.fsmState,
            )
        }

        item {
            TelemetryCard {
                Text("Firmar nuevo contrato", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = version,
                        onValueChange = { version = it },
                        label = { Text("Versión") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.5f)
                            .testTag("contract_version_input"),
                    )
                    OutlinedTextField(
                        value = maxOcr,
                        onValueChange = { maxOcr = it },
                        label = { Text("Err OCR máx") },
                        singleLine = true,
                        modifier = Modifier.weight(0.5f),
                    )
                }
                OutlinedTextField(
                    value = ruleDesc,
                    onValueChange = { ruleDesc = it },
                    label = { Text("Descripción de regla visual (sin predictores)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contract_rule_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PrimaryLimeButton(
                        text = "Firmar SHA-256",
                        icon = Icons.Filled.Verified,
                        testTag = "btn_sign_contract",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onCreateContract(version, ruleDesc, maxOcr.toDoubleOrNull() ?: 0.05, uiState.dhashThreshold)
                        },
                    )
                    SecondaryVioletButton(
                        text = if (showSchema) "Ocultar Schema" else "JSON Schema",
                        icon = Icons.Filled.Security,
                        testTag = "btn_toggle_schema",
                        onClick = { showSchema = !showSchema },
                    )
                }
                uiState.contractStatusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (msg.startsWith("Rechazado") || msg.contains("inválido")) DangerMagenta else SafeCyan,
                    )
                }
            }
        }

        if (showSchema) {
            item {
                Surface(
                    color = BgObsidian,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = SecolaiJohnsonEngine.buildSchemaPreview(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = SafeCyan,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        uiState.lastValidation?.let { report ->
            item {
                TelemetryCard(borderColor = if (report.isValid) PrimaryLime else DangerMagenta) {
                    Text(
                        text = "Resultado validación: ${if (report.isValid) "ÍNTEGRO" else "INVÁLIDO"}",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (report.isValid) PrimaryLime else DangerMagenta,
                    )
                    Text(
                        text = "ID: ${report.contractId}\nSHA-256: ${report.computedChecksum.take(28)}…",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextMuted,
                    )
                    report.errors.forEach { err ->
                        Text(text = "• $err", style = MaterialTheme.typography.bodySmall, color = DangerMagenta)
                    }
                }
            }
        }

        if (contracts.isEmpty()) {
            item {
                TelemetryCard {
                    Text(
                        text = "No hay contratos guardados aún. Firma el primer contrato de auditoría visual arriba.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
        } else {
            items(contracts, key = { it.contractId }) { contract ->
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (contract.isValid) SurfaceBorder else DangerMagenta),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${contract.contractId} · v${contract.version}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                            )
                            Text(
                                text = if (contract.isValid) "VALID" else "INVALID",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (contract.isValid) PrimaryLime else DangerMagenta,
                            )
                        }
                        Text(
                            text = "SHA-256: ${contract.sha256Checksum.take(36)}…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = SafeCyan,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryVioletButton(
                                text = "Verificar",
                                testTag = "btn_verify_${contract.contractId}",
                                modifier = Modifier.weight(1f),
                                onClick = { onValidateContract(contract, false) },
                            )
                            SecondaryVioletButton(
                                text = "Test tamper",
                                testTag = "btn_tamper_${contract.contractId}",
                                onClick = { onValidateContract(contract, true) },
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
