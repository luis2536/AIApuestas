package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.AppTab
import com.example.ui.TelemetryViewModel
import com.example.ui.components.RngWarningBanner
import com.example.ui.screens.ApiVaultScreen
import com.example.ui.screens.BrowserLiveScreen
import com.example.ui.screens.RiskEngineScreen
import com.example.ui.screens.SecolaiContractsScreen
import com.example.ui.screens.TelemetryHistoryScreen
import com.example.ui.theme.BgObsidian
import com.example.ui.theme.PrimaryLime
import com.example.ui.theme.SecondaryPurpleFill
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.TeleportTelemetryTheme
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TeleportTelemetryTheme {
                TeleportTelemetryApp()
            }
        }
    }
}

@Composable
private fun TeleportTelemetryApp(viewModel: TelemetryViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val rounds by viewModel.rounds.collectAsStateWithLifecycle()
    val detections by viewModel.detections.collectAsStateWithLifecycle()
    val contracts by viewModel.contracts.collectAsStateWithLifecycle()
    val deliveries by viewModel.deliveries.collectAsStateWithLifecycle()
    val stats by viewModel.sessionStats.collectAsStateWithLifecycle()
    val neuroSnapshot by viewModel.neuroSnapshot.collectAsStateWithLifecycle()
    val storedAgentSignals by viewModel.storedAgentSignals.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AppTab.LIVE) }

    val tabIcon: (AppTab, Boolean) -> androidx.compose.ui.graphics.vector.ImageVector = { tab, selected ->
        when (tab) {
            AppTab.LIVE -> if (selected) Icons.Filled.Analytics else Icons.Outlined.Analytics
            AppTab.TELEMETRY -> if (selected) Icons.Filled.History else Icons.Outlined.History
            AppTab.RISK -> if (selected) Icons.Filled.Shield else Icons.Outlined.Shield
            AppTab.CONTRACTS -> if (selected) Icons.Filled.VerifiedUser else Icons.Outlined.VerifiedUser
            AppTab.VAULT -> if (selected) Icons.Filled.Key else Icons.Outlined.Key
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = BgObsidian,
            contentWindowInsets = WindowInsets.statusBars,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = SurfaceSlate,
                        contentColor = TextPrimary,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = PrimaryLime,
                                    selectedTextColor = PrimaryLime,
                                    indicatorColor = SecondaryPurpleFill,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted,
                                ),
                                modifier = Modifier.testTag("nav_${tab.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                // Non-dismissible RNG & financial risk warning banner pinned above all tabs
                RngWarningBanner()

                Row(modifier = Modifier.weight(1f)) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = SurfaceSlate,
                            modifier = Modifier
                                .fillMaxHeight()
                                .windowInsetsPadding(WindowInsets.navigationBars),
                        ) {
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = { Icon(tabIcon(tab, selected), contentDescription = tab.label) },
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = PrimaryLime,
                                        selectedTextColor = PrimaryLime,
                                        indicatorColor = SecondaryPurpleFill,
                                        unselectedIconColor = TextMuted,
                                        unselectedTextColor = TextMuted,
                                    ),
                                    modifier = Modifier.testTag("rail_${tab.route}"),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (currentTab) {
                            AppTab.LIVE -> BrowserLiveScreen(
                                uiState = uiState,
                                neuroSnapshot = neuroSnapshot,
                                detections = detections,
                                onUrlSubmitted = viewModel::updateBrowserUrl,
                                onCaptureBitmap = viewModel::analyzeCapturedBitmap,
                                onLiveFrameBitmap = viewModel::processLiveWatcherBitmap,
                                onToggleLiveAgent = viewModel::toggleLiveAgentWatching,
                                onToggleOverlay = viewModel::toggleOverlayOnPreview,
                                onResetHeatmap = viewModel::resetHeatmap,
                            )

                            AppTab.TELEMETRY -> TelemetryHistoryScreen(
                                uiState = uiState,
                                sessions = sessions,
                                rounds = rounds,
                                stats = stats,
                                neuroSnapshot = neuroSnapshot,
                                agentSignals = storedAgentSignals,
                                onCreateSession = viewModel::createSession,
                                onSelectSession = viewModel::selectSession,
                                onLogRound = viewModel::logObservedRound,
                                onClearHistory = viewModel::clearCurrentSessionHistory,
                                onResetNeuro = viewModel::resetNeuroDatabase,
                                buildCsv = viewModel::buildExportCsv,
                                buildJson = viewModel::buildExportJson,
                            )

                            AppTab.RISK -> RiskEngineScreen(
                                uiState = uiState,
                                odds = viewModel.computeCurrentOdds(),
                                kelly = viewModel.computeCurrentKelly(),
                                onUpdateRisk = viewModel::updateRiskParameters,
                                onUnlockStopLoss = viewModel::unlockStopLossLatch,
                                onRunMonteCarlo = { viewModel.runMonteCarloSimulation() },
                            )

                            AppTab.CONTRACTS -> SecolaiContractsScreen(
                                uiState = uiState,
                                contracts = contracts,
                                onCreateContract = viewModel::createContract,
                                onValidateContract = viewModel::validateContract,
                            )

                            AppTab.VAULT -> ApiVaultScreen(
                                uiState = uiState,
                                deliveries = deliveries,
                                onUpdateConfig = viewModel::updateVaultConfig,
                                onCheckHealth = viewModel::checkBackendHealth,
                                onSyncSession = viewModel::syncActiveSessionToBackend,
                                onTestGemini = viewModel::testGeminiConnection,
                                onSendWebhook = viewModel::sendWebhookTest,
                                onSendWhatsApp = viewModel::sendManualWhatsAppSummary,
                            )
                        }
                    }
                }
            }
        }
    }
}
