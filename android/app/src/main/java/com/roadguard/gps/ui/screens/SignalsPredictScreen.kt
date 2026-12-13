package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.roadguard.core.*
import com.roadguard.gps.R
import com.roadguard.gps.navigation.PredictHazardItem
import com.roadguard.gps.ui.components.SpeedLimitSignBadge
import com.roadguard.gps.ui.components.VerificationBadge
import com.roadguard.gps.ui.components.formatDistanceEs
import com.roadguard.gps.ui.theme.RoadGuardTheme

@Composable
fun SignalsPredictScreen(
    catalogElements: List<RoadElement>,
    predictEvents: List<PredictHazardItem>,
    modifier: Modifier = Modifier,
    activeTier: SubscriptionTier = SubscriptionTier.FREE,
    onOpenPlans: () -> Unit = {}
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val hasLiveRoadAiPlus = activeTier == SubscriptionTier.PREMIUM_PLUS &&
        EntitlementPolicy.isFeatureEnabled(activeTier, FeatureKey.PREDICT_CORRIDOR) &&
        EntitlementPolicy.isFeatureEnabled(activeTier, FeatureKey.ROAD_AI_VISION)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.signals_predict_title),
            style = typo.screenTitle,
            color = palette.textPrimary
        )

        // Señales reales cargadas en el corredor
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.confirmedBg,
            border = BorderStroke(1.5.dp, palette.confirmed)
        ) {
            Text(
                text = stringResource(R.string.signals_safety_always_active),
                style = typo.hudLabel,
                color = palette.confirmed,
                modifier = Modifier.padding(12.dp)
            )
        }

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
                    text = stringResource(R.string.signals_catalog_title),
                    style = typo.sectionTitle,
                    color = palette.textPrimary
                )

                val visibleElements = catalogElements.take(8)
                if (visibleElements.isEmpty()) {
                    Text(
                        text = "Sin señales cargadas en este corredor todavía.",
                        style = typo.body,
                        color = palette.textSecondary
                    )
                } else {
                    visibleElements.forEach { elem ->
                        CatalogSignRow(element = elem)
                    }
                }
            }
        }

        // Anticipación de curvas, pendientes y cambios de límite
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(1.5.dp, palette.inferred)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.predict_section_title),
                        style = typo.sectionTitle,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    VerificationBadge(state = VerificationState.INFERRED)
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (hasLiveRoadAiPlus) palette.confirmedBg else palette.inferredBg,
                    border = BorderStroke(
                        1.dp,
                        if (hasLiveRoadAiPlus) palette.confirmed else palette.inferred
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (hasLiveRoadAiPlus) {
                                stringResource(R.string.signals_predict_plus_active)
                            } else {
                                stringResource(R.string.signals_predict_plus_banner)
                            },
                            style = typo.caption,
                            color = if (hasLiveRoadAiPlus) palette.confirmed else palette.textPrimary
                        )
                        if (!hasLiveRoadAiPlus) {
                            OutlinedButton(
                                onClick = onOpenPlans,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .sizeIn(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.5.dp, palette.inferred)
                            ) {
                                Text(
                                    text = stringResource(R.string.signals_open_plans_cta),
                                    style = typo.hudLabel,
                                    color = palette.inferred
                                )
                            }
                        }
                    }
                }

                if (predictEvents.isEmpty()) {
                    Text(
                        text = "Sin anticipaciones próximas.",
                        style = typo.body,
                        color = palette.textSecondary
                    )
                } else {
                    predictEvents.forEach { item ->
                        PredictHazardRow(item = item)
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogSignRow(element: RoadElement) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.surface2
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (element.enforcementCategory) {
                EnforcementCategory.RADAR -> Image(
                    painter = painterResource(R.drawable.ic_radar_fixed),
                    contentDescription = null,
                    modifier = Modifier.size(44.dp)
                )
                EnforcementCategory.CAMERA -> Image(
                    painter = painterResource(R.drawable.ic_camera_cctv),
                    contentDescription = null,
                    modifier = Modifier.size(44.dp)
                )
                EnforcementCategory.CONTROL -> Image(
                    painter = painterResource(R.drawable.ic_sign_zbe),
                    contentDescription = null,
                    modifier = Modifier.size(44.dp)
                )
                null -> when (element.category) {
                    SignCategory.STOP -> Image(painterResource(R.drawable.ic_sign_stop_r2), null, Modifier.size(44.dp))
                    SignCategory.GIVE_WAY -> Image(painterResource(R.drawable.ic_sign_yield_r1), null, Modifier.size(44.dp))
                    SignCategory.PEDESTRIAN_CROSSING -> Image(painterResource(R.drawable.ic_sign_pedestrian), null, Modifier.size(44.dp))
                    SignCategory.TRAFFIC_LIGHT -> Image(painterResource(R.drawable.ic_sign_traffic_light), null, Modifier.size(44.dp))
                    SignCategory.SPEED_LIMIT -> SpeedLimitSignBadge(
                        limitKmh = element.speedLimitKmh,
                        limitKind = element.speedLimitKind,
                        modifier = Modifier.size(44.dp)
                    )
                    SignCategory.DANGER, SignCategory.OTHER -> Image(painterResource(R.drawable.ic_sign_danger), null, Modifier.size(44.dp))
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                val roadLabel = element.roadName.takeIf {
                    it.isNotBlank() &&
                        !it.equals("null", ignoreCase = true) &&
                        !it.equals("Vía sin nombre", ignoreCase = true)
                }
                val title = when (element.enforcementCategory) {
                    EnforcementCategory.CAMERA -> stringResource(R.string.sign_row_camera)
                    EnforcementCategory.RADAR -> stringResource(R.string.sign_row_radar) +
                        (element.speedLimitKmh?.let { " · $it km/h" } ?: "")
                    EnforcementCategory.CONTROL -> stringResource(R.string.sign_row_control)
                    null -> when (element.category) {
                        SignCategory.STOP -> stringResource(R.string.sign_row_stop)
                        SignCategory.GIVE_WAY -> stringResource(R.string.sign_row_give_way)
                        SignCategory.PEDESTRIAN_CROSSING -> stringResource(R.string.sign_row_pedestrian)
                        SignCategory.TRAFFIC_LIGHT -> stringResource(R.string.sign_row_traffic_light)
                        SignCategory.SPEED_LIMIT -> element.speedLimitKmh?.let {
                            stringResource(R.string.sign_row_speed_limit, it)
                        } ?: stringResource(R.string.sign_row_speed_limit_unknown)
                        SignCategory.DANGER -> stringResource(R.string.sign_row_danger)
                        SignCategory.OTHER -> stringResource(R.string.sign_row_other)
                    }
                }
                Text(
                    text = if (roadLabel != null) "$title · $roadLabel" else title,
                    style = typo.hudLabel,
                    color = palette.textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VerificationBadge(state = element.verificationState)
                    Text(
                        text = element.sourceLabel.ifBlank { element.source.name },
                        style = typo.caption,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PredictHazardRow(item: PredictHazardItem) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.surface2,
        border = BorderStroke(1.dp, palette.inferred.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val iconRes = when (item.kind) {
                PredictEventKind.SHARP_CURVE -> R.drawable.ic_sign_curve
                PredictEventKind.SPEED_TRANSITION -> R.drawable.ic_road_ai
                else -> R.drawable.ic_sign_danger
            }
            Image(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                modifier = Modifier.size(44.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(text = item.title, style = typo.hudLabel, color = palette.textPrimary)
                Text(text = item.messageEs, style = typo.body, color = palette.textSecondary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VerificationBadge(state = item.verificationState)
                    Text(
                        text = "${item.contextLabel} · Confianza ${item.confidencePercent}%",
                        style = typo.caption,
                        color = palette.inferred
                    )
                }
            }

            Text(
                text = formatDistanceEs(item.distanceAheadMeters.toDouble()),
                style = typo.alertTitle,
                color = palette.inferred
            )
        }
    }
}
