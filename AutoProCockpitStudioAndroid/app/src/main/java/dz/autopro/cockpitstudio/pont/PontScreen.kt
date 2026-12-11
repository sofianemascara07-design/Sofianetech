package dz.autopro.cockpitstudio.pont

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dz.autopro.cockpitstudio.R
import java.util.concurrent.Executors

private val PontDarkColors = darkColorScheme(
    primary = Color(0xFF22D3EE),
    background = Color(0xFF070B12),
    surface = Color(0xFF0F172A),
    onBackground = Color(0xFFE2E8F0),
    onSurface = Color(0xFFE2E8F0),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PontScreen(
    onBack: () -> Unit,
    viewModel: PontAssistantViewModel? = null,
) {
    val appContext = LocalContext.current.applicationContext
    val resolvedViewModel = viewModel ?: remember(appContext) {
        val mainHandler = Handler(Looper.getMainLooper())
        PontAssistantViewModel(
            adbClient = WifiAdbClient(appContext),
            ioExecutor = Executors.newSingleThreadExecutor(),
            mainDispatcher = { task -> mainHandler.post(task) },
        )
    }
    val state = resolvedViewModel.uiState
    val connectedLabel = state.connectedDeviceLabel
    val statusText = if (connectedLabel.isNullOrBlank()) {
        stringResource(id = R.string.pont_status_not_connected)
    } else {
        stringResource(id = R.string.pont_status_connected, connectedLabel)
    }

    MaterialTheme(colorScheme = PontDarkColors) {
        Scaffold(
            containerColor = PontDarkColors.background,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = when (state.activeTab) {
                                    PontTab.ASSISTANT -> stringResource(
                                        id = R.string.pont_step_counter,
                                        state.currentStep,
                                        state.totalSteps,
                                    )
                                    PontTab.EXTRAS -> stringResource(id = R.string.pont_extras_title)
                                    PontTab.ME -> stringResource(id = R.string.pont_me_title)
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8),
                            )
                        }
                    },
                    navigationIcon = {
                        TextButton(
                            onClick = {
                                if (state.activeTab == PontTab.ASSISTANT && state.currentStep > 1) {
                                    resolvedViewModel.goToPreviousStep()
                                } else {
                                    onBack()
                                }
                            }
                        ) {
                            Text(
                                text = stringResource(id = R.string.pont_common_back),
                                color = PontDarkColors.primary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = PontDarkColors.surface,
                        titleContentColor = PontDarkColors.onSurface,
                    ),
                )
            },
            bottomBar = {
                NavigationBar(containerColor = PontDarkColors.surface) {
                    NavigationBarItem(
                        selected = state.activeTab == PontTab.ASSISTANT,
                        onClick = { resolvedViewModel.selectTab(PontTab.ASSISTANT) },
                        icon = {},
                        label = { Text(text = stringResource(id = R.string.pont_nav_assistant)) },
                    )
                    NavigationBarItem(
                        selected = state.activeTab == PontTab.EXTRAS,
                        onClick = { resolvedViewModel.selectTab(PontTab.EXTRAS) },
                        icon = {},
                        label = { Text(text = stringResource(id = R.string.pont_nav_extras)) },
                    )
                    NavigationBarItem(
                        selected = state.activeTab == PontTab.ME,
                        onClick = { resolvedViewModel.selectTab(PontTab.ME) },
                        icon = {},
                        label = { Text(text = stringResource(id = R.string.pont_nav_me)) },
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (state.activeTab) {
                    PontTab.ASSISTANT -> {
                        when (state.currentStep) {
                            1 -> PontStep1Screen(
                                state = state,
                                onToggleCable = resolvedViewModel::toggleCableReady,
                                onToggleOtg = resolvedViewModel::toggleOtgEnabled,
                                onToggleAcc = resolvedViewModel::toggleAccModeReady,
                                onToggleParked = resolvedViewModel::toggleVehicleParked,
                                onBatteryMeasured = resolvedViewModel::updateBatteryLevel,
                                onOpenCableHelp = resolvedViewModel::openCableHelp,
                                onCloseCableHelp = resolvedViewModel::closeCableHelp,
                                onReadyClick = { resolvedViewModel.proceedFromStep1() },
                            )
                            2 -> PontStep2Screen(
                                state = state,
                                onVehiclesLoaded = resolvedViewModel::setVehicles,
                                onSearchQueryChange = resolvedViewModel::updateVehicleSearch,
                                onSelectVehicle = resolvedViewModel::selectVehicle,
                                onToggleAdbConfirmed = resolvedViewModel::toggleAdbActivationConfirmed,
                                onDoneClick = { resolvedViewModel.proceedFromStep2() },
                            )
                            3 -> PontStep3Screen(
                                state = state,
                                onInitSavedEndpoint = resolvedViewModel::initWifiEndpointIfDefault,
                                onIpChange = resolvedViewModel::updateWifiIp,
                                onPortChange = resolvedViewModel::updateWifiPort,
                                onPairingCodeChange = resolvedViewModel::updateWifiPairingCode,
                                onConnectClick = { saveFn ->
                                    resolvedViewModel.connectWifi(onRememberEndpoint = saveFn)
                                },
                                onCancelClick = resolvedViewModel::cancelWifiConnection,
                                onDisconnectClick = resolvedViewModel::disconnectWifi,
                                onNextClick = { resolvedViewModel.proceedFromStep3() },
                            )
                            4 -> PontStep4Screen(
                                state = state,
                                onRunPrecheck = resolvedViewModel::runPrecheck,
                                onContinueClick = { resolvedViewModel.proceedFromStep4() },
                                onStopClick = { resolvedViewModel.stopPrecheckAndDisconnect() },
                            )
                            else -> Unit
                        }
                    }
                    PontTab.EXTRAS -> Unit
                    PontTab.ME -> Unit
                }
            }
        }
    }
}
