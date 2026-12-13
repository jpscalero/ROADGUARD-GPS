import SwiftUI
import RoadGuardCore

/// Pantalla de planes de suscripción y gestión StoreKit 2 (`FREE` / `PREMIUM` / `PREMIUM_PLUS`).
/// Garantiza que la seguridad vial esencial nunca queda bloqueada tras un muro de pago.
public struct SubscriptionsView: View {

    @ObservedObject public var viewModel: AppViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var selectedPeriod: BillingPeriod = .MONTHLY

    public init(viewModel: AppViewModel) {
        self.viewModel = viewModel
    }

    public var body: some View {
        let palette = viewModel.palette
        let locked = viewModel.isDrivingLocked
        let storeKit = viewModel.storeKitManager

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Text(String(localized: "plans_title"))
                        .font(.title2.bold())
                        .foregroundStyle(palette.textPrimary)
                    Spacer()
                    Button(String(localized: "plans_close")) {
                        dismiss()
                    }
                    .font(.headline)
                    .foregroundStyle(palette.brandAccent)
                }

                if locked {
                    DrivingLockBannerView(palette: palette) {
                        dismiss()
                        viewModel.selectedTab = .navigation
                    }
                }

                // Garantía ética obligatoria (Parte 20)
                VStack(alignment: .leading, spacing: 6) {
                    Label(String(localized: "plans_safety_free_guarantee"), systemImage: "checkmark.shield.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.confirmed)
                    Text(String(localized: "plans_grace_notice"))
                        .font(.caption)
                        .foregroundStyle(palette.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 14).fill(palette.confirmedBg))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.confirmed, lineWidth: 1.5))

                // Selector Mensual / Anual
                VStack(alignment: .leading, spacing: 8) {
                    Text(String(localized: "plans_billing_period"))
                        .font(.headline)
                        .foregroundStyle(palette.textPrimary)

                    Picker(String(localized: "plans_billing_period"), selection: $selectedPeriod) {
                        Text(String(localized: "plans_period_monthly")).tag(BillingPeriod.MONTHLY)
                        Text(String(localized: "plans_period_annual")).tag(BillingPeriod.ANNUAL)
                    }
                    .pickerStyle(.segmented)
                    .disabled(locked)
                }
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 14).fill(palette.surface1))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.border, lineWidth: 1))

                // Estado transparente de StoreKit 2 / App Store Connect
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: storeKit.isSandboxUnavailable ? "info.circle.fill" : "bag.badge.checkmark")
                        .foregroundStyle(storeKit.isSandboxUnavailable ? palette.pending : palette.confirmed)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(storeKit.isSandboxUnavailable ? String(localized: "plans_storekit_local_title") : "StoreKit 2 activo")
                            .font(.subheadline.bold())
                            .foregroundStyle(palette.textPrimary)
                        Text(storeKit.statusMessageEs)
                            .font(.caption)
                            .foregroundStyle(palette.textSecondary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 12).fill(storeKit.isSandboxUnavailable ? palette.pendingBg : palette.confirmedBg))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(storeKit.isSandboxUnavailable ? palette.pending : palette.confirmed, lineWidth: 1))

                // Tarjetas de los 3 planes del catálogo
                ForEach(SubscriptionCatalog.plans) { plan in
                    SubscriptionPlanCard(
                        plan: plan,
                        selectedPeriod: plan.tier == .FREE ? .NONE : selectedPeriod,
                        isActivePlan: viewModel.subscriptionTier == plan.tier,
                        formattedPrice: storeKit.formattedPrice(for: plan.tier, period: plan.tier == .FREE ? .NONE : selectedPeriod),
                        isPurchasing: storeKit.isPurchasing,
                        isSandboxUnavailable: storeKit.isSandboxUnavailable,
                        isLocked: locked,
                        palette: palette,
                        onPurchaseStoreKit: {
                            Task {
                                await viewModel.purchaseSubscription(tier: plan.tier, period: plan.tier == .FREE ? .NONE : selectedPeriod)
                            }
                        },
                        onSelectPreviewTier: {
                            viewModel.setSubscription(
                                tier: plan.tier,
                                period: plan.tier == .FREE ? .NONE : selectedPeriod
                            )
                        }
                    )
                }

                // Restaurar compras en App Store
                Button {
                    Task {
                        await storeKit.restorePurchases()
                    }
                } label: {
                    HStack {
                        if storeKit.isLoadingProducts {
                            ProgressView()
                                .tint(palette.brandAccent)
                        } else {
                            Image(systemName: "arrow.clockwise.circle.fill")
                        }
                        Text(String(localized: "plans_restore_purchases"))
                    }
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 50)
                }
                .buttonStyle(.bordered)
                .tint(palette.brandAccent)
                .disabled(locked || storeKit.isLoadingProducts || storeKit.isPurchasing)

                // Resumen de capacidades activas en el plan actual
                ActiveEntitlementsCard(viewModel: viewModel, palette: palette)

                LegalPrimacyBannerView(palette: palette)
            }
            .padding(16)
        }
        .background(palette.canvas.ignoresSafeArea())
        .task {
            await storeKit.loadProducts()
            await storeKit.refreshEntitlements()
        }
    }
}

private struct SubscriptionPlanCard: View {
    let plan: SubscriptionPlanSpec
    let selectedPeriod: BillingPeriod
    let isActivePlan: Bool
    let formattedPrice: String
    let isPurchasing: Bool
    let isSandboxUnavailable: Bool
    let isLocked: Bool
    let palette: RoadGuardPalette
    let onPurchaseStoreKit: () -> Void
    let onSelectPreviewTier: () -> Void

