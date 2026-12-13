package com.roadguard.gps.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.roadguard.core.BillingPeriod
import com.roadguard.core.SubscriptionCatalog
import com.roadguard.core.SubscriptionTier
import com.roadguard.gps.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

data class BillingUiState(
    val isPlayStoreReady: Boolean = false,
    val storeCatalogLoaded: Boolean = false,
    val isDebugEvaluationAllowed: Boolean = BuildConfig.DEBUG,
    val statusMessageEs: String = "Conectando con Google Play Billing…",
    val formattedPricesByProductId: Map<String, String> = emptyMap()
)

sealed class BillingActionOutcome {
    data class ActivatedImmediately(
        val tier: SubscriptionTier,
        val period: BillingPeriod,
        val isDebugEvaluation: Boolean,
        val noticeEs: String
    ) : BillingActionOutcome()

    data class BillingFlowLaunched(
        val noticeEs: String
    ) : BillingActionOutcome()

    data class RequiresVerifiedPurchase(
        val noticeEs: String
    ) : BillingActionOutcome()
}

/**
 * Gestor oficial de Google Play Billing Library 7.1.1 para los 3 planes éticos de ROADGUARD GPS.
 * - En release exige compra verificada de Google Play Billing para PREMIUM y PREMIUM_PLUS (FREE siempre libre).
 * - En compilaciones DEBUG (p. ej. APK por USB sin publicar en Play Console), informa con transparencia
 *   si Play Store no devuelve SKUs y habilita evaluación local controlada exclusivamente en DEBUG.
 */
