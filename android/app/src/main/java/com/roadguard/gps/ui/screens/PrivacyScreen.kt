package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.roadguard.gps.R
import com.roadguard.gps.navigation.NavigationUiState
import com.roadguard.gps.ui.theme.RoadGuardTheme

@Composable
fun PrivacyScreen(
    uiState: NavigationUiState,
    onToggleBackgroundTracking: (Boolean) -> Unit,
    onRequestGdprExport: () -> String,
    onClearLocalHistory: () -> Unit,
    onReturnToNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val isDrivingLocked = uiState.currentSpeedKmh > 10

    var exportedJson by remember { mutableStateOf<String?>(null) }
    var historyCleared by remember { mutableStateOf(false) }

    // Controles locales de privacidad desactivados por defecto según RGPD / principio local-first
    var localHistoryEnabled by remember { mutableStateOf(false) }
    var continuousRecordingEnabled by remember { mutableStateOf(false) }
    var anonymousTelemetryOptIn by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.privacy_title),
            style = typo.screenTitle,
            color = palette.textPrimary
        )

        if (isDrivingLocked) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = palette.dangerBg,
                border = BorderStroke(2.dp, palette.dangerText)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.driving_lock_notice),
                        style = typo.alertTitle,
                        color = palette.dangerText
                    )
                    Button(
                        onClick = onReturnToNavigation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .sizeIn(minHeight = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.brandAccent,
                            contentColor = palette.textOnAccent
                        )
                    ) {
                        Text(text = stringResource(R.string.driving_lock_action_return), style = typo.hudLabel)
                    }
                }
            }
        }

        // Garantía de privacidad por diseño (RGPD / LOPDGDD)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.confirmedBg,
            border = BorderStroke(1.5.dp, palette.confirmed)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = palette.confirmed
                )
                Text(
                    text = "Sin grabación continua ni historial permanente por defecto",
                    style = typo.sectionTitle,
                    color = palette.textPrimary
                )
                Text(
                    text = stringResource(R.string.privacy_default_principle),
                    style = typo.body,
                    color = palette.textSecondary
                )
            }
        }

        // Opciones de privacidad
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PreferenceSwitchRow(
                    title = stringResource(R.string.privacy_history_toggle),
                    subtitle = "Los trayectos permanecen solo en memoria volátil salvo activación expresa",
                    checked = localHistoryEnabled,
                    enabled = !isDrivingLocked,
                    onCheckedChange = { localHistoryEnabled = it }
                )

                PreferenceSwitchRow(
                    title = stringResource(R.string.privacy_continuous_toggle),
                    subtitle = "Solo se usa ubicación en segundo plano cuando el conductor inicia guiado activo",
                    checked = continuousRecordingEnabled,
                    enabled = !isDrivingLocked,
                    onCheckedChange = { enabled ->
                        continuousRecordingEnabled = enabled
                        if (!enabled && uiState.isBackgroundServiceRunning) {
                            onToggleBackgroundTracking(false)
                        }
                    }
                )

                PreferenceSwitchRow(
                    title = stringResource(R.string.privacy_telemetry_toggle),
                    subtitle = "Desactivada por defecto · Recorte obligatorio de origen y destino (±300 m)",
                    checked = anonymousTelemetryOptIn,
                    enabled = !isDrivingLocked,
                    onCheckedChange = { anonymousTelemetryOptIn = it }
                )
            }
        }

        // Derechos RGPD (Exportación JSON y Borrado local inmediato)
        Button(
            onClick = {
                exportedJson = onRequestGdprExport()
                historyCleared = false
            },
            enabled = !isDrivingLocked,
            modifier = Modifier
                .fillMaxWidth()
                .sizeIn(minHeight = 56.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.brandAccent,
                contentColor = palette.textOnAccent
            )
        ) {
            Icon(imageVector = Icons.Rounded.Download, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.privacy_export_json), style = typo.hudLabel)
        }

        OutlinedButton(
            onClick = {
                onClearLocalHistory()
                exportedJson = null
                historyCleared = true
            },
            enabled = !isDrivingLocked,
            modifier = Modifier
                .fillMaxWidth()
                .sizeIn(minHeight = 56.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, palette.dangerText)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteSweep,
                contentDescription = null,
                tint = palette.dangerText
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.privacy_clear_history),
                style = typo.hudLabel,
                color = palette.dangerText
            )
        }

        if (historyCleared) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = palette.confirmedBg,
                border = BorderStroke(1.dp, palette.confirmed)
            ) {
                Text(
                    text = stringResource(R.string.privacy_cleared_feedback),
                    style = typo.hudLabel,
                    color = palette.confirmed,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (exportedJson != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.surface1,
                border = BorderStroke(1.5.dp, palette.brandAccent)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Resumen exportado (Art. 20 RGPD):",
                        style = typo.hudLabel,
                        color = palette.brandAccent
                    )
                    Text(
                        text = exportedJson.orEmpty(),
                        style = typo.caption.copy(fontFamily = FontFamily.Monospace),
                        color = palette.textPrimary
                    )
                }
            }
        }

    }
}
