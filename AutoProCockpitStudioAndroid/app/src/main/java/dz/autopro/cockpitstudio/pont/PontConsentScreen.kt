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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.autopro.cockpitstudio.R

private const val PONT_CONSENT_PREFS = "pont_consent_prefs"
private const val KEY_CONSENT_ACCEPTED = "consent_accepted"

fun isPontConsentAccepted(context: Context): Boolean {
    return context.applicationContext
        .getSharedPreferences(PONT_CONSENT_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_CONSENT_ACCEPTED, false)
}

fun persistPontConsentAccepted(context: Context) {
    context.applicationContext
        .getSharedPreferences(PONT_CONSENT_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_CONSENT_ACCEPTED, true)
        .apply()
}

@Composable
fun PontConsentScreen(
    consentChecked: Boolean,
    onToggleChecked: (Boolean) -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    val context = LocalContext.current
    var showTutorial by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(id = R.string.pont_consent_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        Text(
            text = stringResource(id = R.string.pont_consent_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFE2E8F0),
        )

        ConsentSectionCard(
            title = stringResource(id = R.string.pont_consent_limits_title),
            body = stringResource(id = R.string.pont_consent_limits_body),
            borderColor = Color(0xFFEF4444),
            containerColor = Color(0xFF220E14),
            titleColor = Color(0xFFFCA5A5),
        )

        ConsentSectionCard(
            title = stringResource(id = R.string.pont_consent_compat_title),
            body = stringResource(id = R.string.pont_consent_compat_body),
            borderColor = Color(0xFF22D3EE),
            containerColor = Color(0xFF0E293B),
            titleColor = Color(0xFF22D3EE),
        )

        ConsentSectionCard(
            title = stringResource(id = R.string.pont_consent_sources_title),
            body = stringResource(id = R.string.pont_consent_sources_body),
            borderColor = Color(0xFF10B981),
            containerColor = Color(0xFF0A221A),
            titleColor = Color(0xFF6EE7B7),
        )

        OutlinedButton(
            onClick = { showTutorial = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(id = R.string.pont_consent_tutorial))
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(
                1.dp,
                if (consentChecked) Color(0xFF10B981) else Color(0xFF334155),
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleChecked(!consentChecked) },
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = consentChecked,
                    onCheckedChange = onToggleChecked,
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF10B981),
                        checkmarkColor = Color(0xFF020617),
                    ),
                )
                Text(
                    text = stringResource(id = R.string.pont_consent_checkbox),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onDecline,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_consent_decline),
                    color = Color(0xFF94A3B8),
                )
            }

            Button(
                onClick = {
                    persistPontConsentAccepted(context)
                    onAccept()
                },
                enabled = consentChecked,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF10B981),
                    contentColor = Color(0xFF020617),
                    disabledContainerColor = Color(0xFF1E293B),
                    disabledContentColor = Color(0xFF64748B),
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_consent_accept),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    if (showTutorial) {
        AlertDialog(
            onDismissRequest = { showTutorial = false },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_cable_help_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = stringResource(id = R.string.pont_cable_help_body))
                    Text(
                        text = stringResource(id = R.string.pont_cable_help_wifi),
                        color = Color(0xFF22D3EE),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showTutorial = false }) {
                    Text(text = stringResource(id = R.string.pont_common_close))
                }
            },
        )
    }
}

@Composable
private fun ConsentSectionCard(
    title: String,
    body: String,
    borderColor: Color,
    containerColor: Color,
    titleColor: Color,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = titleColor,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFE2E8F0),
            )
        }
    }
}
