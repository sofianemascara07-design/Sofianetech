package dz.autopro.cockpitstudio.pont

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.autopro.cockpitstudio.R

@Composable
fun PontStep5Screen(
    state: PontUiState,
    onLoadCatalog: () -> Unit,
    onToggleSelectApp: (String) -> Unit,
    onInstallSelectedClick: () -> Unit,
    onInstallSingleClick: (CatalogApp) -> Unit,
    onPickLocalApkClick: () -> Unit = {},
    onCancelInstallClick: () -> Unit,
    onNextClick: () -> Unit,
) {
    LaunchedEffect(Unit) {
        if (state.catalogApps.isEmpty() && !state.isLoadingCatalog) {
            onLoadCatalog()
        }
    }

    val groupedApps = state.catalogApps.groupBy { it.category.ifBlank { "-" } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(id = R.string.pont_step5_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        Text(
            text = stringResource(id = R.string.pont_catalog_title),
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFF94A3B8),
        )

        if (state.isInstalling) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1D0A)),
                border = BorderStroke(1.dp, Color(0xFFFBBF24)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val appName = state.currentInstallAppName.orEmpty()
                    val progressText = when (state.currentInstallStage) {
                        InstallStage.DOWNLOAD -> stringResource(id = R.string.pont_install_progress_download, appName)
                        InstallStage.VERIFY -> stringResource(id = R.string.pont_install_progress_verify, appName)
                        InstallStage.BACKUP -> stringResource(id = R.string.pont_install_progress_backup)
                        InstallStage.INSTALL -> stringResource(id = R.string.pont_install_progress_install, appName)
                        null -> stringResource(id = R.string.pont_common_loading)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = Color(0xFFFBBF24),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                    Text(
                        text = stringResource(id = R.string.pont_install_dont_disconnect),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFDE68A),
                    )
                    OutlinedButton(
                        onClick = onCancelInstallClick,
                        border = BorderStroke(1.dp, Color(0xFFFBBF24)),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_common_cancel),
                            color = Color(0xFFFDE68A),
                        )
                    }
                }
            }
        }

        val summary = state.installSummary
        if (summary != null && !state.isInstalling) {
            val allOk = summary.second == 0
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (allOk) Color(0xFF0A221A) else Color(0xFF2B1D0A),
                ),
                border = BorderStroke(
                    1.dp,
                    if (allOk) Color(0xFF10B981) else Color(0xFFFBBF24),
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(
                        id = R.string.pont_install_summary,
                        summary.first,
                        summary.second,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (allOk) Color(0xFF6EE7B7) else Color(0xFFFDE68A),
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        LocalApkInstallCard(
            canInstall = state.canInstallStep5,
            outcome = state.localApkOutcome,
            onPickLocalApkClick = onPickLocalApkClick,
        )

        if (state.isLoadingCatalog) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFF22D3EE),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(id = R.string.pont_catalog_loading),
                        color = Color.White,
                    )
                }
            }
        } else if (state.catalogError) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2A0E14)),
                border = BorderStroke(1.dp, Color(0xFFEF4444)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(id = R.string.pont_catalog_error),
                        color = Color(0xFFFCA5A5),
                    )
                    OutlinedButton(
                        onClick = onLoadCatalog,
                        border = BorderStroke(1.dp, Color(0xFFEF4444)),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_common_retry),
                            color = Color(0xFFFCA5A5),
                        )
                    }
                }
            }
        } else if (state.catalogApps.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_catalog_empty),
                    color = Color(0xFF94A3B8),
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            val launcherProApp = state.catalogApps.firstOrNull { it.id == "autoprodz-launcher-pro" }
            if (launcherProApp != null) {
                LauncherProSpotlightCard(
                    app = launcherProApp,
                    connectedViaUsb = state.connectedDeviceLabel?.contains("USB", ignoreCase = true) == true,
                    installedVersion = state.installedAppVersions[launcherProApp.packageName],
                    outcome = state.appInstallResults[launcherProApp.id],
                    canInstall = state.canInstallStep5 && !launcherProApp.locked,
                    onInstallClick = { onInstallSingleClick(launcherProApp) },
                )
            }

            val selectedCount = state.selectedAppIds.size
            if (selectedCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = pluralStringResource(
                            id = R.plurals.pont_selected_count,
                            count = selectedCount,
                            selectedCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF22D3EE),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Button(
                        onClick = onInstallSelectedClick,
                        enabled = state.canInstallStep5,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF10B981),
                            contentColor = Color(0xFF020617),
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_install_selected),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            for ((categoryName, appsInGroup) in groupedApps) {
                if (categoryName != "-") {
                    Text(
                        text = categoryName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF22D3EE),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                for (app in appsInGroup) {
                    val isSelected = app.id in state.selectedAppIds
                    val installedVer = state.installedAppVersions[app.packageName]
                    val outcome = state.appInstallResults[app.id]

                    CatalogAppCard(
                        app = app,
                        selected = isSelected,
                        installedVersion = installedVer,
                        outcome = outcome,
                        canInstall = state.canInstallStep5 && !app.locked,
                        isInstalling = state.isInstalling,
                        onToggleSelect = { onToggleSelectApp(app.id) },
                        onInstallSingle = { onInstallSingleClick(app) },
                    )
                }
            }
        }

        if (state.canProceedStep5) {
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onNextClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF22D3EE),
                    contentColor = Color(0xFF020617),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_common_next),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun CatalogAppCard(
    app: CatalogApp,
    selected: Boolean,
    installedVersion: String?,
    outcome: AppInstallOutcome?,
    canInstall: Boolean,
    isInstalling: Boolean,
    onToggleSelect: () -> Unit,
    onInstallSingle: () -> Unit,
) {
    val borderColor = when {
        outcome is AppInstallOutcome.Success -> Color(0xFF10B981)
        outcome is AppInstallOutcome.Failed -> Color(0xFFEF4444)
        selected -> Color(0xFF22D3EE)
        else -> Color(0xFF1E293B)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !app.locked && !isInstalling) { onToggleSelect() },
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() },
                    enabled = !app.locked && !isInstalling,
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF22D3EE),
                        uncheckedColor = Color(0xFF64748B),
                    ),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (app.locked) Color(0xFF64748B) else Color.White,
                    )
                    Text(
                        text = "${stringResource(id = R.string.pont_app_version, app.versionName)} · ${
                            stringResource(id = R.string.pont_app_size, PontCatalogRepository.formatMegabytes(app.sizeBytes))
                        }",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8),
                    )
                    Text(
                        text = stringResource(id = R.string.pont_app_source, app.source),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8),
                    )
                }

                if (app.locked) {
                    Text(
                        text = stringResource(id = R.string.pont_extras_locked),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFBBF24),
                    )
                } else {
                    val actionLabelRes = if (installedVersion != null) {
                        R.string.pont_app_update
                    } else {
                        R.string.pont_app_install
                    }
                    OutlinedButton(
                        onClick = onInstallSingle,
                        enabled = canInstall,
                        border = BorderStroke(1.dp, Color(0xFF22D3EE)),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(id = actionLabelRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF22D3EE),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (app.hasVerifiedDigest) {
                    Text(
                        text = stringResource(id = R.string.pont_app_verified),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF6EE7B7),
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (installedVersion != null) {
                    Text(
                        text = "${stringResource(id = R.string.pont_app_installed)} ($installedVersion)",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF38BDF8),
                    )
                }
            }

            if (outcome != null) {
                val msgUi = mapInstallOutcomeToUi(outcome)
                val outcomeText = when {
                    msgUi.arg1 != null && msgUi.arg2 != null ->
                        stringResource(id = msgUi.messageResId, msgUi.arg1, msgUi.arg2)
                    msgUi.arg1 != null ->
                        stringResource(id = msgUi.messageResId, msgUi.arg1)
                    else ->
                        stringResource(id = msgUi.messageResId)
                }
                Text(
                    text = outcomeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (outcome is AppInstallOutcome.Success) Color(0xFF6EE7B7) else Color(0xFFFCA5A5),
                )
            }
        }
    }
}

