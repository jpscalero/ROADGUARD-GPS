import SwiftUI
import Combine
import RoadGuardCore

// MARK: - Paleta de Copiloto Técnico de Precisión (Noche Asfalto / Día Solar)

public extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

public struct RoadGuardPalette: Sendable {
    public let isDark: Bool
    public let canvas: Color
    public let surface1: Color
    public let surface2: Color
    public let elevated: Color
    public let border: Color
    public let textPrimary: Color
    public let textSecondary: Color
    public let textMuted: Color
    public let brandAccent: Color
    public let textOnAccent: Color
    public let confirmed: Color
    public let confirmedBg: Color
    public let pending: Color
    public let pendingBg: Color
    public let inferred: Color
    public let inferredBg: Color
    public let unknown: Color
    public let unknownBg: Color
    public let dangerText: Color
    public let dangerFill: Color
    public let dangerBg: Color

    public static let darkNocheAsfalto = RoadGuardPalette(
        isDark: true,
        canvas: Color(hex: 0x0B0F14),
        surface1: Color(hex: 0x131922),
        surface2: Color(hex: 0x1B2330),
        elevated: Color(hex: 0x232D3D),
        border: Color(hex: 0x334155),
        textPrimary: Color(hex: 0xF4F7FB),
        textSecondary: Color(hex: 0xB4C2D6),
        textMuted: Color(hex: 0x94A3B8),
        brandAccent: Color(hex: 0x22D3EE),
        textOnAccent: Color(hex: 0x0F172A),
        confirmed: Color(hex: 0x34D399),
        confirmedBg: Color(hex: 0x064E3B),
        pending: Color(hex: 0xFBBF24),
        pendingBg: Color(hex: 0x451A03),
        inferred: Color(hex: 0xC4B5FD),
        inferredBg: Color(hex: 0x2E1065),
        unknown: Color(hex: 0x94A3B8),
        unknownBg: Color(hex: 0x1E293B),
        dangerText: Color(hex: 0xFF8585),
        dangerFill: Color(hex: 0xB91C1C),
        dangerBg: Color(hex: 0x450A0A)
    )

    public static let lightDiaSolar = RoadGuardPalette(
        isDark: false,
        canvas: Color(hex: 0xF4F6F9),
        surface1: Color(hex: 0xFFFFFF),
        surface2: Color(hex: 0xE2E8F0),
        elevated: Color(hex: 0xF8FAFC),
        border: Color(hex: 0x64748B),
        textPrimary: Color(hex: 0x0B111A),
        textSecondary: Color(hex: 0x334155),
        textMuted: Color(hex: 0x475569),
        brandAccent: Color(hex: 0x0369A1),
        textOnAccent: Color(hex: 0xFFFFFF),
        confirmed: Color(hex: 0x047857),
        confirmedBg: Color(hex: 0xD1FAE5),
        pending: Color(hex: 0xB45309),
        pendingBg: Color(hex: 0xFEF3C7),
        inferred: Color(hex: 0x6D28D9),
        inferredBg: Color(hex: 0xEDE9FE),
        unknown: Color(hex: 0x475569),
        unknownBg: Color(hex: 0xE2E8F0),
        dangerText: Color(hex: 0xB91C1C),
        dangerFill: Color(hex: 0xB91C1C),
        dangerBg: Color(hex: 0xFEE2E2)
    )
}

// MARK: - Modelos de UI iOS / CarPlay

public enum AppTab: Hashable {
    case home
    case navigation
    case searchRoutes
    case settings
    case privacy
}

public enum AppLanguage: String, CaseIterable, Identifiable, Sendable {
    case esES = "es-ES"
    case ca = "ca"
    case eu = "eu"
    case gl = "gl"
    case en = "en"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .esES: return "Castellano (España)"
        case .ca: return "Català"
        case .eu: return "Euskara"
        case .gl: return "Galego"
        case .en: return "English"
        }
    }
}

public enum EnvironmentalBadge: String, CaseIterable, Identifiable, Codable, Sendable {
    case badgeZero = "0"
    case badgeEco = "ECO"
    case badgeC = "C"
    case badgeB = "B"
    case none = "Sin distintivo"

