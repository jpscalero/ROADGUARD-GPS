import SwiftUI
import RoadGuardCore

/// Pantalla principal de navegación activa (HUD aeronáutico/automotriz de alta legibilidad).
public struct NavigationView: View {

    @ObservedObject public var viewModel: AppViewModel

    public init(viewModel: AppViewModel) {
        self.viewModel = viewModel
    }

    public var body: some View {
        let palette = viewModel.palette
        let focusBearing = viewModel.activeAlerts.first?.element.bearingDegrees ?? viewModel.currentBearingDegrees

        ScrollView {
            VStack(spacing: 12) {
                if viewModel.isDemoSimulationActive {
                    DemoBadgeView(palette: palette)
                }

                // Tarjeta de maniobra siguiente + vía actual + ETA
                ManeuverHeaderCard(viewModel: viewModel, palette: palette)

                // Mapa nativo MapLibre iOS con atribución OSM y recentrado >= 56 pt
                MapLibreMapView(
                    darkMode: viewModel.preferences.darkModePreferred,
                    isOnline: viewModel.isOnline,
                    targetPoint: viewModel.currentPosition,
                    bearingDegrees: focusBearing,
                    routePolyline: viewModel.routePolyline,
                    onRecenterTapped: { viewModel.recenterMap() }
                )
                .frame(height: 230)

                // Velocímetro tabular + disco DGT R-301 o "--" (UNKNOWN)
                SpeedLimitHudCard(
                    speedKmh: viewModel.currentSpeedKmh,
                    evaluation: viewModel.speedEvaluation,
                    isGpsSignalLost: viewModel.isGpsSignalLost,
                    palette: palette
                )

                // Chips de estado GPS, país normativo y PREDICT
                StatusChipsBar(viewModel: viewModel, palette: palette)

                // Máximo 2 alertas activas simultáneas para respetar regla del vistazo 1,5 s
                let visibleAlerts = Array(viewModel.activeAlerts.prefix(2))
                if visibleAlerts.isEmpty {
                    Text(String(localized: "no_upcoming_alerts"))
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(palette.textSecondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(14)
                        .background(RoundedRectangle(cornerRadius: 14).fill(palette.surface1))
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.border, lineWidth: 1))
                } else {
                    ForEach(visibleAlerts) { alert in
                        AlertCardBanner(alert: alert, palette: palette)
                    }
                }

                // Tarjeta discreta ROADGUARD PREDICT (siempre etiquetada como INFERRED)
                if let predict = viewModel.predictAssessment, predict.riskLevel != .LOW {
                    PredictBannerCard(assessment: predict, palette: palette)
                }

                // Controles grandes de conducción (>= 64 pt de altura táctil)
                HStack(spacing: 12) {
                    Button {
                        viewModel.updatePreferences { prefs in
                            prefs.voiceEnabled.toggle()
                        }
                    } label: {
                        Label(
                            viewModel.preferences.voiceEnabled ? "Voz activa" : "Voz silenciada",
                            systemImage: viewModel.preferences.voiceEnabled ? "speaker.wave.2.fill" : "speaker.slash.fill"
                        )
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 64)
                    }
                    .buttonStyle(.bordered)
                    .tint(viewModel.preferences.voiceEnabled ? palette.brandAccent : palette.pending)

                    Button {
                        viewModel.toggleBackgroundTracking(!viewModel.continuousBackgroundOptIn)
                    } label: {
                        Label(
                            viewModel.continuousBackgroundOptIn ? "2.º plano activo" : "Activar 2.º plano",
                            systemImage: viewModel.continuousBackgroundOptIn ? "pause.circle.fill" : "play.circle.fill"
                        )
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 64)
                    }
                    .buttonStyle(.bordered)
                    .tint(viewModel.continuousBackgroundOptIn ? palette.confirmed : palette.brandAccent)
                }

                LegalPrimacyBannerView(palette: palette)
            }
            .padding(12)
        }
        .background(palette.canvas.ignoresSafeArea())
    }
}

