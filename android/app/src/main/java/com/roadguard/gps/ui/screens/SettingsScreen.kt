package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.roadguard.core.AlertFilterEngine
import com.roadguard.core.AlertPreferences
import com.roadguard.core.AudioOutputMode
import com.roadguard.core.GeoCountry
import com.roadguard.core.RoadProfile
import com.roadguard.core.SignCategory
import com.roadguard.core.SpeedLimitEvaluator
import com.roadguard.gps.R
import com.roadguard.gps.navigation.NavigationUiState
import com.roadguard.gps.ui.theme.RoadGuardTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: NavigationUiState,
    audioOutputMode: AudioOutputMode,
    onUpdatePreferences: ((AlertPreferences) -> AlertPreferences) -> Unit,
    onSetAudioOutputMode: (AudioOutputMode) -> Unit,
    onTestVoiceAlert: () -> Unit,
    onSetGeoCountry: (GeoCountry) -> Unit,
    onToggleBackgroundTracking: (Boolean) -> Unit,
    onToggleDemoSimulation: (Boolean) -> Unit,
    onReturnToNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val prefs = uiState.preferences
    val isDrivingLocked = uiState.currentSpeedKmh > 10

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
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
                    Text(
                        text = "Detén el vehículo para cambiar los ajustes.",
                        style = typo.body,
                        color = palette.textPrimary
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

        // 1. Perfiles de conducción y tema
        SettingsSectionCard(title = stringResource(R.string.settings_profiles_title)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RoadProfile.entries.forEach { profile ->
                    val selected = prefs.profile == profile
                    FilterChip(
                        selected = selected,
                        enabled = !isDrivingLocked,
                        onClick = {
                            onUpdatePreferences { current -> applyProfileDefaults(current, profile) }
                        },
                        label = {
                            Text(
                                text = roadProfileLabelEs(profile),
                                style = typo.hudLabel
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.brandAccent,
                            selectedLabelColor = palette.textOnAccent
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            PreferenceSwitchRow(
                title = stringResource(R.string.settings_theme_dark),
                subtitle = "Optimizado para conducción nocturna y baja fatiga ocular",
                checked = prefs.darkModePreferred,
                enabled = !isDrivingLocked,
                onCheckedChange = { dark ->
                    onUpdatePreferences { current -> current.copy(darkModePreferred = dark) }
                }
            )
        }

        // 2. Márgenes de velocidad (0 / 3 / 5 / 10 / 15 km/h)
        SettingsSectionCard(title = stringResource(R.string.settings_margins_title)) {
            Text(
                text = "El disco R-301 muestra siempre el límite legal exacto. Este margen controla el aviso acústico/visual de exceso.",
                style = typo.caption,
                color = palette.textSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpeedLimitEvaluator.ALLOWED_MARGINS_KMH.forEach { margin ->
                    FilterChip(
                        selected = prefs.speedMarginKmh == margin,
                        enabled = !isDrivingLocked,
                        onClick = {
                            onUpdatePreferences { current ->
                                current.copy(speedMarginKmh = margin, profile = RoadProfile.CUSTOM)
                            }
                        },
                        label = { Text("+$margin km/h", style = typo.hudLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.brandAccent,
                            selectedLabelColor = palette.textOnAccent
                        )
                    )
                }
            }
        }

        // 3. Distancia de anticipación (Automático + 100..2000 m)
        SettingsSectionCard(title = stringResource(R.string.settings_distance_title)) {
            val effectiveAutoMeters = AlertFilterEngine.resolveAlertDistanceMeters(
                configuredMeters = null,
                speedKmh = uiState.currentSpeedKmh,
                profile = prefs.profile
            ).toInt()

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = prefs.distanceMeters == null,
                    enabled = !isDrivingLocked,
                    onClick = {
                        onUpdatePreferences { current ->
                            current.copy(distanceMeters = null, profile = RoadProfile.CUSTOM)
                        }
                    },
                    label = {
                        Text(
                            text = "Automático (~$effectiveAutoMeters m)",
                            style = typo.hudLabel
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = palette.brandAccent,
                        selectedLabelColor = palette.textOnAccent
                    )
                )

                AlertFilterEngine.ALLOWED_DISTANCES_METERS.forEach { dist ->
                    FilterChip(
                        selected = prefs.distanceMeters == dist,
                        enabled = !isDrivingLocked,
                        onClick = {
                            onUpdatePreferences { current ->
                                current.copy(distanceMeters = dist, profile = RoadProfile.CUSTOM)
                            }
                        },
                        label = { Text("$dist m", style = typo.hudLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.brandAccent,
                            selectedLabelColor = palette.textOnAccent
                        )
                    )
                }
            }
        }

        // 4. Categorías de alerta y señales DGT
        SettingsSectionCard(title = stringResource(R.string.settings_categories_title)) {
            PreferenceSwitchRow(
                title = stringResource(R.string.settings_cat_radar),
                subtitle = "Radares fijos, de tramo y foto-rojo confirmados",
                checked = prefs.enforcementAlertsEnabled,
                enabled = !isDrivingLocked,
                onCheckedChange = { checked ->
                    onUpdatePreferences { current ->
                        current.copy(enforcementAlertsEnabled = checked, profile = RoadProfile.CUSTOM)
                    }
                }
            )

            PreferenceSwitchRow(
                title = stringResource(R.string.settings_cat_camera),
                subtitle = "Solo vigilancia DGT / cinturón / ZBE (etiquetadas como NO radar)",
                checked = prefs.cameraAlertsEnabled,
                enabled = !isDrivingLocked,
                onCheckedChange = { checked ->
                    onUpdatePreferences { current ->
                        current.copy(cameraAlertsEnabled = checked, profile = RoadProfile.CUSTOM)
                    }
                }
            )

            SignCategoryToggleRow(
                label = "STOP (R-2)",
                category = SignCategory.STOP,
                prefs = prefs,
                enabled = !isDrivingLocked,
                onUpdatePreferences = onUpdatePreferences
            )
            SignCategoryToggleRow(
                label = "Ceda el paso (R-1)",
                category = SignCategory.GIVE_WAY,
                prefs = prefs,
                enabled = !isDrivingLocked,
                onUpdatePreferences = onUpdatePreferences
            )
            SignCategoryToggleRow(
                label = "Pasos de peatones (S-13 / P-20)",
                category = SignCategory.PEDESTRIAN_CROSSING,
                prefs = prefs,
                enabled = !isDrivingLocked,
                onUpdatePreferences = onUpdatePreferences
            )
            SignCategoryToggleRow(
                label = "Semáforos (P-3)",
                category = SignCategory.TRAFFIC_LIGHT,
                prefs = prefs,
                enabled = !isDrivingLocked,
                onUpdatePreferences = onUpdatePreferences
            )
            SignCategoryToggleRow(
                label = "Cambios de límite (R-301)",
                category = SignCategory.SPEED_LIMIT,
                prefs = prefs,
                enabled = !isDrivingLocked,
                onUpdatePreferences = onUpdatePreferences
            )
            SignCategoryToggleRow(
                label = "Peligros viales (P-*)",
                category = SignCategory.DANGER,
                prefs = prefs,
                enabled = !isDrivingLocked,
                onUpdatePreferences = onUpdatePreferences
            )
        }

        // 5. Audio, salida Bluetooth, país normativo, ruta y modo demostración
        SettingsSectionCard(title = "Audio Bluetooth, país y ruta") {
            PreferenceSwitchRow(
                title = "Avisos por voz (castellano es-ES)",
                checked = prefs.voiceEnabled,
                enabled = !isDrivingLocked,
                onCheckedChange = { checked ->
                    onUpdatePreferences { current -> current.copy(voiceEnabled = checked) }
                }
            )
            PreferenceSwitchRow(
                title = "Tonos de alerta sonoros",
                checked = prefs.soundEnabled,
                enabled = !isDrivingLocked,
                onCheckedChange = { checked ->
                    onUpdatePreferences { current -> current.copy(soundEnabled = checked) }
                }
            )
            Text(
                text = "Salida de audio Bluetooth / vehículo",
                style = typo.hudLabel,
                color = palette.textSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioOutputMode.entries.forEach { mode ->
                    FilterChip(
                        selected = audioOutputMode == mode,
                        enabled = !isDrivingLocked,
                        onClick = { onSetAudioOutputMode(mode) },
                        label = {
                            Text(
                                text = when (mode) {
                                    AudioOutputMode.AUTO_A2DP -> "Auto / A2DP"
                                    AudioOutputMode.BLUETOOTH_HFP_SCO -> "Manos libres HFP"
                                    AudioOutputMode.PHONE_SPEAKER -> "Altavoz móvil"
                                },
                                style = typo.caption
                            )
                        }
                    )
                }
            }
            Button(
                onClick = onTestVoiceAlert,
                enabled = !isDrivingLocked && prefs.voiceEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .sizeIn(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(text = "Probar aviso de voz DGT", style = typo.hudLabel)
            }
            Text(
                text = "Cumplimiento geo-legal por país",
                style = typo.hudLabel,
                color = palette.textSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GeoCountry.entries.forEach { country ->
                    FilterChip(
                        selected = uiState.geoCountry == country,
                        enabled = !isDrivingLocked,
                        onClick = { onSetGeoCountry(country) },
                        label = { Text(geoCountryLabelEs(country), style = typo.caption) }
                    )
                }
            }
            PreferenceSwitchRow(
                title = "Solo ruta activa",
                subtitle = "Evita alertas de calles transversales ajenas al trayecto",
                checked = prefs.activeRouteOnly,
                enabled = !isDrivingLocked,
                onCheckedChange = { checked ->
                    onUpdatePreferences { current -> current.copy(activeRouteOnly = checked) }
                }
            )
            PreferenceSwitchRow(
                title = "Solo en mi sentido de marcha",
                checked = prefs.directionOnly,
                enabled = !isDrivingLocked,
                onCheckedChange = { checked ->
                    onUpdatePreferences { current -> current.copy(directionOnly = checked) }
                }
            )
            PreferenceSwitchRow(
                title = stringResource(R.string.settings_background_tracking),
                checked = uiState.isBackgroundServiceRunning,
                enabled = !isDrivingLocked,
                onCheckedChange = onToggleBackgroundTracking
            )
            PreferenceSwitchRow(
                title = stringResource(R.string.settings_demo_simulation),
                subtitle = "Muestra aviso explícito de datos ficticios para demostración",
                checked = uiState.isDemoSimulationActive,
                enabled = !isDrivingLocked,
                onCheckedChange = onToggleDemoSimulation
            )
        }

    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val palette = RoadGuardTheme.palette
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
            Text(
                text = title,
                style = RoadGuardTheme.typography.sectionTitle,
                color = palette.textPrimary
            )
            content()
        }
    }
}

@Composable
private fun SignCategoryToggleRow(
    label: String,
    category: SignCategory,
    prefs: AlertPreferences,
    enabled: Boolean,
    onUpdatePreferences: ((AlertPreferences) -> AlertPreferences) -> Unit
) {
    val isChecked = category in prefs.enabledCategories
    PreferenceSwitchRow(
        title = label,
        checked = isChecked,
        enabled = enabled,
        onCheckedChange = { checked ->
            onUpdatePreferences { current ->
                val updatedSet = if (checked) {
                    current.enabledCategories + category
                } else {
                    current.enabledCategories - category
                }
                current.copy(enabledCategories = updatedSet, profile = RoadProfile.CUSTOM)
            }
        }
    )
}

@Composable
fun PreferenceSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(text = title, style = typo.body, color = palette.textPrimary)
            if (subtitle != null) {
                Text(text = subtitle, style = typo.caption, color = palette.textSecondary)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

private fun applyProfileDefaults(
    current: AlertPreferences,
    profile: RoadProfile
): AlertPreferences = when (profile) {
    RoadProfile.URBAN -> current.copy(
        profile = profile,
        distanceMeters = 250,
        speedMarginKmh = 5,
        enabledCategories = setOf(
            SignCategory.STOP,
            SignCategory.GIVE_WAY,
            SignCategory.PEDESTRIAN_CROSSING,
            SignCategory.TRAFFIC_LIGHT,
            SignCategory.SPEED_LIMIT
        )
    )
    RoadProfile.CONVENTIONAL -> current.copy(
        profile = profile,
        distanceMeters = 500,
        speedMarginKmh = 5,
        enabledCategories = setOf(
            SignCategory.STOP,
            SignCategory.GIVE_WAY,
            SignCategory.PEDESTRIAN_CROSSING,
            SignCategory.TRAFFIC_LIGHT,
            SignCategory.SPEED_LIMIT,
            SignCategory.DANGER
        )
    )
    RoadProfile.DUAL_CARRIAGEWAY -> current.copy(
        profile = profile,
        distanceMeters = 1000,
        speedMarginKmh = 5
    )
    RoadProfile.MOTORWAY -> current.copy(
        profile = profile,
        distanceMeters = 1500,
        speedMarginKmh = 10
    )
    RoadProfile.NIGHT -> current.copy(
        profile = profile,
        distanceMeters = 1000,
        speedMarginKmh = 3,
        darkModePreferred = true,
        enabledCategories = setOf(
            SignCategory.STOP,
            SignCategory.GIVE_WAY,
            SignCategory.PEDESTRIAN_CROSSING,
            SignCategory.TRAFFIC_LIGHT,
            SignCategory.SPEED_LIMIT,
            SignCategory.DANGER
        )
    )
    RoadProfile.CUSTOM -> current.copy(profile = profile)
}
