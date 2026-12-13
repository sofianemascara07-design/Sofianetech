package dz.autopro.cockpitstudio.pont

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class PontLogEntry(
    val timestampMs: Long,
    val tag: String,
    val detail: String,
)

enum class PontTab {
    ASSISTANT,
    EXTRAS,
    ME,
}

data class PontUiState(
    val consentAccepted: Boolean = false,
    val consentChecked: Boolean = false,
    val activeTab: PontTab = PontTab.ASSISTANT,
    val currentStep: Int = 1,
    val totalSteps: Int = 6,
    val connectedDeviceLabel: String? = null,
    val cableReady: Boolean = false,
    val otgEnabled: Boolean = false,
    val accModeReady: Boolean = false,
    val vehicleParked: Boolean = false,
    val batteryPercent: Int = 100,
    val showCableHelp: Boolean = false,
    val vehicles: List<PontVehicle> = emptyList(),
    val vehicleSearchQuery: String = "",
    val selectedVehicle: PontVehicle? = null,
    val adbActivationConfirmed: Boolean = false,
    val connectMode: PontConnectMode = PontConnectMode.USB_OTG,
    val usbOtgDevices: List<UsbOtgDeviceSummary> = emptyList(),
    val selectedUsbDeviceKey: String? = null,
    val wifiIp: String = "192.168.43.100",
    val wifiPort: String = "5555",
    val wifiPairingCode: String = "",
    val isConnecting: Boolean = false,
    val connectError: PontConnectErrorUi? = null,
    val whitelist: List<WhitelistEntry> = emptyList(),
    val isPrechecking: Boolean = false,
    val precheckEvaluation: PrecheckEvaluation? = null,
    val precheckErrorLostConnection: Boolean = false,
    val catalogApps: List<CatalogApp> = emptyList(),
    val isLoadingCatalog: Boolean = false,
    val catalogError: Boolean = false,
    val installedAppVersions: Map<String, String> = emptyMap(),
    val selectedAppIds: Set<String> = emptySet(),
    val isInstalling: Boolean = false,
    val currentInstallAppName: String? = null,
    val currentInstallStage: InstallStage? = null,
    val appInstallResults: Map<String, AppInstallOutcome> = emptyMap(),
    val installSummary: Pair<Int, Int>? = null,
    val localApkOutcome: AppInstallOutcome? = null,
    val backups: List<Backup> = emptyList(),
    val executionLogs: List<PontLogEntry> = emptyList(),
) {
    val isBatteryLow: Boolean
        get() = batteryPercent in 0..29

    val canProceedStep1: Boolean
        get() = cableReady && otgEnabled && accModeReady && vehicleParked && !isBatteryLow

    val canProceedStep2: Boolean
        get() = selectedVehicle != null && adbActivationConfirmed

    val canStartWifiConnect: Boolean
        get() = !isConnecting && wifiIp.isNotBlank() && (wifiPort.toIntOrNull() in 1..65535)

    val canProceedStep3: Boolean
        get() = !connectedDeviceLabel.isNullOrBlank()

    val canProceedStep4: Boolean
        get() {
            val eval = precheckEvaluation ?: return false
            return eval.compat != Compat.BLOCKED
        }

    val canInstallStep5: Boolean
        get() = !isInstalling &&
            !connectedDeviceLabel.isNullOrBlank() &&
            precheckEvaluation?.compat != Compat.BLOCKED

    val canProceedStep5: Boolean
        get() = !isInstalling &&
            precheckEvaluation?.compat != Compat.BLOCKED &&
            installSummary != null
}