private struct ManeuverHeaderCard: View {
    @ObservedObject var viewModel: AppViewModel
    let palette: RoadGuardPalette

    var body: some View {
        let distText = viewModel.nextManeuverDistanceMeters.map { formatDistanceEs(Double($0)) } ?? "--"
        let remText = viewModel.remainingDistanceMeters.map { "Restan \(formatDistanceEs(Double($0)))" } ?? "Conducción libre"
        let etaText = viewModel.etaMinutes.map { " · \($0) min" } ?? ""

        HStack(spacing: 12) {
            Image(systemName: "arrow.triangle.turn.up.right.diamond.fill")
                .font(.title.bold())
                .foregroundStyle(palette.brandAccent)
                .frame(width: 56, height: 56)
                .background(RoundedRectangle(cornerRadius: 14).fill(palette.surface2))

            VStack(alignment: .leading, spacing: 3) {
                Text(distText)
                    .font(.title2.bold().monospacedDigit())
                    .foregroundStyle(palette.textPrimary)
                Text(viewModel.nextManeuverText)
                    .font(.headline)
                    .foregroundStyle(palette.textPrimary)
                    .lineLimit(2)
                Text("\(viewModel.currentRoadName) · \(remText)\(etaText)")
                    .font(.subheadline)
                    .foregroundStyle(palette.textSecondary)
                    .lineLimit(1)
            }
            Spacer()
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.brandAccent, lineWidth: 2))
    }
}

private struct SpeedLimitHudCard: View {
    let speedKmh: Int
    let evaluation: SpeedEvaluation
    let isGpsSignalLost: Bool
    let palette: RoadGuardPalette

    var body: some View {
        let isUnknown = evaluation.limitKind == .UNKNOWN || evaluation.limitKmh == nil
        let excess = evaluation.excessKmh ?? 0
        let isOver = !isUnknown && evaluation.isOverThreshold
        let isWithinMargin = !isUnknown && !isOver && excess > 0

        let bg = isOver ? palette.dangerBg : (isWithinMargin ? palette.pendingBg : palette.surface1)
        let border = isOver ? palette.dangerText : (isWithinMargin ? palette.pending : palette.border)
        let speedText = isGpsSignalLost ? "--" : "\(speedKmh)"

        HStack {
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text(speedText)
                        .font(.system(size: 52, weight: .heavy, design: .rounded).monospacedDigit())
                        .foregroundStyle(isOver ? palette.dangerText : palette.textPrimary)
                    Text(String(localized: "speed_unit_kmh"))
                        .font(.headline)
                        .foregroundStyle(palette.textMuted)
                }

                Text(statusText(isUnknown: isUnknown, isOver: isOver, isWithinMargin: isWithinMargin, excess: excess))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(isOver ? palette.dangerText : (isWithinMargin ? palette.pending : (isUnknown ? palette.unknown : palette.confirmed)))

                Text("Margen aviso: +\(evaluation.marginKmh) km/h")
                    .font(.caption)
                    .foregroundStyle(palette.textSecondary)
            }

            Spacer()

            VStack(spacing: 6) {
                DgtSpeedSignBadge(
                    limitKmh: evaluation.limitKmh,
                    limitKind: evaluation.limitKind,
                    palette: palette
                )
                Text(limitKindLabel(evaluation.limitKind))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(isUnknown ? palette.unknown : palette.textPrimary)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(RoundedRectangle(cornerRadius: 6).fill(isUnknown ? palette.unknownBg : palette.surface2))
            }
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 18).fill(bg))
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(border, lineWidth: 2))
        .accessibilityElement(children: .combine)
    }

    private func statusText(isUnknown: Bool, isOver: Bool, isWithinMargin: Bool, excess: Int) -> String {
        if isGpsSignalLost { return String(localized: "gps_signal_lost") }
        if isUnknown { return String(localized: "speed_unknown_label") }
        if isOver { return "Exceso sobre margen (+\(excess) km/h)" }
        if isWithinMargin { return "Dentro del margen (+\(excess) km/h)" }
        return String(localized: "speed_within_legal")
    }

    private func limitKindLabel(_ kind: SpeedLimitKind) -> String {
        switch kind {
        case .GENERAL: return String(localized: "speed_limit_general")
        case .SPECIFIC: return String(localized: "speed_limit_specific")
        case .TEMPORARY: return String(localized: "speed_limit_temporary")
        case .VARIABLE: return String(localized: "speed_limit_variable")
        case .UNKNOWN: return String(localized: "speed_unknown_label")
        }
    }
}