    var body: some View {
        let safetyOk = EntitlementPolicy.isSafetyCoreGuaranteed(plan.tier)
        let vehiclesLabel = plan.maxVehicles.map { $0 == 1 ? "1 vehículo" : "Hasta \($0) vehículos" } ?? "Vehículos ilimitados"
        let periodSuffix = plan.tier == .FREE ? "" : (selectedPeriod == .ANNUAL ? " / año" : " / mes")

        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(plan.titleEs)
                        .font(.title3.bold())
                        .foregroundStyle(palette.textPrimary)
                    Text(vehiclesLabel)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.brandAccent)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 2) {
                    Text("\(formattedPrice)\(periodSuffix)")
                        .font(.title3.bold().monospacedDigit())
                        .foregroundStyle(palette.textPrimary)
                    if plan.tier != .FREE {
                        let netEq = selectedPeriod == .ANNUAL ? plan.netAnnualMonthlyEqEur : plan.netMonthlyEstEur
                        Text(String(format: "Est. neto %.2f €/mes", netEq).replacingOccurrences(of: ".", with: ","))
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(palette.textMuted)
                    }
                }
            }

            if safetyOk {
                Text(String(localized: "plans_safety_badge"))
                    .font(.caption.bold())
                    .foregroundStyle(palette.confirmed)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Capsule().fill(palette.confirmedBg))
            }

            Text(plan.subtitleEs)
                .font(.subheadline)
                .foregroundStyle(palette.textSecondary)

            VStack(alignment: .leading, spacing: 4) {
                ForEach(plan.highlightsEs, id: \.self) { bullet in
                    HStack(alignment: .top, spacing: 6) {
                        Image(systemName: "checkmark.circle.fill")
                            .font(.caption)
                            .foregroundStyle(palette.confirmed)
                            .padding(.top, 2)
                        Text(bullet)
                            .font(.caption)
                            .foregroundStyle(palette.textPrimary)
                    }
                }
            }

            if plan.tier == .FREE {
                Button(action: onSelectPreviewTier) {
                    Text(isActivePlan ? String(localized: "plans_active_badge") : String(localized: "plans_activate_free"))
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 48)
                }
                .buttonStyle(.borderedProminent)
                .tint(isActivePlan ? palette.confirmed : palette.brandAccent)
                .foregroundStyle(palette.textOnAccent)
                .disabled(isLocked || isActivePlan)
            } else {
                Button(action: onPurchaseStoreKit) {
                    Text(isActivePlan ? String(localized: "plans_active_badge") : String(localized: "plans_subscribe_action"))
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 48)
                }
                .buttonStyle(.borderedProminent)
                .tint(isActivePlan ? palette.confirmed : palette.brandAccent)
                .foregroundStyle(palette.textOnAccent)
                .disabled(isLocked || isPurchasing || isActivePlan)

                if isSandboxUnavailable && !isActivePlan {
                    Button(action: onSelectPreviewTier) {
                        Text(String(localized: "plans_preview_local_select"))
                            .font(.caption.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 38)
                    }
                    .buttonStyle(.bordered)
                    .tint(palette.pending)
                    .disabled(isLocked)
                }
            }
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface1))
        .overlay(
            RoundedRectangle(cornerRadius: 16)
                .stroke(isActivePlan ? palette.brandAccent : palette.border, lineWidth: isActivePlan ? 2 : 1)
        )
    }
}

private struct ActiveEntitlementsCard: View {
    @ObservedObject var viewModel: AppViewModel
    let palette: RoadGuardPalette

    private let previewFeatures: [(FeatureKey, String)] = [
        (.BASIC_SAFETY_ALERTS, "Alertas esenciales de seguridad vial"),
        (.OFFLINE_REGIONS, "Mapas y señales offline por CC. AA."),
        (.MULTI_ROUTE_COMPARISON, "Comparador multi-ruta y ZBE"),
        (.CARPLAY_ADVANCED, "Apple CarPlay avanzado"),
        (.PREDICT_CORRIDOR, "ROADGUARD PREDICT completo"),
        (.ROAD_AI_VISION, "ROAD AI en vivo"),
        (.OBD2_TELEMETRY, "OBD-II solo lectura en túneles"),
        (.UNLIMITED_VEHICLES, "Vehículos ilimitados")
    ]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Estado de capacidades (\(SubscriptionCatalog.plan(for: viewModel.subscriptionTier).titleEs))")
                .font(.headline)
                .foregroundStyle(palette.textPrimary)

            ForEach(previewFeatures, id: \.0.rawValue) { item in
                let enabled = viewModel.hasEntitlement(item.0)
                HStack {
                    Image(systemName: enabled ? "checkmark.circle.fill" : "lock.fill")
                        .foregroundStyle(enabled ? palette.confirmed : palette.textMuted)
                    Text(item.1)
                        .font(.caption)
                        .foregroundStyle(enabled ? palette.textPrimary : palette.textMuted)
                    Spacer()
                    Text(enabled ? "Activo" : EntitlementPolicy.requiredTier(for: item.0).rawValue)
                        .font(.caption2.bold())
                        .foregroundStyle(enabled ? palette.confirmed : palette.pending)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 14).fill(palette.surface1))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.border, lineWidth: 1))
    }
}
