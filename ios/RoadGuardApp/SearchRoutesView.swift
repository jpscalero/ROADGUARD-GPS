import SwiftUI
import RoadGuardCore

/// Pantalla de búsqueda de destinos, comparador de hasta 3 rutas, evaluación ZBE
/// según distintivo ambiental DGT y bloqueo de edición en conducción (`> 10 km/h`).
public struct SearchRoutesView: View {

    @ObservedObject public var viewModel: AppViewModel

    public init(viewModel: AppViewModel) {
        self.viewModel = viewModel
    }

    public var body: some View {
        let palette = viewModel.palette
        let locked = viewModel.isDrivingLocked

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(String(localized: "routes_title"))
                    .font(.title2.bold())
                    .foregroundStyle(palette.textPrimary)

                if locked {
                    DrivingLockBannerView(palette: palette) {
                        viewModel.selectedTab = .navigation
                    }
                }

                // Buscador bloqueado en marcha (> 10 km/h)
                VStack(alignment: .leading, spacing: 10) {
                    TextField(
                        "Destino, dirección o punto kilométrico",
                        text: $viewModel.searchQuery
                    )
                    .textFieldStyle(.roundedBorder)
                    .disabled(locked)

                    HStack(spacing: 10) {
                        Button {
                            viewModel.searchRoutes(for: viewModel.searchQuery)
                        } label: {
                            Label("Calcular alternativas", systemImage: "magnifyingglass")
                                .font(.headline)
                                .frame(maxWidth: .infinity, minHeight: 52)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(palette.brandAccent)
                        .foregroundStyle(palette.textOnAccent)
                        .disabled(locked)

                        if viewModel.selectedRouteId != nil {
                            Button {
                                viewModel.clearActiveRoute()
                            } label: {
                                Text("Finalizar ruta")
                                    .font(.headline)
                                    .frame(minHeight: 52)
                            }
                            .buttonStyle(.bordered)
                            .tint(palette.dangerText)
                        }
                    }
                }
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.border, lineWidth: 1))

                // Distintivo ambiental DGT para evaluación ZBE
                VStack(alignment: .leading, spacing: 8) {
                    Text("Distintivo ambiental DGT (evaluación ZBE)")
                        .font(.headline)
                        .foregroundStyle(palette.textPrimary)

                    Picker("Distintivo DGT", selection: $viewModel.environmentalBadge) {
                        ForEach(EnvironmentalBadge.allCases) { badge in
                            Text(badge.rawValue).tag(badge)
                        }
                    }
                    .pickerStyle(.segmented)
                    .disabled(locked)
                    .onChange(of: viewModel.environmentalBadge) { _ in
                        viewModel.searchRoutes(for: viewModel.searchQuery)
                    }
                }
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.border, lineWidth: 1))

                // Alternativas comparativas
                ForEach(viewModel.routeAlternatives) { route in
                    let isSelected = viewModel.selectedRouteId == route.id
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(route.titleEs)
                                .font(.headline)
                                .foregroundStyle(palette.textPrimary)
                            Spacer()
                            if route.isEstimated {
                                Text("Estimada")
                                    .font(.caption.bold())
                                    .foregroundStyle(palette.pending)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(Capsule().fill(palette.pendingBg))
                            }
                        }

                        Text(route.summaryEs)
                            .font(.subheadline)
                            .foregroundStyle(palette.textSecondary)

                        HStack(spacing: 14) {
                            Label(formatDistanceEs(Double(route.distanceMeters)), systemImage: "road.lanes")
                            Label("\(route.durationMinutes) min", systemImage: "clock")
                            Label(route.hasTolls ? "Con peaje" : "Sin peaje", systemImage: "eurosign.circle")
                        }
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(palette.brandAccent)

                        Text(route.zbeComplianceNoteEs)
                            .font(.caption)
                            .foregroundStyle(palette.confirmed)

                        Text(route.predictSummaryEs)
                            .font(.caption)
                            .foregroundStyle(palette.inferred)

                        Button {
                            viewModel.activateRoute(route)
                        } label: {
                            Text(isSelected ? "Ruta activa en navegación" : "Activar esta ruta")
                                .font(.headline)
                                .frame(maxWidth: .infinity, minHeight: 52)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(isSelected ? palette.confirmed : palette.brandAccent)
                        .foregroundStyle(palette.textOnAccent)
                        .disabled(locked)
                    }
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
                    .overlay(
                        RoundedRectangle(cornerRadius: 16)
                            .stroke(isSelected ? palette.brandAccent : palette.border, lineWidth: isSelected ? 2 : 1)
                    )
                }

                LegalPrimacyBannerView(palette: palette)
            }
            .padding(16)
        }
        .background(palette.canvas.ignoresSafeArea())
    }
}

public struct DrivingLockBannerView: View {
    public let palette: RoadGuardPalette
    public let onReturnToNavigation: () -> Void

    public init(palette: RoadGuardPalette, onReturnToNavigation: @escaping () -> Void) {
        self.palette = palette
        self.onReturnToNavigation = onReturnToNavigation
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(String(localized: "driving_lock_notice"))
                .font(.headline)
                .foregroundStyle(palette.dangerText)
            Text("Por seguridad vial y cumplimiento normativo, detén el vehículo por debajo de 10 km/h para editar rutas o ajustes.")
                .font(.subheadline)
                .foregroundStyle(palette.textPrimary)
            Button(action: onReturnToNavigation) {
                Text(String(localized: "driving_lock_action_return"))
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 52)
            }
            .buttonStyle(.borderedProminent)
            .tint(palette.brandAccent)
            .foregroundStyle(palette.textOnAccent)
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 16).fill(palette.dangerBg))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.dangerText, lineWidth: 2))
    }
}
