import SwiftUI
import RoadGuardCore
#if canImport(MapLibre)
import MapLibre
#endif
#if canImport(MapKit)
import MapKit
#endif

/// Vista de mapa nativa sobre `MapLibre Native iOS` (`UIViewRepresentable`) con estilo
/// oscuro «Noche Asfalto» / claro «Día Solar», atribución obligatoria OpenStreetMap
/// y botón táctil de recentrado accesible (`>= 56 pt`).
public struct MapLibreMapView: View {

    public let darkMode: Bool
    public let isOnline: Bool
    public let targetPoint: GeoPoint
    public let bearingDegrees: Double?
    public let routePolyline: [GeoPoint]
    public let onRecenterTapped: () -> Void

    public init(
        darkMode: Bool,
        isOnline: Bool,
        targetPoint: GeoPoint,
        bearingDegrees: Double? = nil,
        routePolyline: [GeoPoint] = [],
        onRecenterTapped: @escaping () -> Void = {}
    ) {
        self.darkMode = darkMode
        self.isOnline = isOnline
        self.targetPoint = targetPoint
        self.bearingDegrees = bearingDegrees
        self.routePolyline = routePolyline
        self.onRecenterTapped = onRecenterTapped
    }

    public var body: some View {
        ZStack {
            MapLibreRepresentableBridge(
                darkMode: darkMode,
                isOnline: isOnline,
                targetPoint: targetPoint,
                bearingDegrees: bearingDegrees,
                routePolyline: routePolyline
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

            VStack {
                Spacer()
                HStack(alignment: .bottom) {
                    // Atribución obligatoria ODbL OpenStreetMap siempre visible
                    Text("© OpenStreetMap contributors")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(darkMode ? Color(hex: 0xB4C2D6) : Color(hex: 0x334155))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(
                            RoundedRectangle(cornerRadius: 8, style: .continuous)
                                .fill((darkMode ? Color(hex: 0x131922) : Color.white).opacity(0.92))
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 8, style: .continuous)
                                .stroke(darkMode ? Color(hex: 0x334155) : Color(hex: 0xCBD5E1), lineWidth: 1)
                        )

                    Spacer()

                    // Botón de recentrado >= 56x56 pt según ergonomía en conducción
                    Button(action: onRecenterTapped) {
                        Image(systemName: "location.fill")
                            .font(.title3.weight(.semibold))
                            .foregroundStyle(darkMode ? Color(hex: 0x22D3EE) : Color(hex: 0x0369A1))
                            .frame(width: 56, height: 56)
                            .background(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .fill(darkMode ? Color(hex: 0x131922) : Color.white)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .stroke(darkMode ? Color(hex: 0x22D3EE) : Color(hex: 0x0369A1), lineWidth: 1.5)
                            )
                    }
                    .accessibilityLabel(Text(String(localized: "map_recenter")))
                }
                .padding(10)
            }
        }
    }
}

#if canImport(MapLibre) && canImport(UIKit)
private struct MapLibreRepresentableBridge: UIViewRepresentable {
    let darkMode: Bool
    let isOnline: Bool
    let targetPoint: GeoPoint
    let bearingDegrees: Double?
    let routePolyline: [GeoPoint]

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> MLNMapView {
        let mapView = MLNMapView(frame: .zero, styleURL: resolveStyleURL())
        mapView.delegate = context.coordinator
        mapView.showsUserLocation = true
        mapView.compassView.isHidden = false
        mapView.attributionButton.isHidden = true
        mapView.logoView.isHidden = true
        mapView.setCenter(
            CLLocationCoordinate2D(latitude: targetPoint.lat, longitude: targetPoint.lon),
            zoomLevel: 15.0,
            animated: false
        )
        context.coordinator.lastStyleKey = "\(darkMode)_\(isOnline)"
        return mapView
    }

    func updateUIView(_ uiView: MLNMapView, context: Context) {
        let styleKey = "\(darkMode)_\(isOnline)"
        if context.coordinator.lastStyleKey != styleKey {
            context.coordinator.lastStyleKey = styleKey
            uiView.styleURL = resolveStyleURL()
        }

        let camera = MLNMapCamera(
            lookingAtCenter: CLLocationCoordinate2D(latitude: targetPoint.lat, longitude: targetPoint.lon),
            altitude: 650,
            pitch: bearingDegrees != nil ? 35 : 0,
            heading: bearingDegrees ?? 0
        )
        uiView.setCamera(camera, withDuration: 0.45, animationTimingFunction: nil)
        context.coordinator.updateRouteOverlay(on: uiView, polyline: routePolyline, darkMode: darkMode)
    }

    private func resolveStyleURL() -> URL? {
        if isOnline && !darkMode {
            return URL(string: "https://tiles.openfreemap.org/styles/liberty")
        }
        return Self.writeTemporaryStyleFile(darkMode: darkMode, isOnline: isOnline)
    }

