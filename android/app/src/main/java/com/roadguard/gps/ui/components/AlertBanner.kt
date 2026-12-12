package com.roadguard.gps.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.roadguard.core.ActiveAlert
import com.roadguard.core.AlertPriority
import com.roadguard.core.EnforcementCategory
import com.roadguard.core.RoadElement
import com.roadguard.core.SignCategory
import com.roadguard.core.SourceKind
import com.roadguard.core.VerificationState
import com.roadguard.gps.R
import com.roadguard.gps.ui.theme.DgtCameraBorder
import com.roadguard.gps.ui.theme.RoadGuardTheme
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertBanner(
    alert: ActiveAlert,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val element = alert.element

    val isCamera = element.enforcementCategory == EnforcementCategory.CAMERA
    val isRadar = element.enforcementCategory == EnforcementCategory.RADAR

    val containerBg = when {
        alert.priority == AlertPriority.CRITICAL_NAV_HAZARD -> palette.dangerBg
        isCamera -> palette.surface2
        alert.priority == AlertPriority.RELEVANT_SIGN -> palette.pendingBg
        alert.priority == AlertPriority.RADAR_AND_SPEED -> palette.surface1
        else -> palette.surface1
    }

    val containerBorder = when {
        alert.priority == AlertPriority.CRITICAL_NAV_HAZARD -> palette.dangerText
        isCamera -> DgtCameraBorder
        alert.priority == AlertPriority.RELEVANT_SIGN -> palette.pending
        isRadar -> palette.brandAccent
        else -> palette.border
    }

    val categoryTag = resolveCategoryTag(element)
    val distanceFormatted = formatDistanceEs(alert.distanceMeters)
    val verificationLabel = verificationLabelEs(element.verificationState)
    val sourceText = sourceLabelEs(element.source, element.sourceLabel)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "$categoryTag a $distanceFormatted. ${alert.messageEs}. Fuente $sourceText. Estado $verificationLabel."
            },
        shape = RoundedCornerShape(16.dp),
        color = containerBg,
        border = BorderStroke(2.dp, containerBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AlertIconBadge(element = element)

            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CategoryPill(
                        text = categoryTag,
                        textColor = when {
                            isCamera -> DgtCameraBorder
                            isRadar -> palette.dangerText
                            else -> palette.textPrimary
                        },
                        bgColor = palette.surface2,
                        borderColor = if (isCamera) DgtCameraBorder else palette.border
                    )
                    VerificationBadge(state = element.verificationState)
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = alert.messageEs,
                    style = typo.alertTitle,
                    color = palette.textPrimary,
                    maxLines = 2
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = listOfNotNull(displayRoadName(element.roadName), sourceText)
                        .joinToString(" · "),
                    style = typo.hudLabel,
                    color = palette.textSecondary,
                    maxLines = 1
                )
            }

            Text(
                text = distanceFormatted,
                style = typo.alertDistance,
                color = if (alert.priority == AlertPriority.CRITICAL_NAV_HAZARD) palette.dangerText else palette.brandAccent
            )
        }
    }
}