private struct DgtSpeedSignBadge: View {
    let limitKmh: Int?
    let limitKind: SpeedLimitKind
    let palette: RoadGuardPalette

    var body: some View {
        let isUnknown = limitKind == .UNKNOWN || limitKmh == nil
        ZStack {
            if isUnknown {
                Circle()
                    .fill(palette.unknownBg)
                    .overlay(
                        Circle()
                            .strokeBorder(style: StrokeStyle(lineWidth: 4, dash: [8, 6]))
                            .foregroundStyle(palette.unknown)
                    )
                Text("--")
                    .font(.title.bold())
                    .foregroundStyle(palette.textPrimary)
            } else {
                Circle()
                    .fill(limitKind == .TEMPORARY ? Color(hex: 0xFEF08A) : Color.white)
                    .overlay(
                        Circle()
                            .strokeBorder(Color(hex: 0xDC2626), lineWidth: 7)
                    )
                Text("\(limitKmh ?? 0)")
                    .font(.system(size: (limitKmh ?? 0) >= 100 ? 22 : 28, weight: .black, design: .rounded).monospacedDigit())
                    .foregroundStyle(Color(hex: 0x0F172A))
            }
        }
        .frame(width: 72, height: 72)
    }
}

private struct StatusChipsBar: View {
    @ObservedObject var viewModel: AppViewModel
    let palette: RoadGuardPalette

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                let gpsLabel = viewModel.isGpsSignalLost
                    ? String(localized: "gps_signal_lost")
                    : (viewModel.gpsAccuracyMeters.map { "GPS ±\(Int($0.rounded())) m" } ?? "GPS sincronizando")
                StatusPill(
                    text: gpsLabel,
                    color: viewModel.isGpsSignalLost ? palette.dangerText : palette.confirmed,
                    palette: palette
                )

                StatusPill(
                    text: geoCountryTitleEs(viewModel.geoCountry),
                    color: palette.brandAccent,
                    palette: palette
                )

                if viewModel.isDrivingLocked {
                    StatusPill(
                        text: String(localized: "driving_lock_notice"),
                        color: palette.dangerText,
                        palette: palette
                    )
                }
            }
        }
    }
}

private struct StatusPill: View {
    let text: String
    let color: Color
    let palette: RoadGuardPalette

    var body: some View {
        Text(text)
            .font(.caption.weight(.semibold))
            .foregroundStyle(color)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(Capsule().fill(palette.surface1))
            .overlay(Capsule().stroke(color, lineWidth: 1))
    }
}

private struct AlertCardBanner: View {
    let alert: ActiveAlert
    let palette: RoadGuardPalette

    var body: some View {
        let isCamera = alert.element.enforcementCategory == .CAMERA
        let isRadar = alert.element.enforcementCategory == .RADAR
        let border = alert.priority == .CRITICAL_NAV_HAZARD
            ? palette.dangerText
            : (isCamera ? Color(hex: 0x38BDF8) : (alert.priority == .RELEVANT_SIGN ? palette.pending : palette.brandAccent))

        HStack(spacing: 12) {
            Image(systemName: iconName(for: alert.element))
                .font(.title2.bold())
                .foregroundStyle(border)
                .frame(width: 52, height: 52)
                .background(RoundedRectangle(cornerRadius: 12).fill(palette.surface2))

            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text(categoryTag(for: alert.element))
                        .font(.caption2.bold())
                        .foregroundStyle(isCamera ? Color(hex: 0x38BDF8) : (isRadar ? palette.dangerText : palette.textPrimary))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(Capsule().fill(palette.surface2))

                    Text(verificationLabel(alert.element.verificationState))
                        .font(.caption2.bold())
                        .foregroundStyle(verificationColor(alert.element.verificationState))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(Capsule().fill(palette.surface2))
                }

                Text(alert.messageEs)
                    .font(.headline)
                    .foregroundStyle(palette.textPrimary)
                    .lineLimit(2)

                Text("\(alert.element.roadName) · \(alert.element.sourceLabel)")
                    .font(.caption)
                    .foregroundStyle(palette.textSecondary)
                    .lineLimit(1)
            }

