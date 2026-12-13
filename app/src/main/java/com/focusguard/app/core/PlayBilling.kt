package com.focusguard.app.core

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import kotlin.coroutines.resume

/**
 * Google Play Billing (Route B subscriptions).
 *
 * Premium is NEVER granted from client state: a PURCHASED result is
 * sent to the server (POST /v1/billing/play/verify), which checks
 * the Play Developer API and issues the signed entitlement token
 * that [Entitlement] trusts. This class only moves purchase tokens
 * between Play and the server, acknowledges after server success,
 * and surfaces honest states (pending payment, billing unavailable,
 * products not yet created in Play Console).
 *
 * Products (Play Console): premium_monthly (base plan "monthly"),
 * premium_yearly (base plan "yearly"). Prices shown come from Play;
 * fallback copy is used only when Play cannot be reached.
 */
class PlayBillingManager(context: Context) {

    data class PlanOffer(
        val productId: String,
        val basePlanId: String,
        val formattedPrice: String,
        val billingPeriod: String,
        val priceAmountMicros: Long,
        val currencyCode: String,
        val offerToken: String
    )

    enum class Phase { LOADING, READY, UNAVAILABLE, PRODUCTS_MISSING, ERROR }

    data class State(
        val phase: Phase = Phase.LOADING,
        val offers: List<PlanOffer> = emptyList(),
        val ownedProductIds: Set<String> = emptySet(),
        val pending: Boolean = false,
        val verifying: Boolean = false,
        val message: String? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var productDetails: Map<String, ProductDetails> = emptyMap()
    private var reconnectAttempts = 0

    private val purchasesListener = PurchasesUpdatedListener { result, purchases ->
        handlePurchasesUpdated(result, purchases)
    }

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(purchasesListener)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    // ---------------- connection ----------------

    private suspend fun connectOnce(): BillingResult =
        suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) cont.resume(result)
                }

                override fun onBillingServiceDisconnected() {
                    // Reconnect with backoff, capped — but only after a
                    // successful connection (phase READY), so this never
                    // races the connect() call that is still in flight.
                    // loadOffers() also re-checks isReady per operation.
                    if (_state.value.phase == Phase.READY &&
                        reconnectAttempts < MAX_RECONNECTS
                    ) {
                        reconnectAttempts++
                        scope.launch {
                            delay(1000L * reconnectAttempts)
                            connect()
                        }
                    }
                }
            })
        }

    /** Connect with bounded retry. False = billing unavailable. */
    suspend fun connect(): Boolean {
        if (client.isReady) return true
        repeat(MAX_RECONNECTS) { attempt ->
            val result = connectOnce()
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> {
                    reconnectAttempts = 0
                    return true
                }
                BillingClient.BillingResponseCode.BILLING_UNAVAILABLE,
                BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED -> {
                    _state.value = _state.value.copy(
                        phase = Phase.UNAVAILABLE,
                        message = "Google Play billing isn't available on this device."
                    )
                    return false
                }
                else -> {
                    if (attempt < MAX_RECONNECTS - 1) delay(1000L * (attempt + 1))
                }
            }
        }
        _state.value = _state.value.copy(
            phase = Phase.ERROR,
            message = "Couldn't connect to Google Play. Try again."
        )
        return false
    }

    // ---------------- products ----------------

    suspend fun loadOffers() {
        _state.value = _state.value.copy(phase = Phase.LOADING, message = null)
        if (!connect()) return
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                PRODUCT_IDS.map { id ->
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(id)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build()
                }
            )
            .build()
        val (result, details) = suspendCancellableCoroutine { cont ->
            client.queryProductDetailsAsync(params) { billingResult, list ->
                if (cont.isActive) cont.resume(billingResult to list)
            }
        }
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.value = _state.value.copy(
                phase = Phase.ERROR,
                message = "Couldn't load plans from Google Play. Try again."
            )
            return
        }
        productDetails = details.associateBy { it.productId }
        val offers = details.mapNotNull { pd -> bestOffer(pd) }
        if (offers.isEmpty()) {
            // Play Console products not created yet (or not active for
            // this account). Honest state, no dead purchase buttons.
            _state.value = _state.value.copy(
                phase = Phase.PRODUCTS_MISSING,
                offers = emptyList(),
                message = "Premium plans aren't available from Google Play yet."
            )
            return
        }
        _state.value = _state.value.copy(phase = Phase.READY, offers = offers)
        // Reinstall / new-device case: an owned purchase that the
        // server has not seen yet gets verified silently.
        checkOwnedPurchases(autoVerify = true)
    }

    /** Prefer the named base plan ("monthly"/"yearly"), else first offer. */
    private fun bestOffer(pd: ProductDetails): PlanOffer? {
        val offers = pd.subscriptionOfferDetails ?: return null
        if (offers.isEmpty()) return null
        val wantedBasePlan = when (pd.productId) {
            PRODUCT_MONTHLY -> "monthly"
            PRODUCT_YEARLY -> "yearly"
            else -> null
        }
        val offer = offers.firstOrNull { it.basePlanId == wantedBasePlan }
            ?: offers.first()
        val phase = offer.pricingPhases.pricingPhaseList.lastOrNull() ?: return null
        return PlanOffer(
            productId = pd.productId,
            basePlanId = offer.basePlanId,
            formattedPrice = phase.formattedPrice,
            billingPeriod = phase.billingPeriod,
            priceAmountMicros = phase.priceAmountMicros,
            currencyCode = phase.priceCurrencyCode,
            offerToken = offer.offerToken
        )
    }

    // ---------------- purchase ----------------

    fun launchPurchase(activity: Activity, productId: String) {
        val pd = productDetails[productId]
        val offer = _state.value.offers.firstOrNull { it.productId == productId }
        if (pd == null || offer == null) {
            _state.value = _state.value.copy(
                message = "That plan isn't available from Google Play yet."
            )
            return
        }
        val paramsBuilder = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(pd)
                        .setOfferToken(offer.offerToken)
                        .build()
                )
            )
        obfuscatedAccountId()?.let { paramsBuilder.setObfuscatedAccountId(it) }
        val result = client.launchBillingFlow(activity, paramsBuilder.build())
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            handlePurchasesUpdated(result, null)
        }
    }

    /** SHA-256 of the signed-in user id (Play's obfuscatedAccountId). */
    private fun obfuscatedAccountId(): String? {
        val userId = AuthStore.userId() ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(userId.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun handlePurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { processPurchase(it) }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _state.value = _state.value.copy(
                    message = "Purchase cancelled. No charge was made."
                )
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                _state.value = _state.value.copy(
                    message = "You already own this plan — restoring it now."
                )
                scope.launch { restorePurchases() }
            }
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> {
                _state.value = _state.value.copy(
                    phase = Phase.UNAVAILABLE,
                    message = "Google Play billing isn't available on this device."
                )
            }
            else -> {
                _state.value = _state.value.copy(
                    message = "Google Play couldn't complete that. Try again."
                )
            }
        }
    }

    private fun processPurchase(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> {
                scope.launch { verifyPurchase(purchase) }
            }
            Purchase.PurchaseState.PENDING -> {
                // Never grant on pending: Premium starts only when
                // Play confirms payment (RTDN + restore will catch it).
                _state.value = _state.value.copy(
                    pending = true,
                    message = "Payment pending — Premium starts when Google confirms your payment."
                )
            }
            else -> { /* unspecified: ignore */ }
        }
    }

    private suspend fun verifyPurchase(purchase: Purchase): Boolean {
        val productId = purchase.products.firstOrNull() ?: return false
        _state.value = _state.value.copy(verifying = true, message = null)
        val ok = when (val r = AuthApi.verifyPlayPurchase(purchase.purchaseToken, productId)) {
            is AuthApi.ApiResult.Success -> {
                Entitlement.refreshEntitlement()
                if (!purchase.isAcknowledged) acknowledge(purchase)
                _state.value = _state.value.copy(
                    pending = false,
                    ownedProductIds = _state.value.ownedProductIds + productId,
                    message = "Premium is on. Thank you!"
                )
                true
            }
            else -> {
                // The purchase is safe with Google; only our
                // verification failed. Restore retries it.
                _state.value = _state.value.copy(
                    message = "Google confirmed your purchase, but we couldn't verify it yet. Tap Restore purchases to try again."
                )
                false
            }
        }
        _state.value = _state.value.copy(verifying = false)
        return ok
    }

    private suspend fun acknowledge(purchase: Purchase) {
        val params = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        suspendCancellableCoroutine { cont ->
            client.acknowledgePurchaseAsync(params) {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }

    // ---------------- restore / owned ----------------

    private suspend fun queryOwned(): List<Purchase> {
        if (!connect()) return emptyList()
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val (result, purchases) = suspendCancellableCoroutine { cont ->
            client.queryPurchasesAsync(params) { billingResult, list ->
                if (cont.isActive) cont.resume(billingResult to list)
            }
        }
        if (result.responseCode != BillingClient.BillingResponseCode.OK) return emptyList()
        return purchases
    }

    private suspend fun checkOwnedPurchases(autoVerify: Boolean) {
        val owned = queryOwned()
        val purchased = owned.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val pending = owned.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        _state.value = _state.value.copy(
            ownedProductIds = purchased.flatMap { it.products }.toSet(),
            pending = pending
        )
        if (autoVerify) {
            purchased.forEach { purchase ->
                if (!purchase.isAcknowledged ||
                    Entitlement.tier() != Entitlement.Tier.PREMIUM
                ) {
                    verifyPurchase(purchase)
                }
            }
        }
    }

    /** Restore purchases: verify every owned subscription server-side. */
    suspend fun restorePurchases(): Int {
        _state.value = _state.value.copy(verifying = true, message = null)
        val owned = queryOwned()
        val purchased = owned.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        var verified = 0
        for (purchase in purchased) {
            if (verifyPurchase(purchase)) verified++
        }
        _state.value = _state.value.copy(
            verifying = false,
            ownedProductIds = purchased.flatMap { it.products }.toSet(),
            pending = owned.any { it.purchaseState == Purchase.PurchaseState.PENDING },
            message = when {
                verified > 0 -> "Premium restored."
                purchased.isEmpty() ->
                    "No previous purchases found on this Google account."
                else -> _state.value.message
            }
        )
        return verified
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun endConnection() {
        try {
            client.endConnection()
        } catch (e: Exception) {
            // Already disconnected; nothing to clean up.
        }
        scope.cancel()
    }

    companion object {
        const val PRODUCT_MONTHLY = "premium_monthly"
        const val PRODUCT_YEARLY = "premium_yearly"
        val PRODUCT_IDS = listOf(PRODUCT_MONTHLY, PRODUCT_YEARLY)
        const val FALLBACK_MONTHLY_PRICE = "₹1,000"
        const val FALLBACK_YEARLY_PRICE = "₹9,999"
        private const val MAX_RECONNECTS = 3
    }
}
