import SwiftUI

/// Pantalla de Privacidad y cumplimiento RGPD (Arts. 17 y 20):
/// - Cero grabación continua ni historial permanente por defecto.
/// - Consentimientos granulares desactivados por defecto.
/// - Exportación legible por máquina (JSON) y borrado inmediato del dispositivo.
public struct PrivacyView: View {

    @ObservedObject public var viewModel: AppViewModel
    @State private var exportedJsonPreview: String? = nil
    @State private var historyDeletedFeedback: Bool = false

    public init(viewModel: AppViewModel) {
        self.viewModel = viewModel
    }

    public var body: some View {
        let palette = viewModel.palette
        let locked = viewModel.isDrivingLocked

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(String(localized: "privacy_title"))
                    .font(.title2.bold())
                    .foregroundStyle(palette.textPrimary)

                if locked {
                    DrivingLockBannerView(palette: palette) {
                        viewModel.selectedTab = .navigation
                    }
                }

                // Garantía de privacidad por diseño
                VStack(alignment: .leading, spacing: 8) {
                    Label("Sin grabación continua ni historial permanente por defecto", systemImage: "checkmark.shield.fill")
                        .font(.headline)
                        .foregroundStyle(palette.confirmed)
                    Text(String(localized: "privacy_default_principle"))
                        .font(.subheadline)
                        .foregroundStyle(palette.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 16).fill(palette.confirmedBg))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.confirmed, lineWidth: 1.5))

                // Conmutadores RGPD (desactivados por defecto)
                VStack(spacing: 12) {
                    Toggle(isOn: $viewModel.localHistoryOptIn) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(String(localized: "privacy_history_toggle"))
                                .foregroundStyle(palette.textPrimary)
                            Text("Los trayectos permanecen en memoria volátil salvo activación expresa")
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                    }
                    .disabled(locked)

                    Toggle(isOn: Binding(
                        get: { viewModel.continuousBackgroundOptIn },
                        set: { viewModel.toggleBackgroundTracking($0) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(String(localized: "privacy_continuous_toggle"))
                                .foregroundStyle(palette.textPrimary)
                            Text("Solo se usa ubicación en segundo plano cuando el conductor inicia guiado activo")
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                    }
                    .disabled(locked)

                    Toggle(isOn: $viewModel.anonymousTelemetryOptIn) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(String(localized: "privacy_telemetry_toggle"))
                                .foregroundStyle(palette.textPrimary)
                            Text("Desactivada por defecto · Recorte obligatorio de inicio y fin (±300 m)")
                                .font(.caption)
                                .foregroundStyle(palette.textSecondary)
                        }
                    }
                    .disabled(locked)
                }
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.border, lineWidth: 1))

                // Exportación Art. 20 RGPD
                Button {
                    exportedJsonPreview = viewModel.buildGdprExportJson()
                    historyDeletedFeedback = false
                } label: {
                    Label(String(localized: "privacy_export_json"), systemImage: "square.and.arrow.down")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 54)
                }
                .buttonStyle(.borderedProminent)
                .tint(palette.brandAccent)
                .foregroundStyle(palette.textOnAccent)
                .disabled(locked)

                // Supresión Art. 17 RGPD
                Button(role: .destructive) {
                    viewModel.clearLocalHistory()
                    exportedJsonPreview = nil
                    historyDeletedFeedback = true
                } label: {
                    Label(String(localized: "privacy_clear_history"), systemImage: "trash.fill")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 54)
                }
                .buttonStyle(.bordered)
                .tint(palette.dangerText)
                .disabled(locked)

                if historyDeletedFeedback {
                    Text(String(localized: "privacy_cleared_feedback"))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.confirmed)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(RoundedRectangle(cornerRadius: 12).fill(palette.confirmedBg))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.confirmed, lineWidth: 1))
                }

                if let json = exportedJsonPreview {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Resumen exportado (Art. 20 RGPD):")
                            .font(.headline)
                            .foregroundStyle(palette.brandAccent)
                        Text(json)
                            .font(.caption.monospaced())
                            .foregroundStyle(palette.textPrimary)
                            .textSelection(.enabled)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 14).fill(palette.surface1))
                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.brandAccent, lineWidth: 1.5))
                }

                LegalPrimacyBannerView(palette: palette)
            }
            .padding(16)
        }
        .background(palette.canvas.ignoresSafeArea())
    }
}
