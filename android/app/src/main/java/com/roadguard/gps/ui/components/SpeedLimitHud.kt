package com.roadguard.gps.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roadguard.core.SpeedEvaluation
import com.roadguard.core.SpeedLimitKind
import com.roadguard.gps.R
import com.roadguard.gps.ui.theme.DgtSignInk
import com.roadguard.gps.ui.theme.DgtSignRed
import com.roadguard.gps.ui.theme.DgtSignWhite
import com.roadguard.gps.ui.theme.RoadGuardTheme

@Composable
fun SpeedLimitHud(
    currentSpeedKmh: Int,
    speedEvaluation: SpeedEvaluation,
    isGpsSignalLost: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    val isUnknown = speedEvaluation.limitKind == SpeedLimitKind.UNKNOWN || speedEvaluation.limitKmh == null
    val excess = speedEvaluation.excessKmh ?: 0
    val isOverMargin = !isUnknown && speedEvaluation.isOverThreshold
    val isWithinMargin = !isUnknown && !isOverMargin && excess > 0

    val containerBg = when {
        isOverMargin -> palette.dangerBg
        isWithinMargin -> palette.pendingBg
        else -> palette.surface1
    }
    val containerBorder = when {
        isOverMargin -> palette.dangerText
        isWithinMargin -> palette.pending
        else -> palette.border
    }

    val kindLabel = when (speedEvaluation.limitKind) {
        SpeedLimitKind.GENERAL -> stringResource(R.string.speed_limit_general)
        SpeedLimitKind.SPECIFIC -> stringResource(R.string.speed_limit_specific)
        SpeedLimitKind.TEMPORARY -> stringResource(R.string.speed_limit_temporary)
        SpeedLimitKind.VARIABLE -> stringResource(R.string.speed_limit_variable)
        SpeedLimitKind.UNKNOWN -> stringResource(R.string.speed_unknown_label)
    }

    val statusText = when {
        isGpsSignalLost -> stringResource(R.string.gps_signal_lost)
        isUnknown -> stringResource(R.string.speed_unknown_label)
        isOverMargin -> stringResource(R.string.speed_over_margin, excess)
        isWithinMargin -> stringResource(R.string.speed_within_margin, excess)
        else -> stringResource(R.string.speed_within_legal)
    }

    val statusColor = when {
        isGpsSignalLost -> palette.pending
        isUnknown -> palette.unknown
        isOverMargin -> palette.dangerText
        isWithinMargin -> palette.pending
        else -> palette.confirmed
    }

    val speedDisplay = if (isGpsSignalLost) "--" else currentSpeedKmh.toString()
    val a11yDescription = if (isUnknown) {
        "Velocidad actual $speedDisplay kilómetros por hora. Límite de velocidad desconocido. Prevalece la señalización física."
    } else {
        "Velocidad actual $speedDisplay kilómetros por hora. $kindLabel ${speedEvaluation.limitKmh} kilómetros por hora. Margen ${speedEvaluation.marginKmh}. $statusText"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = a11yDescription
                liveRegion = LiveRegionMode.Polite
            },
        shape = RoundedCornerShape(18.dp),
        color = containerBg,
        border = BorderStroke(2.dp, containerBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Bloque velocímetro GPS
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = speedDisplay,
                        style = typo.speedometerValue,
                        color = if (isOverMargin) palette.dangerText else palette.textPrimary
                    )
                    Text(
                        text = " " + stringResource(R.string.speed_unit_kmh),
                        style = typo.hudLabel,
                        color = palette.textMuted,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusText,
                    style = typo.hudLabel,
                    color = statusColor,
                    maxLines = 2
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Margen aviso: +${speedEvaluation.marginKmh} km/h",
                    style = typo.caption,
                    color = palette.textSecondary
                )
            }

            // Bloque señal R-301 oficial o disco discontinuo "--"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpeedLimitSignBadge(
                    limitKmh = speedEvaluation.limitKmh,
                    limitKind = speedEvaluation.limitKind
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isUnknown) palette.unknownBg else palette.surface2,
                    border = BorderStroke(1.dp, if (isUnknown) palette.unknown else palette.border)
                ) {
                    Text(
                        text = kindLabel,
                        style = typo.hudLabel,
                        color = if (isUnknown) palette.unknown else palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SpeedLimitSignBadge(
    limitKmh: Int?,
    limitKind: SpeedLimitKind,
    modifier: Modifier = Modifier.size(72.dp)
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val isUnknown = limitKind == SpeedLimitKind.UNKNOWN || limitKmh == null

    if (isUnknown) {
        // Disco gris discontinuo obligatorio cuando el límite es UNKNOWN (RV-01)
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = palette.unknownBg,
                    radius = size.minDimension / 2f
                )
                drawCircle(
                    color = palette.unknown,
                    radius = (size.minDimension - 8.dp.toPx()) / 2f,
                    style = Stroke(
                        width = 4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                    )
                )
            }
            Text(
                text = stringResource(R.string.speed_unknown_symbol),
                style = typo.speedLimitSign,
                color = palette.textPrimary
            )
        }
    } else {
        val discBackground = if (limitKind == SpeedLimitKind.TEMPORARY) {
            androidx.compose.ui.graphics.Color(0xFFFEF08A) // Fondo amarillo señalización temporal de obras
        } else {
            DgtSignWhite
        }
        val textSize = if (limitKmh >= 100) 24.sp else 28.sp

        Box(
            modifier = modifier
                .clip(CircleShape)
                .background(discBackground),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = DgtSignRed,
                    radius = (size.minDimension - 7.dp.toPx()) / 2f,
                    style = Stroke(width = 7.dp.toPx())
                )
            }
            Text(
                text = limitKmh.toString(),
                style = typo.speedLimitSign.copy(fontSize = textSize, fontWeight = FontWeight.Black),
                color = DgtSignInk
            )
        }
    }
}