    public var id: String { rawValue }
}

public struct RouteAlternativeOption: Identifiable, Equatable, Sendable {
    public let id: String
    public let titleEs: String
    public let summaryEs: String
    public let distanceMeters: Int
    public let durationMinutes: Int
    public let hasTolls: Bool
    public let zbeComplianceNoteEs: String
    public let predictSummaryEs: String
    public let polyline: [GeoPoint]
    public let isEstimated: Bool
}

@MainActor
public final class AppViewModel: ObservableObject {

    public static let shared = AppViewModel()

    // Dependencias principales
    public let locationService: LocationManagerService
    public let voiceService: VoiceAlertService
    public let storeKitManager: StoreKitSubscriptionManager

    private let alertFilterEngine = AlertFilterEngine()
    private let speedEvaluator = SpeedLimitEvaluator()
    private let predictEngine = RoadGuardPredictEngine()

    // Navegación UI
    @Published public var selectedTab: AppTab = .home
    @Published public var selectedLanguage: AppLanguage = .esES {
        didSet {
            voiceService.preferredLanguageCode = selectedLanguage.rawValue
            UserDefaults.standard.set(selectedLanguage.rawValue, forKey: Self.languageStorageKey)
        }
    }

    // Estado de conducción y telemetría
    @Published public var currentPosition: GeoPoint = GeoPoint(lat: 40.4168, lon: -3.7038)
    @Published public var currentBearingDegrees: Double? = nil
    @Published public var currentSpeedKmh: Int = 0
    @Published public var speedEvaluation: SpeedEvaluation = SpeedEvaluation(
        currentSpeedKmh: 0,
        limitKmh: nil,
        limitKind: .UNKNOWN,
        excessKmh: nil,
        isOverThreshold: false,
        marginKmh: 5
    )
    @Published public var currentRoadName: String = "Vía sin identificar"
    @Published public var nextManeuverText: String = "Sin ruta activa"
    @Published public var nextManeuverDistanceMeters: Int? = nil
    @Published public var remainingDistanceMeters: Int? = nil
    @Published public var etaMinutes: Int? = nil
    @Published public var gpsAccuracyMeters: Double? = nil
    @Published public var isGpsSignalLost: Bool = false
    @Published public var isOnline: Bool = true
    @Published public var isDemoSimulationActive: Bool = false

    // Alertas y capa predictiva
    @Published public var preferences: AlertPreferences = AlertPreferences()
    @Published public var audioOutputMode: AudioOutputMode = .AUTO_A2DP
    @Published public var geoCountry: GeoCountry = .ES
    @Published public var routePolyline: [GeoPoint] = []
    @Published public var activeAlerts: [ActiveAlert] = []
    @Published public var nextRadarAlert: ActiveAlert? = nil
    @Published public var nextSignAlert: ActiveAlert? = nil
    @Published public var predictAssessment: RoadPredictAssessment? = nil

    // Búsqueda de rutas y ZBE
    @Published public var searchQuery: String = ""
    @Published public var selectedDestinationTitle: String? = nil
    @Published public var environmentalBadge: EnvironmentalBadge = .badgeEco
    @Published public var routeAlternatives: [RouteAlternativeOption] = []
    @Published public var selectedRouteId: String? = nil

    // Privacidad RGPD (todo desactivado por defecto)
    @Published public var localHistoryOptIn: Bool = false
    @Published public var continuousBackgroundOptIn: Bool = false
    @Published public var anonymousTelemetryOptIn: Bool = false
    @Published public var localHistoryEvents: [String] = []

    // Suscripciones StoreKit 2 (FREE / PREMIUM / PREMIUM_PLUS)
    @Published public var subscriptionTier: SubscriptionTier = .FREE
    @Published public var billingPeriod: BillingPeriod = .NONE

    // Diagnóstico OBD-II solo lectura
    @Published public var obd2StatusText: String = "OBD-II inactivo (modo GNSS)"
    @Published public var lastObd2SpeedKmh: Int? = nil

    private var catalogElements: [RoadElement] = AppViewModel.demoReferenceCatalog
    private var cancellables: Set<AnyCancellable> = []
    private var demoTimer: Timer?
    private var demoFrameIndex: Int = 0