@Composable
private fun LocalApkInstallCard(
    canInstall: Boolean,
    outcome: AppInstallOutcome?,
    onPickLocalApkClick: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        border = BorderStroke(1.dp, Color(0xFF22D3EE)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(id = R.string.pont_local_apk_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF22D3EE),
            )
            Text(
                text = stringResource(id = R.string.pont_local_apk_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = stringResource(id = R.string.pont_local_apk_desc),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFCBD5E1),
            )
            Button(
                onClick = onPickLocalApkClick,
                enabled = canInstall,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF22D3EE),
                    contentColor = Color(0xFF020617),
                    disabledContainerColor = Color(0xFF1E293B),
                    disabledContentColor = Color(0xFF64748B),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_local_apk_pick_button),
                    fontWeight = FontWeight.Bold,
                )
            }
            if (outcome != null) {
                val msgUi = mapInstallOutcomeToUi(outcome)
                val outcomeText = when {
                    msgUi.arg1 != null && msgUi.arg2 != null ->
                        stringResource(id = msgUi.messageResId, msgUi.arg1, msgUi.arg2)
                    msgUi.arg1 != null ->
                        stringResource(id = msgUi.messageResId, msgUi.arg1)
                    else ->
                        stringResource(id = msgUi.messageResId)
                }
                Text(
                    text = outcomeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (outcome is AppInstallOutcome.Success) Color(0xFF6EE7B7) else Color(0xFFFCA5A5),
                )
            }
        }
    }
}

