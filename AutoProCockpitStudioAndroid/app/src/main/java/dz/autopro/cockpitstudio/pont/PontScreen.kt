package dz.autopro.cockpitstudio.pont

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dz.autopro.cockpitstudio.BuildConfig
import dz.autopro.cockpitstudio.LicenseManager
import dz.autopro.cockpitstudio.R
import java.io.File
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
    val sharedAdbClient = remember(appContext) { WifiAdbClient(appContext) }
    val backupStore = remember(appContext) { PontBackupStore(appContext) }
    val licenseManager = remember(appContext) { LicenseManager(appContext) }
    val resolvedViewModel = viewModel ?: remember(appContext, sharedAdbClient) {
        val mainHandler = Handler(Looper.getMainLooper())
        PontAssistantViewModel(
            adbClient = sharedAdbClient,
            ioExecutor = Executors.newSingleThreadExecutor(),
            mainDispatcher = { task -> mainHandler.post(task) },
        )
    }
    val installer = remember(appContext, sharedAdbClient, backupStore, licenseManager) {
        val resolveLic = {
            val cached = licenseManager.loadCachedState()
            if (cached.valid && cached.token.isBlank()) {
                licenseManager.checkSessionRemote()
            } else {
                cached
            }
        }
        PontAppInstaller(
            adbClient = sharedAdbClient,
            backupStore = backupStore,
            cacheDir = File(appContext.cacheDir, "pont_downloads"),
            metadataReader = AndroidApkMetadataReader(appContext),
            downloader = CatalogDownloader { app, destFile, isCancelled ->
                val lic = resolveLic()
                val resolvedUrl = PontCatalogRepository.resolveApkUrl(BuildConfig.LICENSE_API_BASE, app.apkUrl)
                PontCatalogRepository.downloadApkToFile(
                    resolvedUrl = resolvedUrl,
                    destFile = destFile,
                    licenseKey = "",
                    hwid = lic.hwid,
                    isCancelled = isCancelled,
                    bearerToken = lic.token,
                )
            },
            metadataPreparer = AppMetadataPreparer { app ->
                val lic = resolveLic()
                val firstTry = PontCatalogRepository.prepareAppMetadata(
                    apiBaseUrl = BuildConfig.LICENSE_API_BASE,
                    appId = app.id,
                    licenseKey = "",
                    hwid = lic.hwid,
                    bearerToken = lic.token,
                )
                if (firstTry != null || !lic.valid) {
                    firstTry
                } else {
                    val refreshed = licenseManager.checkSessionRemote()
                    if (refreshed.valid && refreshed.token.isNotBlank()) {
                        PontCatalogRepository.prepareAppMetadata(
                            apiBaseUrl = BuildConfig.LICENSE_API_BASE,
                            appId = app.id,
                            licenseKey = "",
                            hwid = refreshed.hwid,
                            bearerToken = refreshed.token,
                        )
                    } else {
                        null
                    }
                }
            },
        )
    }
    val state = resolvedViewModel.uiState
    val pickLocalApkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        var displayName = "application.apk"
        runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    val raw = cursor.getString(idx)
                    if (!raw.isNullOrBlank()) displayName = raw
                }
            }
        }
        val importDir = File(appContext.cacheDir, "pont_local_imports").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^A-Za-z0-9_.-]"), "_").ifBlank { "local_app.apk" }
        val tempFile = File(importDir, "import_${System.currentTimeMillis()}_$safeName")
        val copiedOk = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { ins ->
                tempFile.outputStream().use { out -> ins.copyTo(out) }
                true
            } ?: false
        }.getOrDefault(false)
        if (!copiedOk || !tempFile.isFile || tempFile.length() <= 0L) {
            runCatching { tempFile.delete() }
            resolvedViewModel.appendLog("LOCAL_APK_ERR", displayName)
            return@rememberLauncherForActivityResult
        }
        val sdk = PontCatalogRepository.parseAndroidApiLevel(
            resolvedViewModel.uiState.precheckEvaluation?.deviceInfo?.androidRelease.orEmpty()
        )
        if (resolvedViewModel.uiState.activeTab != PontTab.ASSISTANT || resolvedViewModel.uiState.currentStep != 5) {
            resolvedViewModel.openStoreStep()
        }
        resolvedViewModel.installLocalApk(
            apkFile = tempFile,
            displayName = displayName.removeSuffix(".apk").ifBlank { displayName },
            installer = installer,
            headUnitSdk = sdk,
            deleteAfterInstall = true,
        )
    }

    LaunchedEffect(appContext) {
        resolvedViewModel.initConsentAccepted(isPontConsentAccepted(appContext))
    }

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
                                text = if (!state.consentAccepted) {
                                    stringResource(id = R.string.pont_app_name)
                                } else {
                                    when (state.activeTab) {
                                        PontTab.ASSISTANT -> stringResource(
                                            id = R.string.pont_step_counter,
                                            state.currentStep,
                                            state.totalSteps,
                                        )
                                        PontTab.EXTRAS -> stringResource(id = R.string.pont_extras_title)
                                        PontTab.ME -> stringResource(id = R.string.pont_me_title)
                                    }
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
                                if (state.consentAccepted && state.activeTab == PontTab.ASSISTANT && state.currentStep > 1) {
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
                if (state.consentAccepted) {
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
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!state.consentAccepted) {
                    PontConsentScreen(
                        consentChecked = state.consentChecked,
                        onToggleChecked = resolvedViewModel::toggleConsentChecked,
                        onAccept = { resolvedViewModel.acceptConsent() },
                        onDecline = onBack,
                    )
                } else when (state.activeTab) {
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
                                adbClient = sharedAdbClient,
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
                                onSelectConnectMode = resolvedViewModel::selectConnectMode,
                                onRefreshUsbDevicesClick = resolvedViewModel::refreshUsbOtgDevices,
                                onSelectUsbDevice = resolvedViewModel::selectUsbOtgDevice,
                                onConnectUsbClick = { resolvedViewModel.connectUsbOtg() },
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
                            5 -> PontStep5Screen(
                                state = state,
                                onLoadCatalog = {
                                    resolvedViewModel.loadCatalog {
                                        var lic = licenseManager.loadCachedState()
                                        if (lic.valid) {
                                            val refreshed = licenseManager.checkSessionRemote()
                                            if (refreshed.valid) lic = refreshed
                                        }
                                        val outcome = PontCatalogRepository.fetchCatalog(
                                            apiBaseUrl = BuildConfig.LICENSE_API_BASE,
                                            licenseKey = "",
                                            hwid = lic.hwid,
                                            fallbackContext = appContext,
                                            bearerToken = lic.token,
                                        )
                                        if (outcome.fromEmbeddedFallback && !lic.valid) {
                                            outcome.apps.map { app ->
                                                if (app.requiresLicense) app.copy(locked = true, apkUrl = "") else app
                                            }
                                        } else {
                                            outcome.apps
                                        }
                                    }
                                },
                                onToggleSelectApp = resolvedViewModel::toggleAppSelection,
                                onInstallSelectedClick = {
                                    val sdk = PontCatalogRepository.parseAndroidApiLevel(
                                        state.precheckEvaluation?.deviceInfo?.androidRelease.orEmpty()
                                    )
                                    resolvedViewModel.startSelectedInstall(installer, sdk)
                                },
                                onInstallSingleClick = { app ->
                                    val sdk = PontCatalogRepository.parseAndroidApiLevel(
                                        state.precheckEvaluation?.deviceInfo?.androidRelease.orEmpty()
                                    )
                                    resolvedViewModel.installSingleApp(app, installer, sdk)
                                },
                                onPickLocalApkClick = {
                                    pickLocalApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                                },
                                onCancelInstallClick = resolvedViewModel::cancelInstallation,
                                onNextClick = { resolvedViewModel.proceedFromStep5() },
                            )
                            6 -> PontStep6Screen(
                                state = state,
                                formattedLogs = resolvedViewModel.formatExecutionLogs(),
                                onViewExtrasRestore = resolvedViewModel::openExtrasTab,
                                onNewInstall = resolvedViewModel::startNewInstallFromStep6,
                            )
                            else -> Unit
                        }
                    }
                    PontTab.EXTRAS -> PontExtrasScreen(
                        state = state,
                        adbClient = sharedAdbClient,
                        backupStore = backupStore,
                        onOpenStoreStep = resolvedViewModel::openStoreStep,
                        onPickLocalApkClick = {
                            pickLocalApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                        },
                        onAppendLog = resolvedViewModel::appendLog,
                    )
                    PontTab.ME -> PontMeScreen(
                        licenseManager = licenseManager,
                    )
                }
            }
        }
    }
}
