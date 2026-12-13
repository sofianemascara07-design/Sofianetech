package dz.autopro.cockpitstudio.pont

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dz.autopro.cockpitstudio.R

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