    private static func writeTemporaryStyleFile(darkMode: Bool, isOnline: Bool) -> URL? {
        let bgHex = darkMode ? "#0B0F14" : "#F4F6F9"
        let json: String
        if isOnline && darkMode {
            json = """
            {
              "version": 8,
              "name": "roadguard-osm-night",
              "sources": {
                "osm-tiles": {
                  "type": "raster",
                  "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
                  "tileSize": 256,
                  "attribution": "© OpenStreetMap contributors"
                }
              },
              "layers": [
                {
                  "id": "dark-canvas",
                  "type": "background",
                  "paint": { "background-color": "\(bgHex)" }
                },
                {
                  "id": "osm-night-layer",
                  "type": "raster",
                  "source": "osm-tiles",
                  "paint": {
                    "raster-opacity": 0.44,
                    "raster-saturation": -0.65,
                    "raster-brightness-max": 0.65,
                    "raster-contrast": 0.20
                  }
                }
              ]
            }
            """
        } else {
            json = """
            {
              "version": 8,
              "name": "roadguard-offline-base",
              "sources": {},
              "layers": [
                {
                  "id": "roadguard-background",
                  "type": "background",
                  "paint": { "background-color": "\(bgHex)" }
                }
              ]
            }
            """
        }
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("roadguard_style_\(darkMode ? "dark" : "light")_\(isOnline ? "on" : "off").json")
        try? json.data(using: .utf8)?.write(to: url, options: .atomic)
        return url
    }

    final class Coordinator: NSObject, MLNMapViewDelegate {
        var lastStyleKey: String?
        private var currentRouteCoordinatesCount: Int = 0

        func mapViewDidFailLoadingMap(_ mapView: MLNMapView, withError error: Error) {
            mapView.styleURL = MapLibreRepresentableBridge.writeTemporaryStyleFile(darkMode: true, isOnline: false)
        }

        func updateRouteOverlay(on mapView: MLNMapView, polyline: [GeoPoint], darkMode: Bool) {
            guard let style = mapView.style else { return }
            let sourceId = "roadguard-route-source"
            let layerId = "roadguard-route-layer"

            if polyline.count < 2 {
                if currentRouteCoordinatesCount > 0 {
                    if let existingLayer = style.layer(withIdentifier: layerId) {
                        style.removeLayer(existingLayer)
                    }
                    if let existingSource = style.source(withIdentifier: sourceId) {
                        style.removeSource(existingSource)
                    }
                    currentRouteCoordinatesCount = 0
                }
                return
            }

            var coords = polyline.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) }
            let feature = MLNPolylineFeature(coordinates: &coords, count: UInt(coords.count))
            if let source = style.source(withIdentifier: sourceId) as? MLNShapeSource {
                source.shape = feature
            } else {
                let source = MLNShapeSource(identifier: sourceId, shape: feature, options: nil)
                style.addSource(source)
                let layer = MLNLineStyleLayer(identifier: layerId, source: source)
                layer.lineColor = NSExpression(forConstantValue: darkMode ? UIColor(red: 0.13, green: 0.83, blue: 0.93, alpha: 1.0) : UIColor(red: 0.01, green: 0.41, blue: 0.63, alpha: 1.0))
                layer.lineWidth = NSExpression(forConstantValue: 5.5)
                layer.lineCap = NSExpression(forConstantValue: "round")
                layer.lineJoin = NSExpression(forConstantValue: "round")
                style.addLayer(layer)
            }
            currentRouteCoordinatesCount = polyline.count
        }
    }
}
#elseif canImport(MapKit) && canImport(UIKit)
private struct MapLibreRepresentableBridge: UIViewRepresentable {
    let darkMode: Bool
    let isOnline: Bool
    let targetPoint: GeoPoint
    let bearingDegrees: Double?
    let routePolyline: [GeoPoint]

    func makeUIView(context: Context) -> MKMapView {
        let mapView = MKMapView(frame: .zero)
        mapView.showsUserLocation = true
        mapView.showsCompass = true
        mapView.overrideUserInterfaceStyle = darkMode ? .dark : .light
        return mapView
    }

    func updateUIView(_ uiView: MKMapView, context: Context) {
        uiView.overrideUserInterfaceStyle = darkMode ? .dark : .light
        let center = CLLocationCoordinate2D(latitude: targetPoint.lat, longitude: targetPoint.lon)
        let camera = MKMapCamera(
            lookingAtCenter: center,
            fromDistance: 650,
            pitch: bearingDegrees != nil ? 35 : 0,
            heading: bearingDegrees ?? 0
        )
        uiView.setCamera(camera, animated: true)
    }
}
#else
private struct MapLibreRepresentableBridge: View {
    let darkMode: Bool
    let isOnline: Bool
    let targetPoint: GeoPoint
    let bearingDegrees: Double?
    let routePolyline: [GeoPoint]

    var body: some View {
        ZStack {
            (darkMode ? Color(hex: 0x0B0F14) : Color(hex: 0xF4F6F9))
            VStack(spacing: 8) {
                Image(systemName: "map.fill")
                    .font(.largeTitle)
                    .foregroundStyle(darkMode ? Color(hex: 0x22D3EE) : Color(hex: 0x0369A1))
                Text(String(format: "%.4f, %.4f", targetPoint.lat, targetPoint.lon))
                    .font(.footnote.monospacedDigit())
                    .foregroundStyle(darkMode ? Color(hex: 0xB4C2D6) : Color(hex: 0x334155))
            }
        }
    }
}
#endif
