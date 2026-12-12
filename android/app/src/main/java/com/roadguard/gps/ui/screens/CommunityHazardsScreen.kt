package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.roadguard.core.*
import com.roadguard.gps.R
import com.roadguard.gps.navigation.*
import com.roadguard.gps.ui.components.VerificationBadge
import com.roadguard.gps.ui.components.formatDistanceEs
import com.roadguard.gps.ui.theme.RoadGuardTheme

private val SAFE_HAZARD_CATEGORIES = listOf(
    "Obras",
    "Accidente",
    "Vehículo detenido",
    "Niebla densa",
    "Hielo / pavimento deslizante"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunityHazardsScreen(
    uiState: NavigationUiState,
    communityReports: List<CommunityReportUi>,
    onSubmitCommunityReport: (String, String) -> Unit,
    onConfirmReport: (String, String) -> Unit,
    onReturnToNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val isDrivingLocked = uiState.currentSpeedKmh > 10

    var selectedCategory by rememberSaveable { mutableStateOf(SAFE_HAZARD_CATEGORIES.first()) }
    var locationNote by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.community_title),
            style = typo.screenTitle,
            color = palette.textPrimary
        )

        if (isDrivingLocked) {
            DrivingLockBannerCard(onReturnToNavigation = onReturnToNavigation)
        }

        // Principio estricto: solo peligros viales; nunca controles policiales de alcohol/drogas
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.confirmedBg,
            border = BorderStroke(1.5.dp, palette.confirmed)
        ) {
            Text(
                text = stringResource(R.string.community_safety_scope),
                style = typo.caption,
                color = palette.confirmed,
                modifier = Modifier.padding(12.dp)
            )
        }

        // Formulario rápido de reporte (bloqueado > 10 km/h)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Reportar peligro en calzada",
                    style = typo.sectionTitle,
                    color = palette.textPrimary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SAFE_HAZARD_CATEGORIES.forEach { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            enabled = !isDrivingLocked,
                            onClick = { selectedCategory = category },
                            label = { Text(category, style = typo.caption) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.brandAccent,
                                selectedLabelColor = palette.textOnAccent
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = locationNote,
                    onValueChange = { locationNote = it },
                    enabled = !isDrivingLocked,
                    singleLine = true,
                    label = { Text("Referencia de vía / punto kilométrico (opcional)") },
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        val finalNote = locationNote.trim().ifBlank { uiState.currentRoadName }
                        onSubmitCommunityReport(selectedCategory, finalNote)
                        locationNote = ""
                    },
                    enabled = !isDrivingLocked && uiState.isOnline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 56.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.brandAccent,
                        contentColor = palette.textOnAccent
                    )
                ) {
                    Text(text = stringResource(R.string.community_report_button), style = typo.hudLabel)
                }

                if (!uiState.isOnline) {
                    Text(
                        text = "Sin conexión: los reportes en vivo están pausados hasta recuperar red.",
                        style = typo.caption,
                        color = palette.pending
                    )
                }
            }
        }

        // Lista de reportes activos y validación comunitaria
        Text(
            text = "Incidencias y peligros activos",
            style = typo.sectionTitle,
            color = palette.textPrimary
        )

        if (communityReports.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.surface1,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Text(
                    text = "No hay incidencias activas en tu corredor.",
                    style = typo.body,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            communityReports.forEach { report ->
                CommunityReportCard(
                    report = report,
                    enabled = !isDrivingLocked,
                    onConfirmThere = { onConfirmReport(report.id, "CONFIRMED") },
                    onConfirmGone = { onConfirmReport(report.id, "GONE") }
                )
            }
        }

    }
}

@Composable
private fun CommunityReportCard(
    report: CommunityReportUi,
    enabled: Boolean,
    onConfirmThere: () -> Unit,
    onConfirmGone: () -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.surface1,
        border = BorderStroke(1.5.dp, palette.pending)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_sign_danger),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(text = report.category, style = typo.alertTitle, color = palette.textPrimary)
                        VerificationBadge(state = report.verificationState)
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${report.roadName} · ${report.description}",
                        style = typo.body,
                        color = palette.textSecondary
                    )
                    Text(
                        text = "${formatDistanceEs(report.distanceMeters.toDouble())} · ${report.ageLabel} · ${report.confirmationsCount} confirmaciones",
                        style = typo.caption,
                        color = palette.textMuted
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onConfirmThere,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .sizeIn(minHeight = 56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.confirmedBg,
                        contentColor = palette.confirmed
                    )
                ) {
                    Text(text = stringResource(R.string.community_confirm_there), style = typo.hudLabel)
                }
                OutlinedButton(
                    onClick = onConfirmGone,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .sizeIn(minHeight = 56.dp),
                    border = BorderStroke(1.5.dp, palette.border)
                ) {
                    Text(
                        text = stringResource(R.string.community_confirm_gone),
                        style = typo.hudLabel,
                        color = palette.textPrimary
                    )
                }
            }
        }
    }
}