@Composable
private fun AlertIconBadge(element: RoadElement) {
    val palette = RoadGuardTheme.palette
    val drawableRes = when (element.enforcementCategory) {
        EnforcementCategory.RADAR -> R.drawable.ic_radar_fixed
        EnforcementCategory.CAMERA -> R.drawable.ic_camera_cctv
        EnforcementCategory.CONTROL -> null
        null -> when (element.category) {
            SignCategory.STOP -> R.drawable.ic_sign_stop_r2
            SignCategory.GIVE_WAY -> R.drawable.ic_sign_yield_r1
            SignCategory.PEDESTRIAN_CROSSING -> R.drawable.ic_sign_pedestrian
            SignCategory.TRAFFIC_LIGHT -> R.drawable.ic_sign_traffic_light
            SignCategory.DANGER -> R.drawable.ic_sign_danger
            SignCategory.SPEED_LIMIT,
            SignCategory.OTHER -> null
        }
    }

    if (drawableRes != null) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = null,
            modifier = Modifier.size(56.dp)
        )
    } else if (element.category == SignCategory.SPEED_LIMIT) {
        SpeedLimitSignBadge(
            limitKmh = element.speedLimitKmh,
            limitKind = element.speedLimitKind,
            modifier = Modifier.size(56.dp)
        )
    } else {
        Surface(
            modifier = Modifier.size(56.dp),
            shape = RoundedCornerShape(14.dp),
            color = palette.surface2,
            border = BorderStroke(1.5.dp, palette.pending)
        ) {
            Icon(
                imageVector = if (element.enforcementCategory == EnforcementCategory.CONTROL) {
                    Icons.Rounded.Security
                } else {
                    Icons.Rounded.WarningAmber
                },
                contentDescription = null,
                tint = palette.pending,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Composable
fun VerificationBadge(
    state: VerificationState,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val (label, textColor, bgColor) = when (state) {
        VerificationState.CONFIRMED -> Triple(stringResource(R.string.verification_confirmed), palette.confirmed, palette.confirmedBg)
        VerificationState.PENDING -> Triple(stringResource(R.string.verification_pending), palette.pending, palette.pendingBg)
        VerificationState.INFERRED -> Triple(stringResource(R.string.verification_inferred), palette.inferred, palette.inferredBg)
    }
    CategoryPill(
        text = label,
        textColor = textColor,
        bgColor = bgColor,
        borderColor = textColor,
        modifier = modifier
    )
}

@Composable
private fun CategoryPill(
    text: String,
    textColor: Color,
    bgColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = text,
            style = RoadGuardTheme.typography.caption,
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun LegalPrimacyBanner(modifier: Modifier = Modifier) {
    val palette = RoadGuardTheme.palette
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.surface1,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Gavel,
                contentDescription = null,
                tint = palette.brandAccent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.legal_primacy_notice),
                style = RoadGuardTheme.typography.hudLabel,
                color = palette.textSecondary
            )
        }
    }
}

@Composable
fun DemoSimulationBanner(modifier: Modifier = Modifier) {
    val palette = RoadGuardTheme.palette
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.pendingBg,
        border = BorderStroke(1.5.dp, palette.pending)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Science,
                contentDescription = null,
                tint = palette.pending,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.demo_simulation_badge),
                style = RoadGuardTheme.typography.hudLabel,
                color = palette.pending
            )
        }
    }
}

@Composable
private fun resolveCategoryTag(element: RoadElement): String {
    return when (element.enforcementCategory) {
        EnforcementCategory.RADAR -> {
            val limit = element.speedLimitKmh?.let { " · $it km/h" } ?: ""
            stringResource(R.string.category_radar) + limit
        }
        EnforcementCategory.CAMERA -> stringResource(R.string.category_camera)
        EnforcementCategory.CONTROL -> stringResource(R.string.category_control)
        null -> when (element.category) {
            SignCategory.STOP -> stringResource(R.string.sign_stop)
            SignCategory.GIVE_WAY -> stringResource(R.string.sign_give_way)
            SignCategory.PEDESTRIAN_CROSSING -> stringResource(R.string.sign_pedestrian)
            SignCategory.TRAFFIC_LIGHT -> stringResource(R.string.sign_traffic_light)
            SignCategory.SPEED_LIMIT -> stringResource(R.string.sign_speed_limit)
            SignCategory.DANGER -> stringResource(R.string.sign_danger)
            SignCategory.OTHER -> stringResource(R.string.sign_other)
        }
    }
}

@Composable
private fun verificationLabelEs(state: VerificationState): String = when (state) {
    VerificationState.CONFIRMED -> stringResource(R.string.verification_confirmed)
    VerificationState.PENDING -> stringResource(R.string.verification_pending)
    VerificationState.INFERRED -> stringResource(R.string.verification_inferred)
}

@Composable
private fun sourceLabelEs(source: SourceKind, rawLabel: String): String {
    if (rawLabel.isNotBlank()) return rawLabel
    return when (source) {
        SourceKind.OFFICIAL -> stringResource(R.string.source_official)
        SourceKind.OPEN_MAP -> stringResource(R.string.source_open_map)
        SourceKind.COMMUNITY -> stringResource(R.string.source_community)
        SourceKind.INFERRED -> stringResource(R.string.source_inferred)
        SourceKind.VISUAL_AI -> stringResource(R.string.source_visual_ai)
    }
}

private fun displayRoadName(raw: String): String? =
    raw.trim().takeIf {
        it.isNotEmpty() &&
            !it.equals("null", ignoreCase = true) &&
            !it.equals("Vía sin nombre", ignoreCase = true)
    }

fun formatDistanceEs(distanceMeters: Double): String {
    val meters = distanceMeters.roundToInt().coerceAtLeast(0)
    return if (meters >= 1000) {
        val km = meters / 1000.0
        String.format(Locale.US, "%.1f km", km).replace('.', ',')
    } else {
        "$meters m"
    }
}