    public var isDrivingLocked: Bool {
        currentSpeedKmh > 10
    }

    public var palette: RoadGuardPalette {
        preferences.darkModePreferred ? .darkNocheAsfalto : .lightDiaSolar
    }

    private static let prefsStorageKey = "roadguard_ios_alert_preferences_v1"
    private static let audioStorageKey = "roadguard_ios_audio_mode_v1"
    private static let languageStorageKey = "roadguard_ios_language_v1"
    private static let subscriptionTierStorageKey = "roadguard_ios_subscription_tier_v1"
    private static let billingPeriodStorageKey = "roadguard_ios_billing_period_v1"

    private init() {
        self.locationService = LocationManagerService()
        self.voiceService = VoiceAlertService()
        self.storeKitManager = StoreKitSubscriptionManager()
        restorePersistedSettings()
        self.storeKitManager.onEntitlementChanged = { [weak self] tier, period in
            self?.setSubscription(tier: tier, period: period)
        }
        bindLocationUpdates()
        refreshRouteCatalogPresets()
    }

    public func hasEntitlement(_ feature: FeatureKey) -> Bool {
        EntitlementPolicy.isFeatureEnabled(tier: subscriptionTier, feature: feature)
    }

    public func setSubscription(tier: SubscriptionTier, period: BillingPeriod) {
        subscriptionTier = tier
        billingPeriod = tier == .FREE ? .NONE : period
        UserDefaults.standard.set(tier.rawValue, forKey: Self.subscriptionTierStorageKey)
        UserDefaults.standard.set(billingPeriod.rawValue, forKey: Self.billingPeriodStorageKey)

        let baselineCategories = EntitlementPolicy.enforceSafetyBaseline(
            tier: tier,
            selectedCategories: preferences.enabledCategories
        )
        if baselineCategories != preferences.enabledCategories {
            updatePreferences { prefs in
                prefs.enabledCategories = baselineCategories
            }
        }
    }

    public func purchaseSubscription(tier: SubscriptionTier, period: BillingPeriod) async -> Bool {
        let purchased = await storeKitManager.purchase(tier: tier, period: period)
        if purchased {
            setSubscription(tier: tier, period: period)
        }
        return purchased
    }

    public func updatePreferences(_ transform: (inout AlertPreferences) -> Void) {
        var updated = preferences
        transform(&updated)
        preferences = updated
        persistPreferences(updated)
        reEvaluatePosition(
            position: currentPosition,
            bearing: currentBearingDegrees,
            speedKmh: currentSpeedKmh,
            limitKmh: speedEvaluation.limitKmh,
            limitKind: speedEvaluation.limitKind
        )
    }

    public func setAudioOutputMode(_ mode: AudioOutputMode) {
        audioOutputMode = mode
        voiceService.audioOutputMode = mode
        UserDefaults.standard.set(mode.rawValue, forKey: Self.audioStorageKey)
    }

    public func testVoiceAlert() {
        voiceService.speakTestPhrase(mode: audioOutputMode)
    }

    public func setGeoCountry(_ country: GeoCountry) {
        geoCountry = country
        reEvaluatePosition(
            position: currentPosition,
            bearing: currentBearingDegrees,
            speedKmh: currentSpeedKmh,
            limitKmh: speedEvaluation.limitKmh,
            limitKind: speedEvaluation.limitKind
        )
    }

    public func toggleBackgroundTracking(_ enable: Bool) {
        continuousBackgroundOptIn = enable
        if enable {
            locationService.startTracking(enableBackground: true)
        } else {
            locationService.stopTracking()
        }
    }

    public func toggleDemoSimulation(_ enable: Bool) {
        if enable {
            startDemoSimulation()
        } else {
            stopDemoSimulation()
        }
    }

    public func searchRoutes(for query: String) {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        selectedDestinationTitle = trimmed.isEmpty ? "Corredor M-30 Norte (DEMO)" : trimmed
        refreshRouteCatalogPresets()
    }

