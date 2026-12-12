package com.roadguard.gps.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Modo Oscuro Predominante — Noche Asfalto (baja fatiga ocular)
val DarkAsphaltCanvas = Color(0xFF0B0F14)
val DarkAsphaltSurface1 = Color(0xFF131922)
val DarkAsphaltSurface2 = Color(0xFF1B2330)
val DarkAsphaltElevated = Color(0xFF232D3D)
val DarkAsphaltBorder = Color(0xFF334155)

val DarkTextPrimary = Color(0xFFF4F7FB)
val DarkTextSecondary = Color(0xFFB4C2D6)
val DarkTextMuted = Color(0xFF94A3B8)

val DarkBrandCyan = Color(0xFF22D3EE)
val DarkTextOnAccent = Color(0xFF0F172A)

val DarkConfirmedGreen = Color(0xFF34D399)
val DarkConfirmedBg = Color(0xFF064E3B)
val DarkPendingAmber = Color(0xFFFBBF24)
val DarkPendingBg = Color(0xFF451A03)
val DarkInferredViolet = Color(0xFFC4B5FD)
val DarkInferredBg = Color(0xFF2E1065)
val DarkUnknownGray = Color(0xFF94A3B8)
val DarkUnknownBg = Color(0xFF1E293B)

val DarkDangerText = Color(0xFFFF8585)
val DarkDangerFill = Color(0xFFB91C1C)
val DarkDangerBg = Color(0xFF450A0A)

// Modo Claro de Alto Contraste — Día Solar (visibilidad bajo sol directo)
val LightSolarCanvas = Color(0xFFF4F6F9)
val LightSolarSurface1 = Color(0xFFFFFFFF)
val LightSolarSurface2 = Color(0xFFE2E8F0)
val LightSolarElevated = Color(0xFFF8FAFC)
val LightSolarBorder = Color(0xFF64748B)

val LightTextPrimary = Color(0xFF0B111A)
val LightTextSecondary = Color(0xFF334155)
val LightTextMuted = Color(0xFF475569)

val LightBrandBlue = Color(0xFF0369A1)
val LightTextOnAccent = Color(0xFFFFFFFF)

val LightConfirmedGreen = Color(0xFF047857)
val LightConfirmedBg = Color(0xFFD1FAE5)
val LightPendingAmber = Color(0xFFB45309)
val LightPendingBg = Color(0xFFFEF3C7)
val LightInferredViolet = Color(0xFF6D28D9)
val LightInferredBg = Color(0xFFEDE9FE)
val LightUnknownGray = Color(0xFF475569)
val LightUnknownBg = Color(0xFFE2E8F0)

val LightDangerText = Color(0xFFB91C1C)
val LightDangerFill = Color(0xFFB91C1C)
val LightDangerBg = Color(0xFFFEE2E2)

// Colores reglamentarios de señales DGT
val DgtSignRed = Color(0xFFDC2626)
val DgtSignWhite = Color(0xFFFFFFFF)
val DgtSignInk = Color(0xFF0F172A)
val DgtCameraCyan = Color(0xFF0C4A6E)
val DgtCameraBorder = Color(0xFF38BDF8)

@Immutable
data class RoadGuardPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface1: Color,
    val surface2: Color,
    val elevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val brandAccent: Color,
    val textOnAccent: Color,
    val confirmed: Color,
    val confirmedBg: Color,
    val pending: Color,
    val pendingBg: Color,
    val inferred: Color,
    val inferredBg: Color,
    val unknown: Color,
    val unknownBg: Color,
    val dangerText: Color,
    val dangerFill: Color,
    val dangerBg: Color
)

val DarkRoadGuardPalette = RoadGuardPalette(
    isDark = true,
    canvas = DarkAsphaltCanvas,
    surface1 = DarkAsphaltSurface1,
    surface2 = DarkAsphaltSurface2,
    elevated = DarkAsphaltElevated,
    border = DarkAsphaltBorder,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    textMuted = DarkTextMuted,
    brandAccent = DarkBrandCyan,
    textOnAccent = DarkTextOnAccent,
    confirmed = DarkConfirmedGreen,
    confirmedBg = DarkConfirmedBg,
    pending = DarkPendingAmber,
    pendingBg = DarkPendingBg,
    inferred = DarkInferredViolet,
    inferredBg = DarkInferredBg,
    unknown = DarkUnknownGray,
    unknownBg = DarkUnknownBg,
    dangerText = DarkDangerText,
    dangerFill = DarkDangerFill,
    dangerBg = DarkDangerBg
)

val NightDimRoadGuardPalette = DarkRoadGuardPalette.copy(
    canvas = Color(0xFF070A0E),
    surface1 = Color(0xFF10151D),
    brandAccent = Color(0xFF38BDF8)
)

val LightRoadGuardPalette = RoadGuardPalette(
    isDark = false,
    canvas = LightSolarCanvas,
    surface1 = LightSolarSurface1,
    surface2 = LightSolarSurface2,
    elevated = LightSolarElevated,
    border = LightSolarBorder,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted,
    brandAccent = LightBrandBlue,
    textOnAccent = LightTextOnAccent,
    confirmed = LightConfirmedGreen,
    confirmedBg = LightConfirmedBg,
    pending = LightPendingAmber,
    pendingBg = LightPendingBg,
    inferred = LightInferredViolet,
    inferredBg = LightInferredBg,
    unknown = LightUnknownGray,
    unknownBg = LightUnknownBg,
    dangerText = LightDangerText,
    dangerFill = LightDangerFill,
    dangerBg = LightDangerBg
)
