import SwiftUI
import RoadGuardCore

@main
public struct RoadGuardApp: App {

    @StateObject private var viewModel = AppViewModel.shared

    public init() {}

    public var body: some Scene {
        WindowGroup {
            MainTabRootView(viewModel: viewModel)
                .preferredColorScheme(viewModel.preferences.darkModePreferred ? .dark : .light)
                .environment(\.locale, Locale(identifier: viewModel.selectedLanguage.rawValue))
        }
    }
}

private struct MainTabRootView: View {
    @ObservedObject var viewModel: AppViewModel

    var body: some View {
        let palette = viewModel.palette

        TabView(selection: $viewModel.selectedTab) {
            HomeOverviewScreen(viewModel: viewModel)
                .tabItem {
                    Label(String(localized: "nav_home"), systemImage: "house.fill")
                }
                .tag(AppTab.home)

            NavigationView(viewModel: viewModel)
                .tabItem {
                    Label(String(localized: "nav_navigation"), systemImage: "location.north.fill")
                }
                .tag(AppTab.navigation)

            SearchRoutesView(viewModel: viewModel)
                .tabItem {
                    Label(String(localized: "nav_routes"), systemImage: "point.topleft.down.curvedto.point.bottomright.up")
                }
                .tag(AppTab.searchRoutes)

            SettingsView(viewModel: viewModel)
                .tabItem {
                    Label(String(localized: "nav_settings"), systemImage: "slider.horizontal.3")
                }
                .tag(AppTab.settings)

            PrivacyView(viewModel: viewModel)
                .tabItem {
                    Label(String(localized: "nav_privacy"), systemImage: "hand.raised.fill")
                }
                .tag(AppTab.privacy)
        }
        .tint(palette.brandAccent)
        .background(palette.canvas.ignoresSafeArea())
    }
}

private struct HomeOverviewScreen: View {
    @ObservedObject var viewModel: AppViewModel

    var body: some View {
        let palette = viewModel.palette
        let locked = viewModel.isDrivingLocked

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if viewModel.isDemoSimulationActive {
                    DemoBadgeView(palette: palette)
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text(String(localized: "app_name"))
                        .font(.caption.weight(.bold))
                        .foregroundStyle(palette.brandAccent)
                    Text(String(localized: "home_headline"))
                        .font(.title.bold())
                        .foregroundStyle(palette.textPrimary)
                    Text(String(localized: "home_subtitle"))
                        .font(.subheadline)
                        .foregroundStyle(palette.textSecondary)
                }

                if !viewModel.locationService.hasLocationPermission {
                    VStack(alignment: .leading, spacing: 10) {
                        Label(String(localized: "location_permission_title"), systemImage: "location.circle.fill")
                            .font(.headline)
                            .foregroundStyle(palette.pending)
                        Text(String(localized: "location_permission_rationale"))
                            .font(.subheadline)
                            .foregroundStyle(palette.textSecondary)
                        Button {
                            viewModel.locationService.requestPermissions(alwaysForCarPlay: true)
                        } label: {
                            Text(String(localized: "location_permission_grant"))
                                .font(.headline)
                                .frame(maxWidth: .infinity, minHeight: 54)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(palette.pending)
                        .foregroundStyle(palette.textOnAccent)
                    }
                    .padding(16)
                    .background(RoundedRectangle(cornerRadius: 16).fill(palette.pendingBg))
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.pending, lineWidth: 1.5))
                }

                Button {
                    viewModel.selectedTab = .navigation
                } label: {
                    Label(String(localized: "home_start_navigation"), systemImage: "location.north.circle.fill")
                        .font(.title3.bold())
                        .frame(maxWidth: .infinity, minHeight: 64)
                }
                .buttonStyle(.borderedProminent)
                .tint(palette.brandAccent)
                .foregroundStyle(palette.textOnAccent)

                VStack(alignment: .leading, spacing: 8) {
                    Text("\(String(localized: "home_active_profile")): \(roadProfileTitleEs(viewModel.preferences.profile))")
                        .font(.headline)
                        .foregroundStyle(palette.textPrimary)
                    Text("País normativo: \(geoCountryTitleEs(viewModel.geoCountry)) · Margen: +\(viewModel.preferences.speedMarginKmh) km/h")
                        .font(.subheadline)
                        .foregroundStyle(palette.textSecondary)
                    Text(viewModel.isOnline ? String(localized: "home_connectivity_online") : String(localized: "home_connectivity_offline"))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(viewModel.isOnline ? palette.confirmed : palette.pending)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.border, lineWidth: 1))

                VStack(spacing: 10) {
                    Toggle(isOn: Binding(
                        get: { viewModel.isDemoSimulationActive },
                        set: { viewModel.toggleDemoSimulation($0) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(String(localized: "settings_demo_simulation"))
                                .foregroundStyle(palette.textPrimary)
                            Text("Corredor sintético M-30 para validar HUD, CarPlay y alertas")
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                    }
                    .disabled(locked)

                    Toggle(isOn: Binding(
                        get: { viewModel.continuousBackgroundOptIn },
                        set: { viewModel.toggleBackgroundTracking($0) }
                    )) {
                        Text(String(localized: "settings_background_tracking"))
                            .foregroundStyle(palette.textPrimary)
                    }
                    .disabled(locked)
                }
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.border, lineWidth: 1))

                if locked {
                    Text(String(localized: "driving_lock_notice"))
                        .font(.footnote.bold())
                        .foregroundStyle(palette.dangerText)
                }

                LegalPrimacyBannerView(palette: palette)
            }
            .padding(16)
        }
        .background(palette.canvas.ignoresSafeArea())
    }
}

public struct LegalPrimacyBannerView: View {
    public let palette: RoadGuardPalette

    public init(palette: RoadGuardPalette) {
        self.palette = palette
    }

    public var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.shield.fill")
                .foregroundStyle(palette.brandAccent)
            Text(String(localized: "legal_primacy_notice"))
                .font(.footnote.weight(.medium))
                .foregroundStyle(palette.textSecondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 12).fill(palette.surface1))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.border, lineWidth: 1))
    }
}

public struct DemoBadgeView: View {
    public let palette: RoadGuardPalette

    public init(palette: RoadGuardPalette) {
        self.palette = palette
    }

    public var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "flask.fill")
                .foregroundStyle(palette.pending)
            Text(String(localized: "demo_simulation_badge"))
                .font(.footnote.bold())
                .foregroundStyle(palette.pending)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 12).fill(palette.pendingBg))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.pending, lineWidth: 1.5))
    }
}

public func roadProfileTitleEs(_ profile: RoadProfile) -> String {
    switch profile {
    case .URBAN: return "Urbano"
    case .CONVENTIONAL: return "Convencional"
    case .DUAL_CARRIAGEWAY: return "Autovía"
    case .MOTORWAY: return "Autopista"
    case .NIGHT: return "Nocturno"
    case .CUSTOM: return "Personalizado"
    }
}

public func geoCountryTitleEs(_ country: GeoCountry) -> String {
    switch country {
    case .ES: return "España (DGT)"
    case .FR: return "Francia (zona peligro)"
    case .DE: return "Alemania (restricción radar)"
    case .CH: return "Suiza (radares desactivados)"
    }
}