    public func activateRoute(_ option: RouteAlternativeOption) {
        selectedRouteId = option.id
        selectedDestinationTitle = option.titleEs
        routePolyline = option.polyline
        remainingDistanceMeters = option.distanceMeters
        etaMinutes = option.durationMinutes
        nextManeuverText = "Siga por \(option.titleEs)"
        nextManeuverDistanceMeters = min(450, option.distanceMeters)
        reEvaluatePosition(
            position: currentPosition,
            bearing: currentBearingDegrees,
            speedKmh: currentSpeedKmh,
            limitKmh: speedEvaluation.limitKmh,
            limitKind: speedEvaluation.limitKind
        )
        selectedTab = .navigation
    }

    public func clearActiveRoute() {
        selectedRouteId = nil
        selectedDestinationTitle = nil
        routePolyline = []
        remainingDistanceMeters = nil
        etaMinutes = nil
        nextManeuverText = "Conducción libre"
        nextManeuverDistanceMeters = nil
        predictAssessment = nil
    }

    public func ingestObd2ReadOnlyPayload(command: String, rawResponse: String) {
        let outcome = Obd2ReadOnlyParser.parseResponse(rawResponse: rawResponse, forCommand: command)
        switch outcome {
        case .success(let reading):
            switch reading {
            case .speedKmh(let kmh):
                lastObd2SpeedKmh = kmh
                obd2StatusText = "OBD-II CAN (solo lectura): \(kmh) km/h"
                if isGpsSignalLost {
                    currentSpeedKmh = kmh
                }
            case .engineRpm(let rpm):
                obd2StatusText = "OBD-II RPM: \(Int(rpm.rounded()))"
            case .coolantTempCelsius(let temp):
                obd2StatusText = "OBD-II Refrigerante: \(temp) °C"
            case .batteryVoltage(let volts):
                obd2StatusText = String(format: "OBD-II Batería: %.1f V", volts)
            case .supportedPidsMask(let mask):
                obd2StatusText = "OBD-II PIDs activos: \(mask)"
            }
        case .failure(let reason, _):
            lastObd2SpeedKmh = nil
            obd2StatusText = "OBD-II fallback GNSS (\(reason.rawValue))"
        }
    }

    public func buildGdprExportJson() -> String {
        let payload: [String: Any] = [
            "app": "ROADGUARD GPS iOS",
            "rgpd_policy": "Procesamiento local prioritario; sin grabación continua ni historial permanente por defecto.",
            "local_history_opt_in": localHistoryOptIn,
            "continuous_background_opt_in": continuousBackgroundOptIn,
            "anonymous_telemetry_opt_in": anonymousTelemetryOptIn,
            "geo_country": geoCountry.rawValue,
            "language": selectedLanguage.rawValue,
            "subscription_tier": subscriptionTier.rawValue,
            "billing_period": billingPeriod.rawValue,
            "speed_margin_kmh": preferences.speedMarginKmh,
            "local_history_entries_count": localHistoryEvents.count,
            "local_history": localHistoryEvents
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: payload, options: [.prettyPrinted, .sortedKeys]),
              let json = String(data: data, encoding: .utf8) else {
            return "{}"
        }
        return json
    }

    public func clearLocalHistory() {
        localHistoryEvents.removeAll()
        alertFilterEngine.clearCooldowns()
        activeAlerts = []
        nextRadarAlert = nil
        nextSignAlert = nil
    }

    public func recenterMap() {
        if let gpsPoint = locationService.currentPoint, !isDemoSimulationActive {
            currentPosition = gpsPoint
        }
    }

    // MARK: - Simulación de corredor DEMO

