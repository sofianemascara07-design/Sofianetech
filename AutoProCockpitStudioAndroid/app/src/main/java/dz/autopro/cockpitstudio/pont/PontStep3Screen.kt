package dz.autopro.cockpitstudio.pont

import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dz.autopro.cockpitstudio.R

private const val PONT_WIFI_PREFS = "pont_wifi_prefs"
private const val KEY_LAST_HOST = "last_wifi_host"
private const val KEY_LAST_PORT = "last_wifi_port"

@Composable
fun PontStep3Screen(
    state: PontUiState,
    onSelectConnectMode: (PontConnectMode) -> Unit,
    onRefreshUsbDevicesClick: () -> Unit,
    onSelectUsbDevice: (String) -> Unit,
    onConnectUsbClick: () -> Unit,
    onInitSavedEndpoint: (String?, Int?) -> Unit,
    onIpChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onPairingCodeChange: (String) -> Unit,
    onConnectClick: ((String, Int) -> Unit) -> Unit,
    onCancelClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onNextClick: () -> Unit,
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences(PONT_WIFI_PREFS, Context.MODE_PRIVATE)
        val savedHost = prefs.getString(KEY_LAST_HOST, null)
        val savedPort = if (prefs.contains(KEY_LAST_PORT)) prefs.getInt(KEY_LAST_PORT, 5555) else null
        onInitSavedEndpoint(savedHost, savedPort)
    }

    LaunchedEffect(state.connectMode) {
        if (state.connectMode == PontConnectMode.USB_OTG) {
            onRefreshUsbDevicesClick()
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0xFF22D3EE),
        unfocusedBorderColor = Color(0xFF334155),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedContainerColor = Color(0xFF020617),
        unfocusedContainerColor = Color(0xFF020617),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(id = R.string.pont_step3_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        val selectedVehicle = state.selectedVehicle
        val issueNote = selectedVehicle?.adbIssueNote
        if (selectedVehicle != null && !issueNote.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF231807)),
                border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(
                        id = R.string.pont_step3_vehicle_adb_notice,
                        selectedVehicle.name,
                        issueNote,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFFDE68A),
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val usbActive = state.connectMode == PontConnectMode.USB_OTG
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (usbActive) Color(0xFF0E293B) else Color(0xFF0F172A),
                ),
                border = BorderStroke(
                    1.dp,
                    if (usbActive) Color(0xFF22D3EE) else Color(0xFF334155),
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = !state.isConnecting) {
                        onSelectConnectMode(PontConnectMode.USB_OTG)
                    },
            ) {
                Text(
                    text = stringResource(id = R.string.pont_connect_mode_usb),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (usbActive) Color(0xFF22D3EE) else Color(0xFF94A3B8),
                    modifier = Modifier.padding(12.dp),
                )
            }

            val wifiActive = state.connectMode == PontConnectMode.WIFI
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (wifiActive) Color(0xFF0E293B) else Color(0xFF0F172A),
                ),
                border = BorderStroke(
                    1.dp,
                    if (wifiActive) Color(0xFF22D3EE) else Color(0xFF334155),
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = !state.isConnecting) {
                        onSelectConnectMode(PontConnectMode.WIFI)
                    },
            ) {
                Text(
                    text = stringResource(id = R.string.pont_connect_mode_wifi),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (wifiActive) Color(0xFF22D3EE) else Color(0xFF94A3B8),
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (state.connectMode == PontConnectMode.USB_OTG) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_connect_usb_instructions),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1),
                    modifier = Modifier.padding(12.dp),
                )
            }

            OutlinedButton(
                onClick = onRefreshUsbDevicesClick,
                enabled = !state.isConnecting,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, Color(0xFF334155)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_connect_usb_scan),
                    color = Color(0xFF22D3EE),
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (state.usbOtgDevices.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    border = BorderStroke(1.dp, Color(0xFF334155)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(id = R.string.pont_connect_usb_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            } else {
                for (dev in state.usbOtgDevices) {
                    val isSelected = dev.deviceKey == state.selectedUsbDeviceKey
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) Color(0xFF0E293B) else Color(0xFF0F172A),
                        ),
                        border = BorderStroke(
                            1.dp,
                            when {
                                !dev.hasAdbInterface -> Color(0xFFF59E0B)
                                isSelected -> Color(0xFF22D3EE)
                                else -> Color(0xFF334155)
                            },
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !state.isConnecting) {
                                onSelectUsbDevice(dev.deviceKey)
                            },
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = dev.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            Text(
                                text = if (dev.hasAdbInterface) {
                                    stringResource(id = R.string.pont_connect_usb_ready)
                                } else {
                                    stringResource(id = R.string.pont_connect_usb_no_adb)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (dev.hasAdbInterface) Color(0xFF6EE7B7) else Color(0xFFFBBF24),
                            )
                        }
                    }
                }
            }
        } else {
            Text(
                text = stringResource(id = R.string.pont_connect_wifi_ip_label),
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFFCBD5E1),
            )
            OutlinedTextField(
                value = state.wifiIp,
                onValueChange = onIpChange,
                enabled = !state.isConnecting,
                placeholder = {
                    Text(
                        text = stringResource(id = R.string.pont_connect_wifi_ip_hint),
                        color = Color(0xFF64748B),
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = stringResource(id = R.string.pont_connect_wifi_port_label),
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFFCBD5E1),
            )
            OutlinedTextField(
                value = state.wifiPort,
                onValueChange = onPortChange,
                enabled = !state.isConnecting,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = stringResource(id = R.string.pont_connect_wifi_pair_label),
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFFCBD5E1),
            )
            OutlinedTextField(
                value = state.wifiPairingCode,
                onValueChange = onPairingCodeChange,
                enabled = !state.isConnecting,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(id = R.string.pont_connect_wifi_pair_help),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF94A3B8),
            )
        }

        if (state.isConnecting) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                border = BorderStroke(1.dp, Color(0xFF22D3EE)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFF22D3EE),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(id = R.string.pont_connect_in_progress),
                        color = Color.White,
                    )
                }
            }

            OutlinedButton(
                onClick = onCancelClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                border = BorderStroke(1.dp, Color(0xFFEF4444)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_common_cancel),
                    color = Color(0xFFFCA5A5),
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        val err = state.connectError
        if (err != null) {
            val errMsg = if (err.formatArg != null) {
                stringResource(id = err.messageResId, err.formatArg)
            } else {
                stringResource(id = err.messageResId)
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2A0E14)),
                border = BorderStroke(1.dp, Color(0xFFEF4444)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = errMsg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFFCA5A5),
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        val connectedLabel = state.connectedDeviceLabel
        if (!connectedLabel.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0A221A)),
                border = BorderStroke(1.dp, Color(0xFF10B981)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_connect_success, connectedLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF6EE7B7),
                    modifier = Modifier.padding(12.dp),
                )
            }

            OutlinedButton(
                onClick = onDisconnectClick,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, Color(0xFF475569)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_connect_disconnect),
                    color = Color(0xFFCBD5E1),
                )
            }

            Button(
                onClick = onNextClick,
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
                    text = stringResource(id = R.string.pont_common_next),
                    fontWeight = FontWeight.Bold,
                )
            }
        } else if (!state.isConnecting) {
            if (state.connectMode == PontConnectMode.USB_OTG) {
                Button(
                    onClick = onConnectUsbClick,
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
                        text = stringResource(id = R.string.pont_connect_usb_button),
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Button(
                    onClick = {
                        onConnectClick { host, port ->
                            context.getSharedPreferences(PONT_WIFI_PREFS, Context.MODE_PRIVATE)
                                .edit()
                                .putString(KEY_LAST_HOST, host)
                                .putInt(KEY_LAST_PORT, port)
                                .apply()
                        }
                    },
                    enabled = state.canStartWifiConnect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF22D3EE),
                        contentColor = Color(0xFF020617),
                        disabledContainerColor = Color(0xFF1E293B),
                        disabledContentColor = Color(0xFF64748B),
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = stringResource(id = R.string.pont_connect_button),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
