import Foundation
import Combine
import RoadGuardCore
#if canImport(StoreKit)
import StoreKit
#endif

/// Gestor de suscripciones StoreKit 2 (`FREE` / `PREMIUM` / `PREMIUM_PLUS`) con periodo
/// de gracia, restauración de compras (`AppStore.sync()`), escucha de `Transaction.updates`
/// y aviso transparente cuando se ejecuta fuera de App Store Connect sin productos activos.
@MainActor
public final class StoreKitSubscriptionManager: ObservableObject {

    @Published public private(set) var activeTier: SubscriptionTier = .FREE
    @Published public private(set) var activeBillingPeriod: BillingPeriod = .NONE
    @Published public private(set) var isLoadingProducts: Bool = false
    @Published public private(set) var isPurchasing: Bool = false
    @Published public private(set) var isStoreKitAvailable: Bool = false
    @Published public private(set) var isSandboxUnavailable: Bool = true
    @Published public private(set) var isInGracePeriod: Bool = false
    @Published public private(set) var statusMessageEs: String =
        "Modo local fuera de App Store Connect: precios mostrados según catálogo oficial de referencia."

    #if canImport(StoreKit)
    @Published public private(set) var storeProductsById: [String: Product] = [:]
    private var transactionUpdatesTask: Task<Void, Never>?
    #endif

    public var onEntitlementChanged: (@MainActor (SubscriptionTier, BillingPeriod) -> Void)?

    public init(onEntitlementChanged: (@MainActor (SubscriptionTier, BillingPeriod) -> Void)? = nil) {
        self.onEntitlementChanged = onEntitlementChanged
        #if canImport(StoreKit)
        self.isStoreKitAvailable = true
        self.transactionUpdatesTask = observeTransactionUpdates()
        #else
        self.isStoreKitAvailable = false
        self.isSandboxUnavailable = true
        #endif
    }

    deinit {
        #if canImport(StoreKit)
        transactionUpdatesTask?.cancel()
        #endif
    }

    public func loadProducts() async {
        #if canImport(StoreKit)
        isLoadingProducts = true
        defer { isLoadingProducts = false }

        do {
            let loaded = try await Product.products(for: SubscriptionCatalog.allStoreKitProductIds)
            var dict: [String: Product] = [:]
            for product in loaded {
                dict[product.id] = product
            }
            storeProductsById = dict

            if dict.isEmpty {
                isSandboxUnavailable = true
                statusMessageEs =
                    "Sin productos activos de App Store Connect en esta compilación local. El nivel FREE de seguridad vial sigue 100 % operativo."
            } else {
                isSandboxUnavailable = false
                statusMessageEs = "Catálogo StoreKit 2 sincronizado (\(dict.count) productos)."
            }
        } catch {
            isSandboxUnavailable = true
            statusMessageEs =
                "StoreKit 2 no disponible fuera de App Store Connect (\(error.localizedDescription)). Catálogo en modo informativo."
        }
        #else
        isSandboxUnavailable = true
        statusMessageEs = "Framework StoreKit no disponible en esta plataforma."
        #endif
    }

    public func purchase(tier: SubscriptionTier, period: BillingPeriod) async -> Bool {
        if tier == .FREE || period == .NONE {
            applyResolvedEntitlement(tier: .FREE, period: .NONE, gracePeriod: false)
            statusMessageEs = "Plan FREE activo. Seguridad vial esencial garantizada al 100 %."
            return true
        }

        let spec = SubscriptionCatalog.plan(for: tier)
        guard let productId = spec.productId(for: period) else {
            return false
        }
        return await purchase(productId: productId)
    }

