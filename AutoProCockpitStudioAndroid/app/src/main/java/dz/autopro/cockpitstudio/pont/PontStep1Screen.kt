package dz.autopro.cockpitstudio.pont

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dz.autopro.cockpitstudio.CockpitStudioActivity
import dz.autopro.cockpitstudio.CommunityPackActivity
import dz.autopro.cockpitstudio.R
import kotlinx.coroutines.launch

internal fun readDeviceBatteryPercent(context: Context): Int {
    val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    if (sticky != null) {
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
            return ((level * 100f) / scale).toInt().coerceIn(0, 100)
        }
    }
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    return if (cap in 0..100) cap else 100
}

@Composable
fun PontStep1Screen(
    state: PontUiState,
    onToggleCable: (Boolean) -> Unit,
    onToggleOtg: (Boolean) -> Unit,
    onToggleAcc: (Boolean) -> Unit,
    onToggleParked: (Boolean) -> Unit,
    onBatteryMeasured: (Int) -> Unit,
    onOpenCableHelp: () -> Unit,
    onCloseCableHelp: () -> Unit,
    onReadyClick: () -> Unit,
    adbClient: AdbClient? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val healthScanner = remember(adbClient) { adbClient?.let { AdbHeadUnitHealthScanner(it) } }
    val scanState = if (healthScanner != null) {
        healthScanner.scanState.collectAsState().value
    } else {
        HealthScanState.Idle
    }
    var showAuditHint by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        onBatteryMeasured(readDeviceBatteryPercent(context))
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onBatteryMeasured(readDeviceBatteryPercent(context))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(id = R.string.pont_step1_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Text(
            text = stringResource(id = R.string.pont_step1_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF94A3B8),
        )

        // Illustration OTG sans texte embarqué
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(1.dp, Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_pont_otg_cables),
                    contentDescription = stringResource(id = R.string.pont_step1_image_desc),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(id = R.string.pont_step1_image_caption),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFCBD5E1),
                )
            }
        }

        OutlinedButton(
            onClick = onOpenCableHelp,
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, Color(0xFF22D3EE)),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text(
                text = stringResource(id = R.string.pont_step1_no_cable),
                color = Color(0xFF22D3EE),
            )
        }

        // Accès direct de test : Geely Cockpit Master (dadb Wi-Fi :5555) & Audit Santé lecture seule
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1B2A)),
            border = BorderStroke(1.dp, Color(0xFF06B6D4)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "TEST RAPIDE · GEELY MASTER & AUDIT SANTÉ",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF22D3EE),
                )
                Text(
                    text = "Ouvre les outils avancés (traduction Flyme Auto / IPK, installation launcher -r -g, options Sunray / VHAL) ou lance un audit santé lecture seule.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1),
                )
                Button(
                    onClick = {
                        context.startActivity(Intent(context, CockpitStudioActivity::class.java))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF06B6D4),
                        contentColor = Color(0xFF020617),
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "Ouvrir Geely Cockpit Master (Wi-Fi :5555)",
                        fontWeight = FontWeight.Bold,
                    )
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(context, CommunityPackActivity::class.java))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "Ouvrir Pack Modulaire (pack.json)",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (healthScanner == null || state.connectedDeviceLabel.isNullOrBlank()) {
                            showAuditHint = true
                        } else {
                            showAuditHint = false
                            scope.launch { healthScanner.scan() }
                        }
                    },
                    enabled = scanState !is HealthScanState.Scanning,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, Color(0xFF10B981)),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (scanState is HealthScanState.Scanning) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .height(16.dp)
                                .width(16.dp),
                            color = Color(0xFF10B981),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Audit lecture seule en cours...", color = Color(0xFF10B981))
                    } else {
                        Text("Audit Santé Autoradio (Lecture seule)", color = Color(0xFF10B981))
                    }
                }
                if (showAuditHint && (healthScanner == null || state.connectedDeviceLabel.isNullOrBlank())) {
                    Text(
                        text = "Connecte d’abord l’autoradio à l’étape 3 pour lancer l’audit santé sur la session Pont, ou utilise « Ouvrir Geely Cockpit Master » en Wi-Fi :5555.",
                        fontSize = 11.sp,
                        color = Color(0xFFFBBF24),
                    )
                }
                when (scanState) {
                    is HealthScanState.Success -> {
                        val r = scanState.report
                        Text(
                            text = "${r.formattedSummaryLine()}\nRAM : ${r.formattedRam()} · Android ${r.androidVersion ?: "—"} · Clés détectées : ${r.detectedProprietaryKeys.size}",
                            fontSize = 11.sp,
                            color = Color(0xFF6EE7B7),
                        )
                    }
                    is HealthScanState.Error -> {
                        Text(
                            text = scanState.message,
                            fontSize = 11.sp,
                            color = Color(0xFFFCA5A5),
                        )
                    }
                    else -> Unit
                }
            }
        }

        // 2e position avec les OTG : carte publicitaire AutoProdz Launcher + image promo
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0E293B)),
            border = BorderStroke(1.5.dp, Color(0xFFFBBF24)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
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
                    text = stringResource(id = R.string.pont_promo_launcher_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = stringResource(id = R.string.pont_promo_launcher_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFE2E8F0),
                )
                Text(
                    text = stringResource(id = R.string.pont_promo_launcher_cta_hint),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF22D3EE),
                )
            }
        }

        // 3 cartes à cocher + carte sécurité véhicule à l'arrêt
        PontCheckCard(
            title = stringResource(id = R.string.pont_prep_cable_title),
            detail = stringResource(id = R.string.pont_prep_cable_detail),
            checked = state.cableReady,
            onCheckedChange = onToggleCable,
        )

        PontCheckCard(
            title = stringResource(id = R.string.pont_prep_otg_title),
            detail = stringResource(id = R.string.pont_prep_otg_switch),
            checked = state.otgEnabled,
            onCheckedChange = onToggleOtg,
        )

        PontCheckCard(
            title = stringResource(id = R.string.pont_prep_acc_title),
            detail = stringResource(id = R.string.pont_prep_acc_body),
            checked = state.accModeReady,
            onCheckedChange = onToggleAcc,
        )

        PontCheckCard(
            title = stringResource(id = R.string.pont_prep_parked),
            detail = null,
            checked = state.vehicleParked,
            onCheckedChange = onToggleParked,
            accentBorder = Color(0xFFFBBF24),
        )

        // Niveau de batterie automatique
        val batteryBorder = if (state.isBatteryLow) Color(0xFFEF4444) else Color(0xFF10B981)
        val batteryBg = if (state.isBatteryLow) Color(0xFF2A0E14) else Color(0xFF0A221A)
        Card(
            colors = CardDefaults.cardColors(containerColor = batteryBg),
            border = BorderStroke(1.dp, batteryBorder),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (state.isBatteryLow) {
                    stringResource(id = R.string.pont_prep_battery_low, state.batteryPercent)
                } else {
                    stringResource(id = R.string.pont_prep_battery, 30)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.isBatteryLow) Color(0xFFFCA5A5) else Color(0xFF6EE7B7),
                modifier = Modifier.padding(12.dp),
            )
        }

        Button(
            onClick = onReadyClick,
            enabled = state.canProceedStep1,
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
                text = stringResource(id = R.string.pont_step1_ready),
                fontWeight = FontWeight.Bold,
            )
        }
    }

    if (state.showCableHelp) {
        AlertDialog(
            onDismissRequest = onCloseCableHelp,
            containerColor = Color(0xFF0F172A),
            title = {
                Text(
                    text = stringResource(id = R.string.pont_cable_help_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(id = R.string.pont_cable_help_body),
                        color = Color(0xFFE2E8F0),
                    )
                    Text(
                        text = stringResource(id = R.string.pont_cable_help_wifi),
                        color = Color(0xFF22D3EE),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onCloseCableHelp) {
                    Text(
                        text = stringResource(id = R.string.pont_common_close),
                        color = Color(0xFF22D3EE),
                    )
                }
            },
        )
    }
}

@Composable
private fun PontCheckCard(
    title: String,
    detail: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    accentBorder: Color = Color(0xFF1E293B),
) {
    val borderColor = if (checked) Color(0xFF22D3EE) else accentBorder
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = CheckboxDefaults.colors(
                    checkedColor = Color(0xFF22D3EE),
                    uncheckedColor = Color(0xFF64748B),
                    checkmarkColor = Color(0xFF020617),
                ),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                if (!detail.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8),
                    )
                }
            }
        }
    }
}