    private func startDemoSimulation() {
        demoTimer?.invalidate()
        alertFilterEngine.clearCooldowns()
        speedEvaluator.reset()
        demoFrameIndex = 0
        catalogElements = Self.demoReferenceCatalog
        routePolyline = Self.demoRoutePolyline
        isDemoSimulationActive = true
        if localHistoryOptIn {
            localHistoryEvents.append("Inicio simulación DEMO M-30 (\(ISO8601DateFormatter().string(from: Date())))")
        }

        applyDemoFrame(Self.demoFrames[0])

        demoTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.isDemoSimulationActive else { return }
                self.demoFrameIndex = (self.demoFrameIndex + 1) % Self.demoFrames.count
                self.applyDemoFrame(Self.demoFrames[self.demoFrameIndex])
            }
        }
    }

    private func stopDemoSimulation() {
        demoTimer?.invalidate()
        demoTimer = nil
        isDemoSimulationActive = false
        alertFilterEngine.clearCooldowns()
        speedEvaluator.reset()
        routePolyline = []
        currentSpeedKmh = 0
        currentRoadName = "Vía sin identificar"
        nextManeuverText = "Sin ruta activa"
        nextManeuverDistanceMeters = nil
        remainingDistanceMeters = nil
        etaMinutes = nil
        isGpsSignalLost = false
        activeAlerts = []
        nextRadarAlert = nil
        nextSignAlert = nil
        predictAssessment = nil
        speedEvaluation = speedEvaluator.evaluate(
            currentSpeedKmh: 0,
            limitKmh: nil,
            limitKind: .UNKNOWN,
            marginKmh: preferences.speedMarginKmh
        )
    }

    private func applyDemoFrame(_ frame: DemoCorridorFrame) {
        currentPosition = frame.point
        currentBearingDegrees = frame.bearingDegrees
        currentSpeedKmh = frame.speedKmh
        currentRoadName = frame.roadName
        nextManeuverText = frame.maneuverText
        nextManeuverDistanceMeters = frame.maneuverDistanceMeters
        isGpsSignalLost = frame.isTunnelSignalLost
        gpsAccuracyMeters = frame.isTunnelSignalLost ? nil : 4.2

        let total = SpatialMath.totalPolylineLengthMeters(Self.demoRoutePolyline)
        let proj = SpatialMath.projectOntoPolyline(point: frame.point, polyline: Self.demoRoutePolyline)
        let remMeters = max(0, Int((total - (proj?.alongTrackMeters ?? 0.0)).rounded()))
        remainingDistanceMeters = remMeters
        etaMinutes = max(1, Int(((Double(remMeters) / 1000.0) / Double(max(30, frame.speedKmh)) * 60.0).rounded()))

        reEvaluatePosition(
            position: frame.point,
            bearing: frame.bearingDegrees,
            speedKmh: frame.speedKmh,
            limitKmh: frame.limitKmh,
            limitKind: frame.limitKind
        )
    }

    private func reEvaluatePosition(
        position: GeoPoint,
        bearing: Double?,
        speedKmh: Int,
        limitKmh: Int?,
        limitKind: SpeedLimitKind
    ) {
        let eval = speedEvaluator.evaluate(
            currentSpeedKmh: speedKmh,
            limitKmh: limitKmh,
            limitKind: limitKind,
            marginKmh: preferences.speedMarginKmh
        )
        speedEvaluation = eval

        let nowMs = Int64(Date().timeIntervalSince1970 * 1000.0)
        let preview = alertFilterEngine.evaluate(
            elements: catalogElements,
            vehiclePosition: position,
            vehicleBearingDegrees: bearing,
            currentSpeedKmh: speedKmh,
            routePolyline: routePolyline,
            preferences: preferences,
            geoCountry: geoCountry,
            speedEvaluation: eval,
            nowEpochMs: nowMs,
            respectCooldown: false
        )

        let triggered = alertFilterEngine.evaluate(
            elements: catalogElements,
            vehiclePosition: position,
            vehicleBearingDegrees: bearing,
            currentSpeedKmh: speedKmh,
            routePolyline: routePolyline,
            preferences: preferences,
            geoCountry: geoCountry,
            speedEvaluation: eval,
            nowEpochMs: nowMs,
            respectCooldown: true
        )

        if !triggered.isEmpty {
            voiceService.dispatchAlerts(triggered, preferences: preferences)
        }

        activeAlerts = preview
        nextRadarAlert = preview.first { $0.element.enforcementCategory == .RADAR }
        nextSignAlert = preview.first {
            $0.element.enforcementCategory == nil &&
            [.STOP, .GIVE_WAY, .PEDESTRIAN_CROSSING, .TRAFFIC_LIGHT, .SPEED_LIMIT].contains($0.element.category)
        }

        if routePolyline.count >= 3 {
            predictAssessment = predictEngine.assessUpcomingCorridor(
                upcomingPolyline: routePolyline,
                currentSpeedKmh: speedKmh,
                isInviveCorridor: false,
                historicalIncidentDensity: 0.38,
                weatherRiskFactor: 0.15
            )
        } else {
            predictAssessment = nil
        }
    }

    private func bindLocationUpdates() {
        locationService.$currentPoint
            .compactMap { $0 }
            .sink { [weak self] point in
                guard let self, !self.isDemoSimulationActive else { return }
                self.currentPosition = point
                self.currentBearingDegrees = self.locationService.currentBearingDegrees
                self.currentSpeedKmh = self.locationService.currentSpeedKmh
                self.gpsAccuracyMeters = self.locationService.gpsAccuracyMeters
                self.isGpsSignalLost = self.locationService.isGpsSignalLost
                self.reEvaluatePosition(
                    position: point,
                    bearing: self.currentBearingDegrees,
                    speedKmh: self.currentSpeedKmh,
                    limitKmh: self.speedEvaluation.limitKmh,
                    limitKind: self.speedEvaluation.limitKind
                )
            }
            .store(in: &cancellables)
    }

    private func refreshRouteCatalogPresets() {
        let zbeOk = environmentalBadge == .badgeZero || environmentalBadge == .badgeEco || environmentalBadge == .badgeC
        let zbeStatus = zbeOk
            ? "ZBE Madrid: Acceso compatible con distintivo \(environmentalBadge.rawValue)"
            : "ZBE Madrid: Restringido (verifique ordenanza municipal vigente)"

        routeAlternatives = [
            RouteAlternativeOption(
                id: "route-fast",
                titleEs: "Corredor M-30 Central (Más rápida)",
                summaryEs: "Equilibrio óptimo en tronco principal sin peajes",
                distanceMeters: 1850,
                durationMinutes: 4,
                hasTolls: false,
                zbeComplianceNoteEs: zbeStatus,
                predictSummaryEs: "Riesgo PREDICT: Medio en incorporación norte (Inferido)",
                polyline: Self.demoRoutePolyline,
                isEstimated: true
            ),
            RouteAlternativeOption(
                id: "route-eco",
                titleEs: "Alternativa Eficiente Castellana",
                summaryEs: "Menor pendiente y velocidad constante",
                distanceMeters: 2300,
                durationMinutes: 6,
                hasTolls: false,
                zbeComplianceNoteEs: zbeStatus,
                predictSummaryEs: "Riesgo PREDICT: Bajo en pasos regulados (Inferido)",
                polyline: [
                    GeoPoint(lat: 40.4140, lon: -3.6905),
                    GeoPoint(lat: 40.4220, lon: -3.6902),
                    GeoPoint(lat: 40.4310, lon: -3.6898)
                ],
                isEstimated: true
            ),
            RouteAlternativeOption(
                id: "route-avoid-zbe",
                titleEs: "Circunvalación Exterior (Evita ZBE)",
                summaryEs: "Trayecto exterior fuera de perímetro restringido",
                distanceMeters: 3100,
                durationMinutes: 7,
                hasTolls: false,
                zbeComplianceNoteEs: "Fuera de perímetro ZBE central",
                predictSummaryEs: "Riesgo PREDICT: Bajo · curva enlace 210 m (Inferido)",
                polyline: [
                    GeoPoint(lat: 40.4140, lon: -3.6520),
                    GeoPoint(lat: 40.4220, lon: -3.6480),
                    GeoPoint(lat: 40.4310, lon: -3.6530)
                ],
                isEstimated: true
            )
        ]
    }

    private func persistPreferences(_ prefs: AlertPreferences) {
        if let data = try? JSONEncoder().encode(prefs) {
            UserDefaults.standard.set(data, forKey: Self.prefsStorageKey)
        }
    }

    private func restorePersistedSettings() {
        if let data = UserDefaults.standard.data(forKey: Self.prefsStorageKey),
           let decoded = try? JSONDecoder().decode(AlertPreferences.self, from: data) {
            preferences = decoded
        }
        if let rawAudio = UserDefaults.standard.string(forKey: Self.audioStorageKey),
           let mode = AudioOutputMode(rawValue: rawAudio) {
            audioOutputMode = mode
            voiceService.audioOutputMode = mode
        }
        if let rawLang = UserDefaults.standard.string(forKey: Self.languageStorageKey),
           let lang = AppLanguage(rawValue: rawLang) {
            selectedLanguage = lang
            voiceService.preferredLanguageCode = lang.rawValue
        }
        if let rawTier = UserDefaults.standard.string(forKey: Self.subscriptionTierStorageKey),
           let tier = SubscriptionTier(rawValue: rawTier) {
            subscriptionTier = tier
        }
        if let rawPeriod = UserDefaults.standard.string(forKey: Self.billingPeriodStorageKey),
           let period = BillingPeriod(rawValue: rawPeriod) {
            billingPeriod = subscriptionTier == .FREE ? .NONE : period
        }
        preferences.enabledCategories = EntitlementPolicy.enforceSafetyBaseline(
            tier: subscriptionTier,
            selectedCategories: preferences.enabledCategories
        )
    }

    // MARK: - Datos DEMO de referencia etiquetados

    private struct DemoCorridorFrame {
        let point: GeoPoint
        let bearingDegrees: Double
        let speedKmh: Int
        let limitKmh: Int?
        let limitKind: SpeedLimitKind
        let roadName: String
        let maneuverText: String
        let maneuverDistanceMeters: Int
        let isTunnelSignalLost: Bool

        init(
            point: GeoPoint,
            bearingDegrees: Double,
            speedKmh: Int,
            limitKmh: Int?,
            limitKind: SpeedLimitKind,
            roadName: String,
            maneuverText: String,
            maneuverDistanceMeters: Int,
            isTunnelSignalLost: Bool = false
        ) {
            self.point = point
            self.bearingDegrees = bearingDegrees
            self.speedKmh = speedKmh
            self.limitKmh = limitKmh
            self.limitKind = limitKind
            self.roadName = roadName
            self.maneuverText = maneuverText
            self.maneuverDistanceMeters = maneuverDistanceMeters
            self.isTunnelSignalLost = isTunnelSignalLost
        }
    }

    private static let demoRoutePolyline: [GeoPoint] = [
        GeoPoint(lat: 40.4140, lon: -3.6625),
        GeoPoint(lat: 40.4180, lon: -3.6625),
        GeoPoint(lat: 40.4220, lon: -3.6625),
        GeoPoint(lat: 40.4260, lon: -3.6625),
        GeoPoint(lat: 40.4310, lon: -3.6625)
    ]

    private static let demoFrames: [DemoCorridorFrame] = [
        DemoCorridorFrame(
            point: GeoPoint(lat: 40.4150, lon: -3.6625),
            bearingDegrees: 0.0,
            speedKmh: 88,
            limitKmh: 90,
            limitKind: .SPECIFIC,
            roadName: "M-30 Calzada Central (DEMO)",
            maneuverText: "Siga recto por M-30 Central",
            maneuverDistanceMeters: 950
        ),
        DemoCorridorFrame(
            point: GeoPoint(lat: 40.4168, lon: -3.6625),
            bearingDegrees: 0.0,
            speedKmh: 97,
            limitKmh: 90,
            limitKind: .SPECIFIC,
            roadName: "M-30 Calzada Central (DEMO)",
            maneuverText: "Radar próximo en calzada central",
            maneuverDistanceMeters: 750
        ),
        DemoCorridorFrame(
            point: GeoPoint(lat: 40.4186, lon: -3.6625),
            bearingDegrees: 0.0,
            speedKmh: 92,
            limitKmh: 90,
            limitKind: .TEMPORARY,
            roadName: "M-30 Tramo Obras (DEMO)",
            maneuverText: "Mantenga el carril derecho",
            maneuverDistanceMeters: 520
        ),
        DemoCorridorFrame(
            point: GeoPoint(lat: 40.4200, lon: -3.6625),
            bearingDegrees: 0.0,
            speedKmh: 84,
            limitKmh: 90,
            limitKind: .VARIABLE,
            roadName: "M-30 Túnel / Pórtico (DEMO)",
            maneuverText: "Continúe 300 m hacia salida norte",
            maneuverDistanceMeters: 300,
            isTunnelSignalLost: true
        ),
        DemoCorridorFrame(
            point: GeoPoint(lat: 40.4222, lon: -3.6625),
            bearingDegrees: 0.0,
            speedKmh: 54,
            limitKmh: 50,
            limitKind: .GENERAL,
            roadName: "Enlace Urbano Norte (DEMO)",
            maneuverText: "En 350 m STOP obligatorio",
            maneuverDistanceMeters: 350
        ),
        DemoCorridorFrame(
            point: GeoPoint(lat: 40.4265, lon: -3.6625),
            bearingDegrees: 0.0,
            speedKmh: 28,
            limitKmh: nil,
            limitKind: .UNKNOWN,
            roadName: "Tramo Sin Límite Etiquetado (DEMO)",
            maneuverText: "Semáforo a 280 m",
            maneuverDistanceMeters: 280
        )
    ]

    private static let demoReferenceCatalog: [RoadElement] = [
        RoadElement(
            id: "demo-radar-m30-tronco",
            category: .SPEED_LIMIT,
            enforcementCategory: .RADAR,
            position: GeoPoint(lat: 40.4208, lon: -3.6625),
            bearingDegrees: 0.0,
            bidirectional: false,
            roadName: "M-30 Calzada Central (DEMO)",
            speedLimitKmh: 90,
            speedLimitKind: .SPECIFIC,
            source: .OFFICIAL,
            sourceLabel: "DEMO · DGT NAP Referencia",
            verificationState: .CONFIRMED,
            confidenceScore: 0.98,
            updatedAtIso: "2026-12-11T10:00:00Z"
        ),
        RoadElement(
            id: "demo-radar-m30-opuesto",
            category: .SPEED_LIMIT,
            enforcementCategory: .RADAR,
            position: GeoPoint(lat: 40.4215, lon: -3.6627),
            bearingDegrees: 180.0,
            bidirectional: false,
            roadName: "M-30 Sentido Contrario (DEMO)",
            speedLimitKmh: 90,
            speedLimitKind: .SPECIFIC,
            source: .OFFICIAL,
            sourceLabel: "DEMO · DGT NAP Referencia",
            verificationState: .CONFIRMED,
            confidenceScore: 0.98,
            updatedAtIso: "2026-12-11T10:00:00Z"
        ),
        RoadElement(
            id: "demo-camara-cinturon",
            category: .OTHER,
            enforcementCategory: .CAMERA,
            position: GeoPoint(lat: 40.4235, lon: -3.6625),
            bearingDegrees: 0.0,
            bidirectional: false,
            roadName: "M-30 Pórtico Vigilancia (DEMO)",
            speedLimitKmh: nil,
            speedLimitKind: .UNKNOWN,
            source: .OFFICIAL,
            sourceLabel: "DEMO · Cámara DGT (NO es radar)",
            verificationState: .CONFIRMED,
            confidenceScore: 0.97,
            updatedAtIso: "2026-12-11T10:00:00Z"
        ),
        RoadElement(
            id: "demo-stop-incorporacion",
            category: .STOP,
            enforcementCategory: nil,
            position: GeoPoint(lat: 40.4255, lon: -3.6625),
            bearingDegrees: 0.0,
            bidirectional: false,
            roadName: "Enlace Urbano Norte (DEMO)",
            speedLimitKmh: 40,
            speedLimitKind: .GENERAL,
            source: .OPEN_MAP,
            sourceLabel: "DEMO · OSM ES",
            verificationState: .CONFIRMED,
            confidenceScore: 0.92,
            updatedAtIso: "2026-12-11T10:00:00Z"
        ),
        RoadElement(
            id: "demo-semaforo-urbano",
            category: .TRAFFIC_LIGHT,
            enforcementCategory: nil,
            position: GeoPoint(lat: 40.4290, lon: -3.6625),
            bearingDegrees: 0.0,
            bidirectional: false,
            roadName: "Glorieta Acceso (DEMO)",
            speedLimitKmh: nil,
            speedLimitKind: .UNKNOWN,
            source: .OPEN_MAP,
            sourceLabel: "DEMO · OSM ES",
            verificationState: .CONFIRMED,
            confidenceScore: 0.90,
            updatedAtIso: "2026-12-11T10:00:00Z"
        )
    ]
}