@Composable
private fun LauncherProSpotlightCard(
    app: CatalogApp,
    connectedViaUsb: Boolean,
    installedVersion: String?,
    outcome: AppInstallOutcome?,
    canInstall: Boolean,
    onInstallClick: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0E293B)),
        border = BorderStroke(1.5.dp, Color(0xFFFBBF24)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(id = R.string.pont_promo_launcher_badge),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFBBF24),
            )
            Image(
                painter = painterResource(id = R.drawable.img_pont_launcher_promo),
                contentDescription = stringResource(id = R.string.pont_promo_launcher_image_desc),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp)),
            )
            Text(
                text = stringResource(id = R.string.pont_step5_launcher_pro_banner),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFFDE68A),
            )
            Text(
                text = app.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = stringResource(
                    id = if (connectedViaUsb) R.string.pont_step5_via_usb else R.string.pont_step5_via_wifi,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF22D3EE),
            )
            Text(
                text = "${stringResource(id = R.string.pont_app_version, app.versionName)} · ${app.packageName}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF94A3B8),
            )
            if (installedVersion != null) {
                Text(
                    text = "${stringResource(id = R.string.pont_app_installed)} ($installedVersion)",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF38BDF8),
                )
            }
            if (app.locked) {
                Text(
                    text = stringResource(id = R.string.pont_extras_locked),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFBBF24),
                )
            } else {
                Button(
                    onClick = onInstallClick,
                    enabled = canInstall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFBBF24),
                        contentColor = Color(0xFF020617),
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = stringResource(
                            id = if (installedVersion != null) {
                                R.string.pont_step5_launcher_pro_update
                            } else {
                                R.string.pont_step5_launcher_pro_cta
                            },
                        ),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (outcome != null) {
                val msgUi = mapInstallOutcomeToUi(outcome)
                val outcomeText = when {
                    msgUi.arg1 != null && msgUi.arg2 != null ->
                        stringResource(id = msgUi.messageResId, msgUi.arg1, msgUi.arg2)
                    msgUi.arg1 != null ->
                        stringResource(id = msgUi.messageResId, msgUi.arg1)
                    else ->
                        stringResource(id = msgUi.messageResId)
                }
                Text(
                    text = outcomeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (outcome is AppInstallOutcome.Success) Color(0xFF6EE7B7) else Color(0xFFFCA5A5),
                )
            }
        }
    }
}

