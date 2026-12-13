import SwiftUI
import RoadGuardCore

/// Pantalla de configuración de alertas, tema («Noche Asfalto» / «Día Solar»), márgenes,
/// distancias, idioma multilingüe, geo-cumplimiento y diagnóstico OBD-II solo lectura.
public struct SettingsView: View {

    @ObservedObject public var viewModel: AppViewModel
    @State private var showSubscriptionsSheet: Bool = false

    public init(viewModel: AppViewModel) {
        self.viewModel = viewModel
    }

    public var body: some View {
        let palette = viewModel.palette
        let locked = viewModel.isDrivingLocked
        let prefs = viewModel.preferences

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(String(localized: "settings_title"))
                    .font(.title2.bold())
                    .foregroundStyle(palette.textPrimary)

                if locked {
                    DrivingLockBannerView(palette: palette) {
                        viewModel.selectedTab = .navigation
                    }
                }

                // 1. Perfil de vía y tema
                SettingsSectionBox(title: String(localized: "settings_profiles_title"), palette: palette) {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 120), spacing: 8)], spacing: 8) {
                        ForEach(RoadProfile.allCases, id: \.rawValue) { profile in
                            let selected = prefs.profile == profile
                            Button {
                                viewModel.updatePreferences { applyProfileDefaults(&$0, profile: profile) }
                            } label: {
                                Text(roadProfileTitleEs(profile))
                                    .font(.subheadline.weight(.semibold))
                                    .frame(maxWidth: .infinity, minHeight: 44)
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(selected ? palette.brandAccent : palette.surface2)
                            .foregroundStyle(selected ? palette.textOnAccent : palette.textPrimary)
                            .disabled(locked)
                        }
                    }

                    Toggle(isOn: Binding(
                        get: { prefs.darkModePreferred },
                        set: { dark in viewModel.updatePreferences { $0.darkModePreferred = dark } }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(String(localized: "settings_theme_dark"))
                                .foregroundStyle(palette.textPrimary)
                            Text(prefs.darkModePreferred ? "Noche Asfalto activo" : "Día Solar alto contraste activo")
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                    }
                    .disabled(locked)
                }

                // 2. Márgenes permitidos (0 / 3 / 5 / 10 / 15 km/h)
                SettingsSectionBox(title: String(localized: "settings_margins_title"), palette: palette) {
                    Text("El disco R-301 muestra siempre el límite legal exacto; este margen regula el aviso de exceso.")
                        .font(.caption)
                        .foregroundStyle(palette.textSecondary)

                    HStack(spacing: 8) {
                        ForEach(SpeedLimitEvaluator.allowedMarginsKmh, id: \.self) { margin in
                            let selected = prefs.speedMarginKmh == margin
                            Button {
                                viewModel.updatePreferences {
                                    $0.speedMarginKmh = margin
                                    $0.profile = .CUSTOM
                                }
                            } label: {
                                Text("+\(margin)")
                                    .font(.subheadline.bold().monospacedDigit())
                                    .frame(maxWidth: .infinity, minHeight: 44)
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(selected ? palette.brandAccent : palette.surface2)
                            .foregroundStyle(selected ? palette.textOnAccent : palette.textPrimary)
                            .disabled(locked)
                        }
                    }
                }

                // 3. Distancia de anticipación (AUTO + 100..2000 m)
                SettingsSectionBox(title: String(localized: "settings_distance_title"), palette: palette) {
                    let autoMeters = Int(AlertFilterEngine.resolveAlertDistanceMeters(
                        configuredMeters: nil,
                        speedKmh: viewModel.currentSpeedKmh,
                        profile: prefs.profile
                    ))

                    Button {
                        viewModel.updatePreferences {
                            $0.distanceMeters = nil
                            $0.profile = .CUSTOM
                        }
                    } label: {
                        Text("Automático (~\(autoMeters) m)")
                            .font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 44)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(prefs.distanceMeters == nil ? palette.brandAccent : palette.surface2)
                    .foregroundStyle(prefs.distanceMeters == nil ? palette.textOnAccent : palette.textPrimary)
                    .disabled(locked)

                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 8)], spacing: 8) {
                        ForEach(AlertFilterEngine.allowedDistancesMeters, id: \.self) { dist in
                            let selected = prefs.distanceMeters == dist
                            Button {
                                viewModel.updatePreferences {
                                    $0.distanceMeters = dist
                                    $0.profile = .CUSTOM
                                }
                            } label: {
                                Text("\(dist) m")
                                    .font(.caption.bold().monospacedDigit())
                                    .frame(maxWidth: .infinity, minHeight: 40)
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(selected ? palette.brandAccent : palette.surface2)
                            .foregroundStyle(selected ? palette.textOnAccent : palette.textPrimary)
                            .disabled(locked)
                        }
                    }
                }

                // 4. Categorías de alerta
                SettingsSectionBox(title: String(localized: "settings_categories_title"), palette: palette) {
                    Toggle(String(localized: "settings_cat_radar"), isOn: Binding(
                        get: { prefs.enforcementAlertsEnabled },
                        set: { val in viewModel.updatePreferences { $0.enforcementAlertsEnabled = val; $0.profile = .CUSTOM } }
                    ))
                    .disabled(locked)

                    Toggle(String(localized: "settings_cat_camera"), isOn: Binding(
                        get: { prefs.cameraAlertsEnabled },
                        set: { val in viewModel.updatePreferences { $0.cameraAlertsEnabled = val; $0.profile = .CUSTOM } }
                    ))
                    .disabled(locked)

                    signToggle("STOP (R-2)", category: .STOP, locked: locked)
                    signToggle("Ceda el paso (R-1)", category: .GIVE_WAY, locked: locked)
                    signToggle("Pasos de peatones (S-13 / P-20)", category: .PEDESTRIAN_CROSSING, locked: locked)
                    signToggle("Semáforos (P-3)", category: .TRAFFIC_LIGHT, locked: locked)
                    signToggle("Cambios de límite (R-301)", category: .SPEED_LIMIT, locked: locked)
                    signToggle("Peligros viales (P-*)", category: .DANGER, locked: locked)
                }

                // 5. Idioma, Audio, País normativo y Diagnóstico OBD-II
                SettingsSectionBox(title: "Idioma, audio y cumplimiento fronterizo", palette: palette) {
                    Picker("Idioma de la aplicación", selection: $viewModel.selectedLanguage) {
                        ForEach(AppLanguage.allCases) { lang in
                            Text(lang.displayName).tag(lang)
                        }
                    }
                    .pickerStyle(.menu)
                    .disabled(locked)

                    Picker("Salida de audio", selection: Binding(
                        get: { viewModel.audioOutputMode },
                        set: { viewModel.setAudioOutputMode($0) }
                    )) {
                        Text("Auto / A2DP").tag(AudioOutputMode.AUTO_A2DP)
                        Text("Manos libres HFP").tag(AudioOutputMode.BLUETOOTH_HFP_SCO)
                        Text("Altavoz iPhone").tag(AudioOutputMode.PHONE_SPEAKER)
                    }
                    .pickerStyle(.segmented)
                    .disabled(locked)

                    Button {
                        viewModel.testVoiceAlert()
                    } label: {
                        Label("Probar aviso de voz", systemImage: "speaker.wave.3.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity, minHeight: 48)
                    }
                    .buttonStyle(.bordered)
                    .tint(palette.brandAccent)
                    .disabled(locked || !prefs.voiceEnabled)

                    Picker("País normativo", selection: Binding(
                        get: { viewModel.geoCountry },
                        set: { viewModel.setGeoCountry($0) }
                    )) {
                        ForEach(GeoCountry.allCases, id: \.rawValue) { country in
                            Text(geoCountryTitleEs(country)).tag(country)
                        }
                    }
                    .pickerStyle(.menu)
                    .disabled(locked)

                    Toggle("Solo ruta activa", isOn: Binding(
                        get: { prefs.activeRouteOnly },
                        set: { val in viewModel.updatePreferences { $0.activeRouteOnly = val } }
                    ))
                    .disabled(locked)

                    Toggle("Solo en mi sentido de marcha", isOn: Binding(
                        get: { prefs.directionOnly },
                        set: { val in viewModel.updatePreferences { $0.directionOnly = val } }
                    ))
                    .disabled(locked)

                    Text(viewModel.obd2StatusText)
                        .font(.caption)
                        .foregroundStyle(palette.textSecondary)
                }

                // 6. Planes y suscripción (StoreKit 2)
                SettingsSectionBox(title: String(localized: "settings_subscriptions_title"), palette: palette) {
                    let activePlan = SubscriptionCatalog.plan(for: viewModel.subscriptionTier)
                    let vehiclesSummary = activePlan.maxVehicles.map { $0 == 1 ? "1 vehículo" : "Hasta \($0) vehículos" } ?? "Vehículos ilimitados"

                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(activePlan.titleEs)
                                .font(.headline)
                                .foregroundStyle(palette.textPrimary)
                            Text(vehiclesSummary)
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                        Spacer()
                        Text(String(localized: "plans_safety_badge"))
                            .font(.caption2.bold())
                            .foregroundStyle(palette.confirmed)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Capsule().fill(palette.confirmedBg))
                    }

                    Button {
                        showSubscriptionsSheet = true
                    } label: {
                        Label(String(localized: "settings_subscriptions_manage"), systemImage: "crown.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity, minHeight: 48)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(palette.brandAccent)
                    .foregroundStyle(palette.textOnAccent)
                    .disabled(locked)
                }

                LegalPrimacyBannerView(palette: palette)
            }
            .padding(16)
        }
        .background(palette.canvas.ignoresSafeArea())
        .sheet(isPresented: $showSubscriptionsSheet) {
            SubscriptionsView(viewModel: viewModel)
                .preferredColorScheme(viewModel.preferences.darkModePreferred ? .dark : .light)
                .environment(\.locale, Locale(identifier: viewModel.selectedLanguage.rawValue))
        }
    }

    private func signToggle(_ title: String, category: SignCategory, locked: Bool) -> some View {
        Toggle(title, isOn: Binding(
            get: { viewModel.preferences.enabledCategories.contains(category) },
            set: { checked in
                viewModel.updatePreferences { prefs in
                    if checked {
                        prefs.enabledCategories.insert(category)
                    } else {
                        prefs.enabledCategories.remove(category)
                    }
                    prefs.profile = .CUSTOM
                }
            }
        ))
        .disabled(locked)
    }

    private func applyProfileDefaults(_ prefs: inout AlertPreferences, profile: RoadProfile) {
        prefs.profile = profile
        switch profile {
        case .URBAN:
            prefs.distanceMeters = 250
            prefs.speedMarginKmh = 5
            prefs.enabledCategories = [.STOP, .GIVE_WAY, .PEDESTRIAN_CROSSING, .TRAFFIC_LIGHT, .SPEED_LIMIT]
        case .CONVENTIONAL:
            prefs.distanceMeters = 500
            prefs.speedMarginKmh = 5
            prefs.enabledCategories = [.STOP, .GIVE_WAY, .PEDESTRIAN_CROSSING, .TRAFFIC_LIGHT, .SPEED_LIMIT, .DANGER]
        case .DUAL_CARRIAGEWAY:
            prefs.distanceMeters = 1000
            prefs.speedMarginKmh = 5
        case .MOTORWAY:
            prefs.distanceMeters = 1500
            prefs.speedMarginKmh = 10
        case .NIGHT:
            prefs.distanceMeters = 1000
            prefs.speedMarginKmh = 3
            prefs.darkModePreferred = true
            prefs.enabledCategories = [.STOP, .GIVE_WAY, .PEDESTRIAN_CROSSING, .TRAFFIC_LIGHT, .SPEED_LIMIT, .DANGER]
        case .CUSTOM:
            break
        }
    }
}

private struct SettingsSectionBox<Content: View>: View {
    let title: String
    let palette: RoadGuardPalette
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title)
                .font(.headline)
                .foregroundStyle(palette.textPrimary)
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.border, lineWidth: 1))
    }
}