class RoadGuardBillingManager(
    context: Context,
    private val isDebugBuild: Boolean = BuildConfig.DEBUG,
    private val onVerifiedEntitlementChanged: (
        tier: SubscriptionTier,
        period: BillingPeriod,
        purchaseToken: String?,
        sourceNoteEs: String
    ) -> Unit,
    private val onPurchaseNotice: (String) -> Unit = {}
) {

    private val appContext = context.applicationContext
    private val productDetailsById = ConcurrentHashMap<String, ProductDetails>()

    @Volatile
    private var verifiedStorePurchaseActive: Boolean = false

    @Volatile
    private var isConnecting: Boolean = false

    private val _billingState = MutableStateFlow(
        BillingUiState(isDebugEvaluationAllowed = isDebugBuild)
    )
    val billingState: StateFlow<BillingUiState> = _billingState.asStateFlow()

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases != null) {
                    handlePurchasesList(purchases, fromUserOrUpdate = true)
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                val msg = "Compra cancelada en Google Play."
                _billingState.update { it.copy(statusMessageEs = msg) }
                onPurchaseNotice(msg)
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                val msg = "Ya dispones de esta suscripción en Google Play. Verificando estado…"
                _billingState.update { it.copy(statusMessageEs = msg) }
                onPurchaseNotice(msg)
                restorePurchases()
            }
            else -> {
                val detail = billingResult.debugMessage.ifBlank { "operación no completada" }
                val msg = "Google Play Billing devolvió código ${billingResult.responseCode}: $detail"
                _billingState.update { it.copy(statusMessageEs = msg) }
                onPurchaseNotice(msg)
            }
        }
    }

    private val pendingPurchasesParams: PendingPurchasesParams =
        PendingPurchasesParams.newBuilder()
            .enableOneTimeProducts()
            .build()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(purchasesUpdatedListener)
        .enablePendingPurchases(pendingPurchasesParams)
        .build()

    fun startConnection() {
        if (billingClient.isReady) {
            refreshCatalog()
            queryExistingPurchases(userInitiated = false)
            return
        }
        if (isConnecting) return
        isConnecting = true

        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                isConnecting = false
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    _billingState.update {
                        it.copy(
                            isPlayStoreReady = true,
                            statusMessageEs = "Google Play Billing conectado. Consultando catálogo de suscripciones…"
                        )
                    }
                    refreshCatalog()
                    queryExistingPurchases(userInitiated = false)
                } else {
                    val msg = unavailableStoreMessage(billingResult)
                    _billingState.update {
                        it.copy(
                            isPlayStoreReady = false,
                            storeCatalogLoaded = false,
                            statusMessageEs = msg
                        )
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                isConnecting = false
                val msg = if (isDebugBuild) {
                    "Servicio Google Play Billing desconectado. Evaluación local disponible solo en DEBUG."
                } else {
                    "Conexión con Google Play Billing interrumpida."
                }
                _billingState.update {
                    it.copy(
                        isPlayStoreReady = false,
                        statusMessageEs = msg
                    )
                }
            }
        })
    }

    fun refreshCatalog() {
        if (!billingClient.isReady) {
            startConnection()
            return
        }
        val productList = SubscriptionCatalog.ALL_SUBSCRIPTION_PRODUCT_IDS.map { productId ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(productId)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, productDetailsList ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                productDetailsById.clear()
                val formattedPrices = linkedMapOf<String, String>()
                productDetailsList.forEach { details ->
                    productDetailsById[details.productId] = details
                    extractFormattedPrice(details)?.let { price ->
                        formattedPrices[details.productId] = price
                    }
                }
                val loaded = productDetailsById.isNotEmpty()
                val msg = when {
                    loaded -> "Catálogo de Google Play Billing verificado (${formattedPrices.size} planes disponibles)."
                    isDebugBuild -> "Google Play conectado sin SKUs publicados para este APK DEBUG por USB. Se permite evaluación local solo en DEBUG."
                    else -> "Google Play conectado, pero los SKUs de suscripción aún no están disponibles."
                }
                _billingState.update {
                    it.copy(
                        isPlayStoreReady = true,
                        storeCatalogLoaded = loaded,
                        formattedPricesByProductId = formattedPrices,
                        statusMessageEs = msg
                    )
                }
            } else {
                val msg = if (isDebugBuild) {
                    "No se pudieron consultar SKUs en Play Billing (código ${billingResult.responseCode}). Evaluación local permitida solo en DEBUG."
                } else {
                    "Error al consultar catálogo de Google Play Billing (código ${billingResult.responseCode})."
                }
                _billingState.update {
                    it.copy(
                        storeCatalogLoaded = false,
                        statusMessageEs = msg
                    )
                }
            }
        }
    }

    fun restorePurchases() {
        if (!billingClient.isReady) {
            _billingState.update {
                it.copy(statusMessageEs = "Reconectando con Google Play Billing para restaurar compras…")
            }
            startConnection()
            return
        }
        queryExistingPurchases(userInitiated = true)
    }

    fun launchOrEvaluatePlan(
        activity: Activity?,
        tier: SubscriptionTier,
        period: BillingPeriod
    ): BillingActionOutcome {
        if (tier == SubscriptionTier.FREE) {
            val notice = if (verifiedStorePurchaseActive) {
                "Plan Gratis (FREE) seleccionado localmente. Gestiona o cancela tu suscripción activa desde Google Play Store si no deseas renovarla."
            } else {
                "Plan Gratis (FREE) activo. Seguridad vial esencial 100 % desbloqueada sin publicidad."
            }
            return BillingActionOutcome.ActivatedImmediately(
                tier = SubscriptionTier.FREE,
                period = BillingPeriod.NONE,
                isDebugEvaluation = false,
                noticeEs = notice
            )
        }

        val effectivePeriod = period.takeUnless { it == BillingPeriod.NONE } ?: BillingPeriod.MONTHLY
        val productId = SubscriptionCatalog.productIdFor(tier, effectivePeriod)
            ?: return BillingActionOutcome.RequiresVerifiedPurchase("SKU no definido para el plan seleccionado.")
        val plan = SubscriptionCatalog.planFor(tier)
        val details = productDetailsById[productId]
        val offerToken = details?.subscriptionOfferDetails?.firstOrNull()?.offerToken

        if (billingClient.isReady && details != null && !offerToken.isNullOrBlank() && activity != null) {
            val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
                .setOfferToken(offerToken)
                .build()
            val flowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(productDetailsParams))
                .build()

            val result = billingClient.launchBillingFlow(activity, flowParams)
            return when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> {
                    BillingActionOutcome.BillingFlowLaunched(
                        "Abriendo Google Play para confirmar ${plan.titleEs}…"
                    )
                }
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                    restorePurchases()
                    BillingActionOutcome.BillingFlowLaunched(
                        "Ya dispones de esta suscripción en Google Play. Restaurando estado…"
                    )
                }
                else -> {
                    val err = "No se pudo iniciar la compra en Google Play (código ${result.responseCode})."
                    _billingState.update { it.copy(statusMessageEs = err) }
                    BillingActionOutcome.RequiresVerifiedPurchase(err)
                }
            }
        }

        if (isDebugBuild) {
            val reason = when {
                !billingClient.isReady ->
                    "Google Play Billing no está listo en este entorno"
                details == null || offerToken.isNullOrBlank() ->
                    "Play Store no devolvió el SKU '$productId' (APK debug por USB sin publicar en Play Console)"
                else ->
                    "activación directa sin diálogo de Play Store"
            }
            val periodLabel = if (effectivePeriod == BillingPeriod.ANNUAL) "anual" else "mensual"
            val notice = "Evaluación local DEBUG activa para ${plan.titleEs} ($periodLabel): $reason."
            _billingState.update { it.copy(statusMessageEs = notice) }
            return BillingActionOutcome.ActivatedImmediately(
                tier = tier,
                period = effectivePeriod,
                isDebugEvaluation = true,
                noticeEs = notice
            )
        }

        if (!billingClient.isReady) {
            startConnection()
        } else if (details == null) {
            refreshCatalog()
        }
        val releaseMsg = buildString {
            append("En versión release se requiere compra verificada en Google Play Store para ${plan.titleEs} (SKU $productId).")
            if (activity == null) {
                append(" Inicia la suscripción desde la pantalla de planes con Google Play activo.")
            } else {
                append(" Verifica tu conexión con Google Play Store e inténtalo de nuevo.")
            }
        }
        _billingState.update { it.copy(statusMessageEs = releaseMsg) }
        return BillingActionOutcome.RequiresVerifiedPurchase(releaseMsg)
    }

    fun hasVerifiedStorePurchase(): Boolean = verifiedStorePurchaseActive

    fun destroy() {
        runCatching { billingClient.endConnection() }
    }

    private fun queryExistingPurchases(userInitiated: Boolean) {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePurchasesList(purchases, fromUserOrUpdate = userInitiated)
            } else if (userInitiated) {
                val msg = "No se pudieron consultar las compras en Google Play (código ${billingResult.responseCode})."
                _billingState.update { it.copy(statusMessageEs = msg) }
                onPurchaseNotice(msg)
            }
        }
    }

    private fun handlePurchasesList(purchases: List<Purchase>, fromUserOrUpdate: Boolean) {
        val purchasedItems = purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val hasPending = purchases.any { it.purchaseState == Purchase.PurchaseState.PENDING }

        if (purchasedItems.isEmpty()) {
            verifiedStorePurchaseActive = false
            if (hasPending) {
                val pendingMsg = "Tienes una compra pendiente de confirmación en Google Play. Se activará al completarse el pago."
                _billingState.update { it.copy(statusMessageEs = pendingMsg) }
                onPurchaseNotice(pendingMsg)
                return
            }

            if (!isDebugBuild) {
                val notice = if (fromUserOrUpdate) {
                    "No se encontraron suscripciones activas en Google Play. Plan ajustado a Gratis (FREE)."
                } else {
                    ""
                }
                if (fromUserOrUpdate) {
                    _billingState.update { it.copy(statusMessageEs = notice) }
                }
                onVerifiedEntitlementChanged(SubscriptionTier.FREE, BillingPeriod.NONE, null, notice)
            } else if (fromUserOrUpdate) {
                val msg = "No hay suscripciones activas en Google Play para esta cuenta (en DEBUG puedes evaluar planes localmente)."
                _billingState.update { it.copy(statusMessageEs = msg) }
                onPurchaseNotice(msg)
            }
            return
        }

        val resolved = purchasedItems.mapNotNull { purchase ->
            val bestPlanMatch = purchase.products
                .mapNotNull { sku -> SubscriptionCatalog.tierAndPeriodForProductId(sku) }
                .maxByOrNull { (tier, _) -> tierRank(tier) }
            bestPlanMatch?.let { Triple(purchase, it.first, it.second) }
        }.maxByOrNull { (_, tier, _) -> tierRank(tier) }

        if (resolved == null) {
            verifiedStorePurchaseActive = false
            return
        }

        // Reconocer todas las compras activas no confirmadas aún para evitar reembolso automático a los 3 días.
        purchasedItems.filter { !it.isAcknowledged && it != resolved.first }.forEach { extraPurchase ->
            val extraAck = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(extraPurchase.purchaseToken)
                .build()
            billingClient.acknowledgePurchase(extraAck) { }
        }

        val (bestPurchase, bestTier, bestPeriod) = resolved
        val plan = SubscriptionCatalog.planFor(bestTier)

        if (bestPurchase.isAcknowledged) {
            verifiedStorePurchaseActive = true
            val msg = "Suscripción ${plan.titleEs} verificada en Google Play."
            _billingState.update { it.copy(statusMessageEs = msg) }
            onVerifiedEntitlementChanged(
                bestTier,
                bestPeriod,
                bestPurchase.purchaseToken,
                if (fromUserOrUpdate) msg else ""
            )
        } else {
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(bestPurchase.purchaseToken)
                .build()
            billingClient.acknowledgePurchase(ackParams) { ackResult ->
                if (ackResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    verifiedStorePurchaseActive = true
                    val msg = "Suscripción ${plan.titleEs} confirmada y reconocida en Google Play."
                    _billingState.update { it.copy(statusMessageEs = msg) }
                    onVerifiedEntitlementChanged(bestTier, bestPeriod, bestPurchase.purchaseToken, msg)
                } else {
                    val errMsg = "Compra detectada pendiente de reconocimiento (${ackResult.responseCode}). Pulsa Restaurar compras si persiste."
                    _billingState.update { it.copy(statusMessageEs = errMsg) }
                    onPurchaseNotice(errMsg)
                }
            }
        }
    }

    private fun extractFormattedPrice(details: ProductDetails): String? {
        val offer = details.subscriptionOfferDetails?.firstOrNull() ?: return null
        val phases = offer.pricingPhases.pricingPhaseList
        return phases.lastOrNull { it.priceAmountMicros > 0L }?.formattedPrice
            ?: phases.lastOrNull()?.formattedPrice
    }

    private fun unavailableStoreMessage(billingResult: BillingResult): String {
        val detail = billingResult.debugMessage.ifBlank { "servicio no disponible" }
        return if (isDebugBuild) {
            "Google Play Billing no disponible (${billingResult.responseCode}: $detail). Evaluación local permitida solo en DEBUG."
        } else {
            "Google Play Billing no disponible (${billingResult.responseCode}: $detail). Se requiere Play Store activo para suscripciones."
        }
    }

    private fun tierRank(tier: SubscriptionTier): Int = when (tier) {
        SubscriptionTier.FREE -> 0
        SubscriptionTier.PREMIUM -> 1
        SubscriptionTier.PREMIUM_PLUS -> 2
    }
}