class PontAssistantViewModel(
    private val adbClient: AdbClient? = null,
    private val ioExecutor: Executor = Executors.newSingleThreadExecutor(),
    private val mainDispatcher: (Runnable) -> Unit = { it.run() },
) : ViewModel() {

    var uiState by mutableStateOf(PontUiState())
        private set

    fun initConsentAccepted(accepted: Boolean) {
        if (accepted && !uiState.consentAccepted) {
            uiState = uiState.copy(consentAccepted = true, consentChecked = true)
        }
    }

    fun toggleConsentChecked(checked: Boolean) {
        uiState = uiState.copy(consentChecked = checked)
    }

    fun acceptConsent(): Boolean {
        if (!uiState.consentChecked) return false
        uiState = uiState.copy(consentAccepted = true)
        appendLog("CONSENT", "OK")
        return true
    }

    fun appendLog(tag: String, detail: String) {
        val entry = PontLogEntry(
            timestampMs = System.currentTimeMillis(),
            tag = tag,
            detail = detail,
        )
        val next = (uiState.executionLogs + entry).takeLast(60)
        uiState = uiState.copy(executionLogs = next)
    }

    fun formatExecutionLogs(): String {
        return uiState.executionLogs.joinToString("\n") { entry ->
            "[${entry.timestampMs}] ${entry.tag}: ${entry.detail}"
        }
    }

    fun selectTab(tab: PontTab) {
        uiState = uiState.copy(activeTab = tab)
    }

    fun toggleCableReady(checked: Boolean) {
        uiState = uiState.copy(cableReady = checked)
    }

    fun toggleOtgEnabled(checked: Boolean) {
        uiState = uiState.copy(otgEnabled = checked)
    }

    fun toggleAccModeReady(checked: Boolean) {
        uiState = uiState.copy(accModeReady = checked)
    }

    fun toggleVehicleParked(checked: Boolean) {
        uiState = uiState.copy(vehicleParked = checked)
    }

    fun updateBatteryLevel(percent: Int) {
        uiState = uiState.copy(batteryPercent = percent.coerceIn(0, 100))
    }

    fun openCableHelp() {
        uiState = uiState.copy(showCableHelp = true)
    }

    fun closeCableHelp() {
        uiState = uiState.copy(showCableHelp = false)
    }

    fun proceedFromStep1(): Boolean {
        if (!uiState.canProceedStep1) return false
        uiState = uiState.copy(currentStep = 2)
        return true
    }

    fun setVehicles(list: List<PontVehicle>) {
        uiState = uiState.copy(vehicles = list)
    }

    fun updateVehicleSearch(query: String) {
        uiState = uiState.copy(vehicleSearchQuery = query)
    }

    fun selectVehicle(vehicle: PontVehicle) {
        uiState = uiState.copy(selectedVehicle = vehicle)
    }

    fun toggleAdbActivationConfirmed(checked: Boolean) {
        uiState = uiState.copy(adbActivationConfirmed = checked)
    }

    fun proceedFromStep2(): Boolean {
        if (!uiState.canProceedStep2) return false
        uiState = uiState.copy(currentStep = 3)
        return true
    }

    fun initWifiEndpointIfDefault(savedIp: String?, savedPort: Int?) {
        if (!savedIp.isNullOrBlank()) {
            uiState = uiState.copy(
                wifiIp = savedIp,
                wifiPort = (savedPort ?: 5555).toString(),
            )
        }
    }

    fun updateWifiIp(ip: String) {
        uiState = uiState.copy(wifiIp = ip, connectError = null)
    }

    fun updateWifiPort(port: String) {
        val digits = port.filter { it.isDigit() }.take(5)
        uiState = uiState.copy(wifiPort = digits, connectError = null)
    }

    fun updateWifiPairingCode(code: String) {
        val digits = code.filter { it.isDigit() }.take(6)
        uiState = uiState.copy(wifiPairingCode = digits)
    }

    fun connectWifi(
        timeoutMs: Long = 10_000L,
        onRememberEndpoint: (String, Int) -> Unit = { _, _ -> },
    ) {
        val client = adbClient ?: return
        val host = uiState.wifiIp.trim()
        val port = uiState.wifiPort.toIntOrNull() ?: 5555
        val pair = uiState.wifiPairingCode.trim().ifEmpty { null }
        if (host.isEmpty() || port !in 1..65535) return

        onRememberEndpoint(host, port)
        uiState = uiState.copy(
            isConnecting = true,
            connectError = null,
            connectedDeviceLabel = null,
        )

        ioExecutor.execute {
            val result = client.connectWifi(
                host = host,
                port = port,
                pairingCode = pair,
                timeoutMs = timeoutMs,
            )
            mainDispatcher {
                uiState = when (result) {
                    is AdbConnectResult.Connected -> {
                        val next = uiState.copy(
                            isConnecting = false,
                            connectedDeviceLabel = result.deviceLabel,
                            connectError = null,
                        )
                        uiState = next
                        appendLog("WIFI_OK", "${result.deviceLabel} ($host:$port)")
                        uiState
                    }
                    is AdbConnectResult.Failed -> {
                        val next = uiState.copy(
                            isConnecting = false,
                            connectedDeviceLabel = null,
                            connectError = mapAdbFailureToStringRes(result.cause, result.detail),
                        )
                        uiState = next
                        appendLog("WIFI_ERR", "${result.cause}: ${result.detail}")
                        uiState
                    }
                    AdbConnectResult.Cancelled -> uiState.copy(
                        isConnecting = false,
                        connectedDeviceLabel = null,
                        connectError = null,
                    )
                }
            }
        }
    }

    fun selectConnectMode(mode: PontConnectMode) {
        uiState = uiState.copy(connectMode = mode, connectError = null)
        if (mode == PontConnectMode.USB_OTG) {
            refreshUsbOtgDevices()
        }
    }

    fun refreshUsbOtgDevices() {
        val client = adbClient ?: return
        ioExecutor.execute {
            val found = runCatching { client.listUsbOtgDevices() }.getOrDefault(emptyList())
            mainDispatcher {
                val currentKey = uiState.selectedUsbDeviceKey
                val nextKey = when {
                    currentKey != null && found.any { it.deviceKey == currentKey } -> currentKey
                    else -> found.firstOrNull { it.hasAdbInterface }?.deviceKey ?: found.firstOrNull()?.deviceKey
                }
                uiState = uiState.copy(
                    usbOtgDevices = found,
                    selectedUsbDeviceKey = nextKey,
                )
            }
        }
    }

    fun selectUsbOtgDevice(deviceKey: String) {
        uiState = uiState.copy(selectedUsbDeviceKey = deviceKey, connectError = null)
    }

    fun connectUsbOtg(timeoutMs: Long = 20_000L) {
        val client = adbClient ?: return
        val deviceKey = uiState.selectedUsbDeviceKey
        uiState = uiState.copy(
            isConnecting = true,
            connectError = null,
            connectedDeviceLabel = null,
        )

        ioExecutor.execute {
            val result = client.connectUsbOtg(deviceKey = deviceKey, timeoutMs = timeoutMs)
            val refreshedList = runCatching { client.listUsbOtgDevices() }.getOrDefault(uiState.usbOtgDevices)
            mainDispatcher {
                uiState = when (result) {
                    is AdbConnectResult.Connected -> {
                        val next = uiState.copy(
                            isConnecting = false,
                            connectedDeviceLabel = result.deviceLabel,
                            connectError = null,
                            usbOtgDevices = refreshedList,
                        )
                        uiState = next
                        appendLog("USB_OK", result.deviceLabel)
                        uiState
                    }
                    is AdbConnectResult.Failed -> {
                        val next = uiState.copy(
                            isConnecting = false,
                            connectedDeviceLabel = null,
                            connectError = mapAdbFailureToStringRes(result.cause, result.detail),
                            usbOtgDevices = refreshedList,
                        )
                        uiState = next
                        appendLog("USB_ERR", "${result.cause}: ${result.detail}")
                        uiState
                    }
                    AdbConnectResult.Cancelled -> uiState.copy(
                        isConnecting = false,
                        connectedDeviceLabel = null,
                        connectError = null,
                        usbOtgDevices = refreshedList,
                    )
                }
            }
        }
    }

    fun cancelWifiConnection() {
        adbClient?.cancelCurrentConnection()
        uiState = uiState.copy(isConnecting = false, connectError = null)
    }

    fun disconnectWifi() {
        adbClient?.disconnect()
        appendLog("ADB_DISC", uiState.connectedDeviceLabel.orEmpty())
        uiState = uiState.copy(connectedDeviceLabel = null, connectError = null)
    }

    fun proceedFromStep3(): Boolean {
        if (!uiState.canProceedStep3) return false
        uiState = uiState.copy(
            currentStep = 4,
            precheckEvaluation = null,
            precheckErrorLostConnection = false,
        )
        return true
    }

    fun runPrecheck(whitelistEntries: List<WhitelistEntry>? = null) {
        val activeWhitelist = whitelistEntries ?: uiState.whitelist
        if (whitelistEntries != null) {
            uiState = uiState.copy(whitelist = whitelistEntries)
        }
        val client = adbClient ?: return
        uiState = uiState.copy(
            isPrechecking = true,
            precheckErrorLostConnection = false,
            precheckEvaluation = null,
        )
        ioExecutor.execute {
            val info = client.readDeviceInfo()
            mainDispatcher {
                if (info == null) {
                    uiState = uiState.copy(
                        isPrechecking = false,
                        precheckEvaluation = null,
                        precheckErrorLostConnection = true,
                    )
                } else {
                    val eval = PontWhitelistRepository.evaluate(
                        deviceInfo = info,
                        whitelist = activeWhitelist,
                        selectedVehicle = uiState.selectedVehicle,
                    )
                    uiState = uiState.copy(
                        isPrechecking = false,
                        precheckEvaluation = eval,
                        precheckErrorLostConnection = false,
                    )
                    appendLog("PRECHECK", "${info.model} | ${info.platform} | ${eval.compat}")
                }
            }
        }
    }

    private val installCancelRequested = AtomicBoolean(false)

    fun proceedFromStep4(): Boolean {
        if (!uiState.canProceedStep4) return false
        uiState = uiState.copy(currentStep = 5)
        return true
    }

    fun setCatalogApps(apps: List<CatalogApp>) {
        uiState = uiState.copy(
            catalogApps = apps,
            isLoadingCatalog = false,
            catalogError = false,
        )
    }

    fun loadCatalog(loader: () -> List<CatalogApp>?) {
        if (uiState.isLoadingCatalog) return
        uiState = uiState.copy(isLoadingCatalog = true, catalogError = false)
        ioExecutor.execute {
            val loaded = runCatching { loader() }.getOrNull()
            val installedMap = if (loaded != null && adbClient != null) {
                val versions = LinkedHashMap<String, String>()
                val distinctPkgs = loaded.map { it.packageName }.distinct()
                for (pkg in distinctPkgs) {
                    val info = adbClient.getInstalledPackageInfo(pkg)
                    if (info != null) {
                        versions[pkg] = info.versionName
                    }
                }
                versions
            } else {
                emptyMap()
            }
            mainDispatcher {
                if (loaded == null) {
                    uiState = uiState.copy(
                        isLoadingCatalog = false,
                        catalogError = true,
                    )
                } else {
                    uiState = uiState.copy(
                        catalogApps = loaded,
                        installedAppVersions = installedMap,
                        isLoadingCatalog = false,
                        catalogError = false,
                    )
                }
            }
        }
    }

    fun toggleAppSelection(appId: String) {
        val target = uiState.catalogApps.firstOrNull { it.id == appId } ?: return
        if (target.locked || uiState.isInstalling) return
        val next = uiState.selectedAppIds.toMutableSet()
        if (!next.add(appId)) {
            next.remove(appId)
        }
        uiState = uiState.copy(selectedAppIds = next)
    }

    fun startSelectedInstall(installer: PontAppInstaller, headUnitSdk: Int = 0) {
        val selected = uiState.catalogApps.filter { it.id in uiState.selectedAppIds && !it.locked }
        startInstallApps(selected, installer, headUnitSdk)
    }

    fun installSingleApp(app: CatalogApp, installer: PontAppInstaller, headUnitSdk: Int = 0) {
        if (app.locked) return
        startInstallApps(listOf(app), installer, headUnitSdk)
    }

    fun startInstallApps(
        appsToInstall: List<CatalogApp>,
        installer: PontAppInstaller,
        headUnitSdk: Int = 0,
    ) {
        if (appsToInstall.isEmpty() || !uiState.canInstallStep5) return
        if (uiState.precheckEvaluation?.compat == Compat.BLOCKED) return

        installCancelRequested.set(false)
        uiState = uiState.copy(
            isInstalling = true,
            currentInstallAppName = appsToInstall.first().name,
            currentInstallStage = InstallStage.DOWNLOAD,
            installSummary = null,
        )

        ioExecutor.execute {
            val summary = installer.installSelectedApps(
                apps = appsToInstall,
                headUnitSdk = headUnitSdk,
                isCancelled = { installCancelRequested.get() },
                onStage = { app, stage ->
                    mainDispatcher {
                        uiState = uiState.copy(
                            currentInstallAppName = app.name,
                            currentInstallStage = stage,
                        )
                    }
                },
            )
            val refreshedVersions = LinkedHashMap<String, String>(uiState.installedAppVersions)
            val updatedApps = uiState.catalogApps.map { existing ->
                val out = summary.outcomes[existing.id]
                when (out) {
                    is AppInstallOutcome.Success -> {
                        refreshedVersions[existing.packageName] = out.app.versionName
                        out.app
                    }
                    is AppInstallOutcome.Failed -> out.app
                    null -> existing
                }
            }
            mainDispatcher {
                val mergedResults = uiState.appInstallResults.toMutableMap()
                mergedResults.putAll(summary.outcomes)
                uiState = uiState.copy(
                    isInstalling = false,
                    currentInstallAppName = null,
                    currentInstallStage = null,
                    catalogApps = updatedApps,
                    installedAppVersions = refreshedVersions,
                    appInstallResults = mergedResults,
                    installSummary = summary.installedCount to summary.failedCount,
                    backups = (uiState.backups + summary.createdBackups).distinctBy { it.id },
                )
                appendLog("INSTALL", "${summary.installedCount}/${summary.installedCount + summary.failedCount}")
            }
        }
    }

    fun cancelInstallation() {
        installCancelRequested.set(true)
        appendLog("INSTALL_CANCEL", "user")
    }

    fun installLocalApk(
        apkFile: java.io.File,
        displayName: String,
        installer: PontAppInstaller,
        headUnitSdk: Int = 0,
        deleteAfterInstall: Boolean = false,
    ) {
        if (!uiState.canInstallStep5) return
        if (uiState.precheckEvaluation?.compat == Compat.BLOCKED) return

        installCancelRequested.set(false)
        uiState = uiState.copy(
            isInstalling = true,
            currentInstallAppName = displayName,
            currentInstallStage = InstallStage.VERIFY,
            localApkOutcome = null,
            installSummary = null,
        )

        ioExecutor.execute {
            val outcome = try {
                installer.installLocalApkFile(
                    apkFile = apkFile,
                    displayName = displayName,
                    headUnitSdk = headUnitSdk,
                    isCancelled = { installCancelRequested.get() },
                    onStage = { app, stage ->
                        mainDispatcher {
                            uiState = uiState.copy(
                                currentInstallAppName = app.name,
                                currentInstallStage = stage,
                            )
                        }
                    },
                )
            } finally {
                if (deleteAfterInstall) {
                    runCatching { apkFile.delete() }
                }
            }

            mainDispatcher {
                val refreshedVersions = LinkedHashMap<String, String>(uiState.installedAppVersions)
                val updatedBackups = if (outcome is AppInstallOutcome.Success) {
                    if (outcome.app.packageName.isNotBlank()) {
                        refreshedVersions[outcome.app.packageName] = "local"
                    }
                    if (outcome.backup != null) {
                        (uiState.backups + outcome.backup).distinctBy { it.id }
                    } else {
                        uiState.backups
                    }
                } else {
                    uiState.backups
                }
                uiState = uiState.copy(
                    isInstalling = false,
                    currentInstallAppName = null,
                    currentInstallStage = null,
                    installedAppVersions = refreshedVersions,
                    localApkOutcome = outcome,
                    installSummary = if (outcome is AppInstallOutcome.Success) 1 to 0 else 0 to 1,
                    backups = updatedBackups,
                )
                appendLog(
                    "LOCAL_INSTALL",
                    when (outcome) {
                        is AppInstallOutcome.Success -> "OK:${outcome.app.packageName}"
                        is AppInstallOutcome.Failed -> "ERR:${outcome.app.name}"
                    },
                )
            }
        }
    }

    fun proceedFromStep5(): Boolean {
        if (!uiState.canProceedStep5) return false
        uiState = uiState.copy(currentStep = 6)
        return true
    }

    fun stopPrecheckAndDisconnect() {
        adbClient?.disconnect()
        appendLog("PRECHECK_STOP", "disconnect")
        uiState = uiState.copy(
            connectedDeviceLabel = null,
            precheckEvaluation = null,
            precheckErrorLostConnection = false,
            currentStep = 3,
        )
    }

    fun openStoreStep() {
        if (!uiState.connectedDeviceLabel.isNullOrBlank()) {
            uiState = uiState.copy(activeTab = PontTab.ASSISTANT, currentStep = 5)
        }
    }

    fun openExtrasTab() {
        uiState = uiState.copy(activeTab = PontTab.EXTRAS)
    }

    fun startNewInstallFromStep6() {
        if (uiState.isInstalling) return
        uiState = uiState.copy(
            activeTab = PontTab.ASSISTANT,
            currentStep = 5,
            installSummary = null,
            selectedAppIds = emptySet(),
        )
    }

    fun goToPreviousStep() {
        if (uiState.currentStep > 1 && !uiState.isInstalling) {
            uiState = uiState.copy(currentStep = uiState.currentStep - 1)
        }
    }
}
