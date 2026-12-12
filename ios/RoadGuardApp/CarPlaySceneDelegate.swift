import Foundation
import Combine
import RoadGuardCore
#if canImport(CarPlay)
import CarPlay
import MapKit
import UIKit

/// Delegado oficial de escena Apple CarPlay para ROADGUARD GPS (Fase 6).
///
/// Cumple estrictamente las restricciones de CarPlay Navigation Apps:
/// - Emplea únicamente plantillas certificadas (`CPMapTemplate`, `CPNavigationSession`,
///   `CPManeuver`, `CPNavigationAlert`).
/// - Prohibida la entrada de texto en marcha o la proyección de cámara/vídeo de ROAD AI.
/// - Sincronizado en tiempo real con `AppViewModel.shared` (RF-037).
@MainActor
public final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {

    private var interfaceController: CPInterfaceController?
    private var mapTemplate: CPMapTemplate?
    private var navigationSession: CPNavigationSession?
    private var carPlayWindow: CPWindow?
    private var cancellables: Set<AnyCancellable> = []
    private var lastDisplayedAlertId: String?

    public func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didConnect interfaceController: CPInterfaceController,
        to window: CPWindow
    ) {
        self.interfaceController = interfaceController
        self.carPlayWindow = window

        let mapTemplate = buildMapTemplate()
        self.mapTemplate = mapTemplate
        interfaceController.setRootTemplate(mapTemplate, animated: true, completion: nil)

        bindToSharedViewModel()
    }

    public func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didDisconnectInterfaceController interfaceController: CPInterfaceController,
        from window: CPWindow
    ) {
        cancellables.removeAll()
        navigationSession?.finishTrip()
        navigationSession = nil
        mapTemplate = nil
        carPlayWindow = nil
        self.interfaceController = nil
    }

    private func buildMapTemplate() -> CPMapTemplate {
        let template = CPMapTemplate()
        template.mapDelegate = self
        template.automaticallyHidesNavigationBar = false
        template.hidesButtonsWithNavigationBar = false

        let voiceTitle = AppViewModel.shared.preferences.voiceEnabled ? "Silenciar" : "Voz"
        let voiceButton = CPBarButton(title: voiceTitle) { _ in
            Task { @MainActor in
                AppViewModel.shared.updatePreferences { $0.voiceEnabled.toggle() }
            }
        }

        let recenterButton = CPBarButton(title: "Centrar") { _ in
            Task { @MainActor in
                AppViewModel.shared.recenterMap()
            }
        }

        let demoButton = CPBarButton(title: AppViewModel.shared.isDemoSimulationActive ? "Parar DEMO" : "DEMO") { _ in
            Task { @MainActor in
                let nextState = !AppViewModel.shared.isDemoSimulationActive
                AppViewModel.shared.toggleDemoSimulation(nextState)
            }
        }

        template.leadingNavigationBarButtons = [voiceButton, demoButton]
        template.trailingNavigationBarButtons = [recenterButton]
        return template
    }

    private func bindToSharedViewModel() {
        let vm = AppViewModel.shared

        vm.$activeAlerts
            .combineLatest(vm.$nextManeuverText, vm.$nextManeuverDistanceMeters, vm.$remainingDistanceMeters)
            .receive(on: RunLoop.main)
            .sink { [weak self] alerts, maneuverText, maneuverDist, remainingDist in
                self?.syncNavigationSession(
                    maneuverText: maneuverText,
                    maneuverDistMeters: maneuverDist,
                    remainingDistMeters: remainingDist,
                    etaMinutes: vm.etaMinutes,
                    hasActiveRoute: !vm.routePolyline.isEmpty || vm.isDemoSimulationActive,
                    topAlert: alerts.first
                )
            }
            .store(in: &cancellables)
    }

    private func syncNavigationSession(
        maneuverText: String,
        maneuverDistMeters: Int?,
        remainingDistMeters: Int?,
        etaMinutes: Int?,
        hasActiveRoute: Bool,
        topAlert: ActiveAlert?
    ) {
        guard let mapTemplate else { return }

        if hasActiveRoute && navigationSession == nil {
            let destination = MKMapItemCompat.makeDestinationItem(
                title: AppViewModel.shared.selectedDestinationTitle ?? "Ruta activa ROADGUARD",
                point: AppViewModel.shared.routePolyline.last ?? AppViewModel.shared.currentPosition
            )
            let trip = CPTrip(
                origin: MKMapItemCompat.makeOriginItem(point: AppViewModel.shared.currentPosition),
                destination: destination,
                routeChoices: [
                    CPRouteChoice(
                        summaryVariants: ["Ruta ROADGUARD GPS"],
                        additionalInformationVariants: ["Prevalece la señal física (art. 18 RGC)"],
                        selectionSummaryVariants: ["Activa"]
                    )
                ]
            )
            navigationSession = mapTemplate.startNavigationSession(for: trip)
        } else if !hasActiveRoute, let session = navigationSession {
            session.finishTrip()
            navigationSession = nil
            lastDisplayedAlertId = nil
        }

        if let session = navigationSession {
            let maneuver = CPManeuver()
            maneuver.instructionVariants = [maneuverText]
            let stepDist = Measurement(value: Double(maneuverDistMeters ?? 0), unit: UnitLength.meters)
            maneuver.initialTravelEstimates = CPTravelEstimates(
                distanceRemaining: stepDist,
                timeRemaining: TimeInterval((etaMinutes ?? 1) * 60)
            )
            session.upcomingManeuvers = [maneuver]

            let totalDist = Measurement(value: Double(remainingDistMeters ?? 0), unit: UnitLength.meters)
            let tripEstimates = CPTravelEstimates(
                distanceRemaining: totalDist,
                timeRemaining: TimeInterval((etaMinutes ?? 1) * 60)
            )
            mapTemplate.update(tripEstimates, for: session.trip)
        }

        if let alert = topAlert, alert.id != lastDisplayedAlertId {
            lastDisplayedAlertId = alert.id
            presentCarPlayNavigationAlert(alert, on: mapTemplate)
        }
    }

    private func presentCarPlayNavigationAlert(_ alert: ActiveAlert, on mapTemplate: CPMapTemplate) {
        let title = buildConciseCarPlayTitle(alert)
        let subtitle = "\(formatDistanceEs(alert.distanceMeters)) · \(alert.element.sourceLabel)"
        let dismissAction = CPAlertAction(title: "Entendido", style: .default) { _ in }
        let navAlert = CPNavigationAlert(
            titleVariants: [title],
            subtitleVariants: [subtitle],
            image: UIImage(systemName: symbolNameForCarPlay(alert.element)),
            primaryAction: dismissAction,
            secondaryAction: nil,
            duration: 6.0
        )
        mapTemplate.present(navigationAlert: navAlert, animated: true)
    }

    private func buildConciseCarPlayTitle(_ alert: ActiveAlert) -> String {
        if AppViewModel.shared.geoCountry == .FR && alert.element.enforcementCategory == .RADAR {
            return "Zona de peligro"
        }
        switch alert.element.enforcementCategory {
        case .RADAR:
            return alert.element.speedLimitKmh.map { "Radar · Límite \($0) km/h" } ?? "Radar próximo"
        case .CAMERA:
            return "Cámara tráfico (NO radar)"
        case .CONTROL:
            return "Control / ZBE"
        case .none:
            return alert.messageEs
        }
    }

    private func symbolNameForCarPlay(_ element: RoadElement) -> String {
        switch element.enforcementCategory {
        case .RADAR: return "camera.metering.center.weighted"
        case .CAMERA: return "video.fill"
        case .CONTROL: return "shield.fill"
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
}

extension CarPlaySceneDelegate: CPMapTemplateDelegate {
    public func mapTemplate(_ mapTemplate: CPMapTemplate, panWith direction: CPMapTemplate.PanDirection) {
        // El desplazamiento en CarPlay respeta la plantilla nativa sin animaciones distractivas
    }
}

private enum MKMapItemCompat {
    static func makeOriginItem(point: GeoPoint) -> MKMapItem {
        let placemark = MKPlacemark(coordinate: CLLocationCoordinate2D(latitude: point.lat, longitude: point.lon))
        let item = MKMapItem(placemark: placemark)
        item.name = "Posición actual"
        return item
    }

    static func makeDestinationItem(title: String, point: GeoPoint) -> MKMapItem {
        let placemark = MKPlacemark(coordinate: CLLocationCoordinate2D(latitude: point.lat, longitude: point.lon))
        let item = MKMapItem(placemark: placemark)
        item.name = title
        return item
    }
}
#endif
