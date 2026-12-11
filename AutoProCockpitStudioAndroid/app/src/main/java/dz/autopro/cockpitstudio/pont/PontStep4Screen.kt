package dz.autopro.cockpitstudio.pont

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.autopro.cockpitstudio.R

@Composable
fun PontStep4Screen(
    state: PontUiState,
    onRunPrecheck: (List<WhitelistEntry>) -> Unit,
    onContinueClick: () -> Unit,
    onStopClick: () -> Unit,
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        if (state.precheckEvaluation == null && !state.isPrechecking) {
            val entries = PontWhitelistRepository.loadFromResources(context)
            onRunPrecheck(entries)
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
            text = stringResource(id = R.string.pont_step4_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0E293B)),
            border = BorderStroke(1.dp, Color(0xFF22D3EE)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(id = R.string.pont_precheck_readonly),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF22D3EE),
                modifier = Modifier.padding(12.dp),
            )
        }

        if (state.isPrechecking) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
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
                        text = stringResource(id = R.string.pont_precheck_running),
                        color = Color.White,
                    )
                }
            }
        }

        if (state.precheckErrorLostConnection) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2A0E14)),
                border = BorderStroke(1.dp, Color(0xFFEF4444)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_connect_lost),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFFCA5A5),
                    modifier = Modifier.padding(12.dp),
                )
            }

            Button(
                onClick = {
                    val entries = state.whitelist.ifEmpty {
                        PontWhitelistRepository.loadFromResources(context)
                    }
                    onRunPrecheck(entries)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF22D3EE),
                    contentColor = Color(0xFF020617),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_common_retry),
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        val eval = state.precheckEvaluation
        if (eval != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrecheckInfoRow(
                        label = stringResource(id = R.string.pont_precheck_model),
                        value = eval.deviceInfo.model,
                    )
                    PrecheckInfoRow(
                        label = stringResource(id = R.string.pont_precheck_platform),
                        value = eval.deviceInfo.platform,
                    )
                    PrecheckInfoRow(
                        label = stringResource(id = R.string.pont_precheck_android),
                        value = eval.deviceInfo.androidRelease,
                    )
                    PrecheckInfoRow(
                        label = stringResource(id = R.string.pont_precheck_build),
                        value = eval.deviceInfo.buildFingerprint,
                    )
                }
            }

            val selectedVehicle = state.selectedVehicle
            if (eval.vehicleMismatch && selectedVehicle != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1D0A)),
                    border = BorderStroke(1.dp, Color(0xFFFBBF24)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            id = R.string.pont_step2_model_mismatch,
                            eval.deviceInfo.model,
                            "${selectedVehicle.brand} ${selectedVehicle.name}",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFDE68A),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            when (eval.compat) {
                Compat.VALIDATED -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0A221A)),
                        border = BorderStroke(1.dp, Color(0xFF10B981)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_compat_validated),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF6EE7B7),
                            modifier = Modifier.padding(12.dp),
                        )
                    }

                    Button(
                        onClick = onContinueClick,
                        enabled = state.canProceedStep4,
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
                }

                Compat.UNTESTED -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1D0A)),
                        border = BorderStroke(1.dp, Color(0xFFFBBF24)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_compat_untested),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFFDE68A),
                            modifier = Modifier.padding(12.dp),
                        )
                    }

                    Button(
                        onClick = onContinueClick,
                        enabled = state.canProceedStep4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFFBBF24),
                            contentColor = Color(0xFF020617),
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_precheck_continue_untested),
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    OutlinedButton(
                        onClick = onStopClick,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, Color(0xFF475569)),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_precheck_stop),
                            color = Color(0xFFCBD5E1),
                        )
                    }
                }

                Compat.BLOCKED -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF2A0E14)),
                        border = BorderStroke(1.dp, Color(0xFFEF4444)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(id = R.string.pont_compat_blocked),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFCA5A5),
                            )
                            val reasonText = eval.reason
                            if (!reasonText.isNullOrBlank()) {
                                Text(
                                    text = stringResource(id = R.string.pont_compat_reason, reasonText),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFFECACA),
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onStopClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        border = BorderStroke(1.dp, Color(0xFFEF4444)),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(id = R.string.pont_precheck_stop),
                            color = Color(0xFFFCA5A5),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrecheckInfoRow(
    label: String,
    value: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF94A3B8),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
        )
    }
}
