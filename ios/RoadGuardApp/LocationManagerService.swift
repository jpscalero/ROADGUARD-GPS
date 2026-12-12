import Foundation
import Combine
import RoadGuardCore
#if canImport(CoreLocation)
import CoreLocation
#endif

/// Servicio de localización GNSS en iOS con soporte en segundo plano y recuperación
/// automática ante pérdida de señal en túneles (p. ej. M-30 Calle 30).
@MainActor
public final class LocationManagerService: NSObject, ObservableObject {

    @Published public private(set) var currentPoint: GeoPoint?
    @Published public private(set) var currentSpeedKmh: Int = 0
    @Published public private(set) var currentBearingDegrees: Double?
    @Published public private(set) var gpsAccuracyMeters: Double?
    @Published public private(set) var isGpsSignalLost: Bool = false
    @Published public private(set) var isTrackingActive: Bool = false
    @Published public private(set) var hasLocationPermission: Bool = false
    @Published public private(set) var authorizationDescriptionEs: String = "Permiso pendiente"

    private var lastValidFixDate: Date?
    private var lastValidBearingDegrees: Double?
    private var watchdogTimer: Timer?

    private static let maxPlausibleSpeedKmh = 240
    private static let maxAcceptableAccuracyMeters = 75.0
    private static let minSpeedForBearingKmh = 8
    private static let tunnelLossTimeoutSeconds: TimeInterval = 8.0

    #if canImport(CoreLocation)
    private let manager = CLLocationManager()
    #endif

    public override init() {
        super.init()
        #if canImport(CoreLocation)
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.activityType = .automotiveNavigation
        manager.distanceFilter = kCLDistanceFilterNone
        manager.pausesLocationUpdatesAutomatically = false
        updateAuthorizationState(manager.authorizationStatus)
        #endif
    }

    public func requestPermissions(alwaysForCarPlay: Bool = true) {
        #if canImport(CoreLocation)
        if alwaysForCarPlay {
            manager.requestAlwaysAuthorization()
        } else {
            manager.requestWhenInUseAuthorization()
        }
        #endif
    }

    public func startTracking(enableBackground: Bool = true) {
        #if canImport(CoreLocation)
        let status = manager.authorizationStatus
        guard status == .authorizedAlways || status == .authorizedWhenInUse else {
            requestPermissions(alwaysForCarPlay: enableBackground)
            return
        }
        if enableBackground && hasBackgroundLocationCapability() {
            manager.allowsBackgroundLocationUpdates = true
            manager.showsBackgroundLocationIndicator = true
        }
        manager.startUpdatingLocation()
        manager.startUpdatingHeading()
        isTrackingActive = true
        lastValidFixDate = Date()
        startTunnelWatchdog()
        #endif
    }

    public func stopTracking() {
        #if canImport(CoreLocation)
        manager.stopUpdatingLocation()
        manager.stopUpdatingHeading()
        manager.allowsBackgroundLocationUpdates = false
        #endif
        watchdogTimer?.invalidate()
        watchdogTimer = nil
        isTrackingActive = false
        isGpsSignalLost = false
    }

    /// Método de recuperación activa tras pérdida prolongada en túnel.
    public func attemptTunnelRecovery() {
        #if canImport(CoreLocation)
        guard isTrackingActive else { return }
        manager.stopUpdatingLocation()
        manager.startUpdatingLocation()
        #endif
    }

    private func startTunnelWatchdog() {
        watchdogTimer?.invalidate()
        watchdogTimer = Timer.scheduledTimer(withTimeInterval: 2.0, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.evaluateWatchdogTick()
            }
        }
    }

    private func evaluateWatchdogTick() {
        guard isTrackingActive, let lastFix = lastValidFixDate else { return }
        let elapsed = Date().timeIntervalSince(lastFix)
        if elapsed > Self.tunnelLossTimeoutSeconds {
            if !isGpsSignalLost {
                isGpsSignalLost = true
            }
            if elapsed > Self.tunnelLossTimeoutSeconds * 2.0 {
                attemptTunnelRecovery()
            }
        }
    }

    private func hasBackgroundLocationCapability() -> Bool {
        let modes = Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []
        return modes.contains("location")
    }

    #if canImport(CoreLocation)
    private func updateAuthorizationState(_ status: CLAuthorizationStatus) {
        switch status {
        case .authorizedAlways:
            hasLocationPermission = true
            authorizationDescriptionEs = "Ubicación siempre autorizada (segundo plano y CarPlay)"
        case .authorizedWhenInUse:
            hasLocationPermission = true
            authorizationDescriptionEs = "Ubicación autorizada en uso"
        case .denied, .restricted:
            hasLocationPermission = false
            authorizationDescriptionEs = "Permiso de ubicación denegado"
        case .notDetermined:
            hasLocationPermission = false
            authorizationDescriptionEs = "Pendiente de autorización"
        @unknown default:
            hasLocationPermission = false
            authorizationDescriptionEs = "Estado de permiso desconocido"
        }
    }

    private func processLocation(_ location: CLLocation) {
        guard location.horizontalAccuracy >= 0 else { return }
        if location.horizontalAccuracy > Self.maxAcceptableAccuracyMeters {
            isGpsSignalLost = true
            return
        }

        let speedKmh: Int
        if location.speed >= 0 {
            speedKmh = max(0, Int((location.speed * 3.6).rounded()))
        } else {
            speedKmh = 0
        }

        // Descartar saltos físicos imposibles por multipath
        guard speedKmh <= Self.maxPlausibleSpeedKmh else { return }

        if location.course >= 0 && speedKmh >= Self.minSpeedForBearingKmh {
            lastValidBearingDegrees = location.course
            currentBearingDegrees = location.course
        } else {
            currentBearingDegrees = lastValidBearingDegrees
        }

        currentPoint = GeoPoint(
            lat: location.coordinate.latitude,
            lon: location.coordinate.longitude,
            altitudeMeters: location.verticalAccuracy >= 0 ? location.altitude : nil
        )
        currentSpeedKmh = speedKmh
        gpsAccuracyMeters = location.horizontalAccuracy
        isGpsSignalLost = false
        lastValidFixDate = Date()
    }
    #endif
}

#if canImport(CoreLocation)
extension LocationManagerService: CLLocationManagerDelegate {
    nonisolated public func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor [weak self] in
            self?.updateAuthorizationState(status)
        }
    }

    nonisolated public func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let latest = locations.last else { return }
        Task { @MainActor [weak self] in
            self?.processLocation(latest)
        }
    }

    nonisolated public func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor [weak self] in
            self?.isGpsSignalLost = true
        }
    }
}
#endif