    public func purchase(productId: String) async -> Bool {
        #if canImport(StoreKit)
        if storeProductsById[productId] == nil {
            await loadProducts()
        }
        guard let product = storeProductsById[productId] else {
            isSandboxUnavailable = true
            statusMessageEs =
                "Producto \(productId) no activo fuera de App Store Connect. Configura StoreKit Testing en Xcode para probar compras reales."
            return false
        }

        isPurchasing = true
        defer { isPurchasing = false }

        do {
            let result = try await product.purchase()
            switch result {
            case .success(let verification):
                switch verification {
                case .verified(let transaction):
                    await transaction.finish()
                    await refreshEntitlements()
                    statusMessageEs = "Suscripción activada correctamente en App Store."
                    return true
                case .unverified(_, let verificationError):
                    statusMessageEs = "Transacción no verificada por StoreKit: \(verificationError.localizedDescription)"
                    return false
                }
            case .userCancelled:
                statusMessageEs = "Compra cancelada por el usuario."
                return false
            case .pending:
                statusMessageEs = "Compra pendiente de aprobación (Solicitar compra / banco)."
                return false
            @unknown default:
                statusMessageEs = "Estado de compra desconocido."
                return false
            }
        } catch {
            statusMessageEs = "No se pudo completar la compra en App Store: \(error.localizedDescription)"
            return false
        }
        #else
        statusMessageEs = "StoreKit no disponible fuera de Apple."
        return false
        #endif
    }

    public func refreshEntitlements() async {
        #if canImport(StoreKit)
        var highestTier: SubscriptionTier = .FREE
        var resolvedPeriod: BillingPeriod = .NONE
        var foundActive = false

        for await verification in Transaction.currentEntitlements {
            guard case .verified(let transaction) = verification else {
                continue
            }
            if transaction.revocationDate != nil {
                continue
            }
            if let expiration = transaction.expirationDate, expiration <= Date() {
                continue
            }
            if let mapped = SubscriptionCatalog.tierAndPeriod(forProductId: transaction.productID) {
                foundActive = true
                if mapped.tier >= highestTier {
                    highestTier = mapped.tier
                    resolvedPeriod = mapped.period
                }
            }
        }

        if foundActive {
            applyResolvedEntitlement(tier: highestTier, period: resolvedPeriod, gracePeriod: false)
        } else if storeProductsById.isEmpty {
            // Fuera de App Store Connect no sobreescribimos un nivel de vista previa salvo que exista revocación real
            isInGracePeriod = false
        } else {
            applyResolvedEntitlement(tier: .FREE, period: .NONE, gracePeriod: false)
        }
        #endif
    }

    public func restorePurchases() async {
        #if canImport(StoreKit)
        isLoadingProducts = true
        defer { isLoadingProducts = false }

        do {
            try await AppStore.sync()
            await refreshEntitlements()
            if activeTier == .FREE && isSandboxUnavailable {
                statusMessageEs =
                    "Sincronización finalizada sin compras activas fuera de App Store Connect."
            } else {
                statusMessageEs = "Compras restauradas (\(SubscriptionCatalog.plan(for: activeTier).titleEs))."
            }
        } catch {
            statusMessageEs =
                "No fue posible restaurar compras fuera de App Store Connect: \(error.localizedDescription)"
        }
        #else
        statusMessageEs = "Restauración StoreKit no disponible en esta plataforma."
        #endif
    }

    public func formattedPrice(for tier: SubscriptionTier, period: BillingPeriod) -> String {
        let spec = SubscriptionCatalog.plan(for: tier)
        if tier == .FREE || period == .NONE {
            return "0,00 €"
        }

        #if canImport(StoreKit)
        if let productId = spec.productId(for: period),
           let product = storeProductsById[productId] {
            return product.displayPrice
        }
        #endif

        let eur = spec.priceEur(for: period)
        return String(format: "%.2f €", eur).replacingOccurrences(of: ".", with: ",")
    }

    private func applyResolvedEntitlement(
        tier: SubscriptionTier,
        period: BillingPeriod,
        gracePeriod: Bool
    ) {
        activeTier = tier
        activeBillingPeriod = period
        isInGracePeriod = gracePeriod
        onEntitlementChanged?(tier, period)
    }

    #if canImport(StoreKit)
    private func observeTransactionUpdates() -> Task<Void, Never> {
        Task { [weak self] in
            for await verification in Transaction.updates {
                guard !Task.isCancelled else { break }
                if case .verified(let transaction) = verification {
                    await transaction.finish()
                    await self?.refreshEntitlements()
                }
            }
        }
    }
    #endif
}
