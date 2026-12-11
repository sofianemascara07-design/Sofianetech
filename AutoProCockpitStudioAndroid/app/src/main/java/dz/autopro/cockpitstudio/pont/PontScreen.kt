package dz.autopro.cockpitstudio.pont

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
import androidx.compose.ui.res.stringResource
import dz.autopro.cockpitstudio.R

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
    viewModel: PontAssistantViewModel = remember { PontAssistantViewModel() },
) {
    val state = viewModel.uiState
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
                                    viewModel.goToPreviousStep()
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
                        onClick = { viewModel.selectTab(PontTab.ASSISTANT) },
                        icon = {},
                        label = { Text(text = stringResource(id = R.string.pont_nav_assistant)) },
                    )
                    NavigationBarItem(
                        selected = state.activeTab == PontTab.EXTRAS,
                        onClick = { viewModel.selectTab(PontTab.EXTRAS) },
                        icon = {},
                        label = { Text(text = stringResource(id = R.string.pont_nav_extras)) },
                    )
                    NavigationBarItem(
                        selected = state.activeTab == PontTab.ME,
                        onClick = { viewModel.selectTab(PontTab.ME) },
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
                                onToggleCable = viewModel::toggleCableReady,
                                onToggleOtg = viewModel::toggleOtgEnabled,
                                onToggleAcc = viewModel::toggleAccModeReady,
                                onToggleParked = viewModel::toggleVehicleParked,
                                onBatteryMeasured = viewModel::updateBatteryLevel,
                                onOpenCableHelp = viewModel::openCableHelp,
                                onCloseCableHelp = viewModel::closeCableHelp,
                                onReadyClick = { viewModel.proceedFromStep1() },
                            )
                            2 -> PontStep2Screen(
                                state = state,
                                onVehiclesLoaded = viewModel::setVehicles,
                                onSearchQueryChange = viewModel::updateVehicleSearch,
                                onSelectVehicle = viewModel::selectVehicle,
                                onToggleAdbConfirmed = viewModel::toggleAdbActivationConfirmed,
                                onDoneClick = { viewModel.proceedFromStep2() },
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