            Spacer()

            Text(formatDistanceEs(alert.distanceMeters))
                .font(.title3.bold().monospacedDigit())
                .foregroundStyle(alert.priority == .CRITICAL_NAV_HAZARD ? palette.dangerText : palette.brandAccent)
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 16).fill(alert.priority == .CRITICAL_NAV_HAZARD ? palette.dangerBg : palette.surface1))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(border, lineWidth: 2))
    }

    private func iconName(for element: RoadElement) -> String {
        switch element.enforcementCategory {
        case .RADAR: return "camera.metering.center.weighted"
        case .CAMERA: return "video.fill"
        case .CONTROL: return "shield.lefthalf.filled"
        case .none:
            switch element.category {
            case .STOP: return "octagon.fill"
            case .GIVE_WAY: return "exclamationmark.triangle.fill"
            case .PEDESTRIAN_CROSSING: return "figure.walk"
            case .TRAFFIC_LIGHT: return "light.beacon.max.fill"
            case .SPEED_LIMIT: return "gauge.with.needle.fill"
            case .DANGER: return "exclamationmark.octagon.fill"
            case .OTHER: return "signpost.right.fill"
            }
        }
    }

    private func categoryTag(for element: RoadElement) -> String {
        switch element.enforcementCategory {
        case .RADAR: return String(localized: "category_radar")
        case .CAMERA: return String(localized: "category_camera")
        case .CONTROL: return String(localized: "category_control")
        case .none:
            switch element.category {
            case .STOP: return String(localized: "sign_stop")
            case .GIVE_WAY: return String(localized: "sign_give_way")
            case .PEDESTRIAN_CROSSING: return String(localized: "sign_pedestrian")
            case .TRAFFIC_LIGHT: return String(localized: "sign_traffic_light")
            case .SPEED_LIMIT: return String(localized: "sign_speed_limit")
            case .DANGER: return String(localized: "sign_danger")
            case .OTHER: return String(localized: "sign_other")
            }
        }
    }

    private func verificationLabel(_ state: VerificationState) -> String {
        switch state {
        case .CONFIRMED: return String(localized: "verification_confirmed")
        case .PENDING: return String(localized: "verification_pending")
        case .INFERRED: return String(localized: "verification_inferred")
        }
    }

    private func verificationColor(_ state: VerificationState) -> Color {
        switch state {
        case .CONFIRMED: return palette.confirmed
        case .PENDING: return palette.pending
        case .INFERRED: return palette.inferred
        }
    }
}

private struct PredictBannerCard: View {
    let assessment: RoadPredictAssessment
    let palette: RoadGuardPalette

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("INFERIDO · ROADGUARD PREDICT")
                    .font(.caption.bold())
                    .foregroundStyle(palette.inferred)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Capsule().fill(palette.inferredBg))
                Spacer()
                Text("Prob. \(Int((assessment.riskScore * 100).rounded())) %")
                    .font(.caption.bold().monospacedDigit())
                    .foregroundStyle(palette.inferred)
            }
            Text(assessment.advisoryMessageEs)
                .font(.subheadline)
                .foregroundStyle(palette.textPrimary)
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14).fill(palette.surface1))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.inferred, lineWidth: 1.5))
    }
}

public func formatDistanceEs(_ distanceMeters: Double) -> String {
    let meters = max(0, Int(distanceMeters.rounded()))
    if meters >= 1000 {
        let km = Double(meters) / 1000.0
        return String(format: "%.1f km", km).replacingOccurrences(of: ".", with: ",")
    }
    return "\(meters) m"
}
