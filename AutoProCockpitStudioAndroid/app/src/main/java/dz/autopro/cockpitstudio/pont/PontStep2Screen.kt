package dz.autopro.cockpitstudio.pont

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.autopro.cockpitstudio.R
import dz.autopro.cockpitstudio.geely.BoostConfig
import dz.autopro.cockpitstudio.geely.BoostStepResult
import dz.autopro.cockpitstudio.geely.BoostStepStatus
import dz.autopro.cockpitstudio.geely.CockpitStudioBoostManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PontStep2Screen(
    state: PontUiState,
    onVehiclesLoaded: (List<PontVehicle>) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectVehicle: (PontVehicle) -> Unit,
    onToggleAdbConfirmed: (Boolean) -> Unit,
    onDoneClick: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val boostManager = remember(context) { CockpitStudioBoostManager(context) }

    var boostIp by remember { mutableStateOf(state.wifiIp.ifBlank { "192.168.43.100" }) }
    var boostLocale by remember { mutableStateOf("fr-FR") }
    var boostApkFile by remember { mutableStateOf<File?>(null) }
    var boostApkName by remember { mutableStateOf<String?>(null) }
    var boostRunning by remember { mutableStateOf(false) }
    var boostProgress by remember { mutableFloatStateOf(0f) }
    val boostResults = remember { mutableStateListOf<BoostStepResult>() }

    val boostApkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    var name = "launcher.apk"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                val raw = c.getString(idx)
                                if (!raw.isNullOrBlank()) name = raw
                            }
                        }
                    }
                    val target = File(context.cacheDir, "boost_launcher.apk")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException("APK illisible")
                    require(target.length() > 0L) { "APK vide" }
                    target to name
                }
            }
            copied.onSuccess { (file, name) ->
                boostApkFile = file
                boostApkName = name
            }
        }
    }

    LaunchedEffect(state.vehicles.isEmpty()) {
        if (state.vehicles.isEmpty()) {
            onVehiclesLoaded(PontVehicleRepository.loadFromResources(context))
        }
    }

    val grouped = PontVehicleRepository.filterAndGroupByBrand(
        vehicles = state.vehicles,
        query = state.vehicleSearchQuery,
    )
    val selected = state.selectedVehicle

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(id = R.string.pont_step2_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        // Carte bien apparente : Boost Complet Geely / Flyme Auto (5 étapes)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0A2033)),
            border = BorderStroke(2.dp, Color(0xFF10B981)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "BOOST COMPLET · FLYME AUTO / GKUI (5 ÉTAPES)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF34D399),
                )
                Text(
                    text = "Sauvegarde auto, déblocage CarPlay/AA + dock 6 slots + fenêtres libres, langue système, et installation optionnelle d’AutoProdz Launcher Pro (ADB Wi-Fi :5555).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFE2E8F0),
                )
                OutlinedTextField(
                    value = boostIp,
                    onValueChange = { boostIp = it },
                    label = { Text("IP ADB Wi-Fi (:5555)", fontSize = 11.sp) },
                    singleLine = true,
                    enabled = !boostRunning,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color(0xFF020617),
                        unfocusedContainerColor = Color(0xFF020617),
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("fr-FR" to "FR", "en-US" to "EN", "ar-DZ" to "AR").forEach { (tag, label) ->
                        val active = boostLocale == tag
                        OutlinedButton(
                            onClick = { boostLocale = tag },
                            enabled = !boostRunning,
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, if (active) Color(0xFF10B981) else Color(0xFF334155)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (active) Color(0xFF10B981).copy(alpha = 0.22f) else Color.Transparent,
                            ),
                        ) {
                            Text(
                                text = label,
                                color = if (active) Color(0xFF6EE7B7) else Color(0xFF94A3B8),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { boostApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                    enabled = !boostRunning,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, Color(0xFF22D3EE)),
                ) {
                    Text(
                        text = boostApkName?.let { "Launcher APK : $it" } ?: "Choisir APK Launcher (optionnel)",
                        color = Color(0xFF22D3EE),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = {
                        if (boostRunning) return@Button
                        boostResults.clear()
                        boostProgress = 0.05f
                        boostRunning = true
                        scope.launch {
                            try {
                                boostManager.runFullBoost(
                                    BoostConfig(
                                        host = boostIp,
                                        port = 5555,
                                        langTag = boostLocale,
                                        leftHandDrive = true,
                                        panelSlots = 6,
                                        launcherApk = boostApkFile,
                                    )
                                ).collect { step ->
                                    boostProgress = step.stepIndex.toFloat() / step.totalSteps.coerceAtLeast(1)
                                    val idx = boostResults.indexOfFirst { it.stepIndex == step.stepIndex }
                                    if (idx >= 0) boostResults[idx] = step else boostResults.add(step)
                                }
                            } finally {
                                boostRunning = false
                            }
                        }
                    },
                    enabled = !boostRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color(0xFF020617),
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = if (boostRunning) "Boost en cours..." else "Lancer Boost Complet (5 étapes)",
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                if (boostRunning || boostResults.isNotEmpty()) {
                    LinearProgressIndicator(
                        progress = { boostProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = Color(0xFF10B981),
                        trackColor = Color(0xFF1E293B),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        boostResults.forEach { r ->
                            val (icon, col) = when (r.status) {
                                BoostStepStatus.RUNNING -> "⏳" to Color(0xFF22D3EE)
                                BoostStepStatus.SUCCESS -> "✓" to Color(0xFF6EE7B7)
                                BoostStepStatus.WARNING -> "⚠" to Color(0xFFFBBF24)
                                BoostStepStatus.SKIPPED -> "•" to Color(0xFF94A3B8)
                                BoostStepStatus.ERROR -> "✕" to Color(0xFFFCA5A5)
                            }
                            Text(
                                text = "$icon [${r.stepIndex}/${r.totalSteps}] ${r.title} : ${r.detail}",
                                color = col,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = stringResource(id = R.string.pont_step2_pick_vehicle),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFFE2E8F0),
        )

        OutlinedTextField(
            value = state.vehicleSearchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = {
                Text(
                    text = stringResource(id = R.string.pont_step2_search_hint),
                    color = Color(0xFF64748B),
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFF22D3EE),
                unfocusedBorderColor = Color(0xFF334155),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF020617),
                unfocusedContainerColor = Color(0xFF020617),
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        grouped.forEach { (brand, models) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = brand,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF22D3EE),
                    )
                    Text(
                        text = pluralStringResource(
                            id = R.plurals.pont_brand_model_count,
                            count = models.size,
                            models.size,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF94A3B8),
                    )
                }

                models.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { vehicle ->
                            val isSelected = selected?.id == vehicle.id
                            val isAdbRestricted = vehicle.status == "adb_restricted"
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) Color(0xFF0E293B) else Color(0xFF0F172A),
                                ),
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = when {
                                        isSelected -> Color(0xFF22D3EE)
                                        isAdbRestricted -> Color(0xFFB45309)
                                        else -> Color(0xFF1E293B)
                                    },
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onSelectVehicle(vehicle) },
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = vehicle.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Color(0xFF22D3EE) else Color.White,
                                        textAlign = TextAlign.Center,
                                    )
                                    if (isAdbRestricted) {
                                        Text(
                                            text = stringResource(id = R.string.pont_vehicle_adb_restricted_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFFBBF24),
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Indication du véhicule sélectionné ou absent
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(
                1.dp,
                if (selected != null) Color(0xFF22D3EE) else Color(0xFF334155),
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (selected == null) {
                    Text(
                        text = stringResource(id = R.string.pont_step2_none_selected),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFBBF24),
                    )
                } else {
                    val displayLabel = if (selected.id == "autre-modele") {
                        stringResource(id = R.string.pont_step2_model_missing)
                    } else {
                        "${selected.brand} ${selected.name}"
                    }
                    Text(
                        text = stringResource(id = R.string.pont_step2_selected, displayLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF6EE7B7),
                    )
                    val issueNote = selected.adbIssueNote
                    if (!issueNote.isNullOrBlank()) {
                        Text(
                            text = issueNote,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFBBF24),
                        )
                    }
                    if (selected.adbSteps.isNotEmpty()) {
                        selected.adbSteps.forEachIndexed { idx, stepText ->
                            Text(
                                text = "${idx + 1}. $stepText",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE2E8F0),
                            )
                        }
                    }
                }
            }
        }

        // Explication activation ADB (sans aucun stockage/génération de mot de passe)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(1.dp, Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_step2_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
                Text(
                    text = stringResource(id = R.string.pont_step2_warning),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFBBF24),
                )
                Text(
                    text = stringResource(id = R.string.pont_step2_password_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(
                1.dp,
                if (state.adbActivationConfirmed) Color(0xFF22D3EE) else Color(0xFF1E293B),
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleAdbConfirmed(!state.adbActivationConfirmed) },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = state.adbActivationConfirmed,
                    onCheckedChange = onToggleAdbConfirmed,
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF22D3EE),
                        uncheckedColor = Color(0xFF64748B),
                        checkmarkColor = Color(0xFF020617),
                    ),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.pont_step2_confirm),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Button(
            onClick = onDoneClick,
            enabled = state.canProceedStep2,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF10B981),
                contentColor = Color(0xFF020617),
                disabledContainerColor = Color(0xFF1E293B),
                disabledContentColor = Color(0xFF64748B),
            ),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text(
                text = stringResource(id = R.string.pont_step2_button_done),
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
