package com.portaloneagency.portaldrop.billing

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
import com.portaloneagency.portaldrop.core.PairedMacStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages the one-time Google Play In-App Purchase ("portaldrop_pro_unlock").
 * Free users get unlimited local Wi-Fi handoff for 1 computer; Pro unlocks
 * zero-tap screenshots, zero-tap 2FA, multi-computer pairing, and E2EE Cloud Relay.
 */
class ProBillingManager(
    context: Context,
    private val store: PairedMacStore,
    private val onStatusMessage: (String) -> Unit
) : PurchasesUpdatedListener {

    companion object {
        const val PRO_PRODUCT_ID = "portaldrop_pro_unlock"
        const val FALLBACK_PRICE_LABEL = "$3.99"
    }

    private val _isProUnlocked = MutableStateFlow(store.isProUnlocked)
    val isProUnlocked: StateFlow<Boolean> = _isProUnlocked.asStateFlow()

    private val _formattedPrice = MutableStateFlow(FALLBACK_PRICE_LABEL)
    val formattedPrice: StateFlow<String> = _formattedPrice.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private var productDetails: ProductDetails? = null

    private val billingClient: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .enableAutoServiceReconnection()
        .build()

    fun start() {
        if (billingClient.isReady) {
            queryProductDetails()
            queryExistingPurchases(notifyIfNotFound = false)
            return
        }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryProductDetails()
                    queryExistingPurchases(notifyIfNotFound = false)
                }
            }

            override fun onBillingServiceDisconnected() {
                // Will reconnect automatically on next resume or purchase tap
            }
        })
    }

    fun refreshEntitlements() {
        if (billingClient.isReady) {
            queryExistingPurchases(notifyIfNotFound = false)
        } else {
            start()
        }
    }

    fun restorePurchases() {
        _isBusy.value = true
        if (billingClient.isReady) {
            queryExistingPurchases(notifyIfNotFound = true)
        } else {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        queryProductDetails()
                        queryExistingPurchases(notifyIfNotFound = true)
                    } else {
                        _isBusy.value = false
                        onStatusMessage("Could not connect to Google Play. Check your connection.")
                    }
                }

                override fun onBillingServiceDisconnected() {
                    _isBusy.value = false
                }
            })
        }
    }

    fun launchPurchaseFlow(activity: Activity) {
        if (_isProUnlocked.value) {
            onStatusMessage("PortalDrop Pro is already unlocked ✓")
            return
        }
        val details = productDetails
        if (billingClient.isReady && details != null) {
            val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
                .build()
            val flowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(productParams))
                .build()
            val launchResult = billingClient.launchBillingFlow(activity, flowParams)
            if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
                onStatusMessage("Google Play checkout unavailable (${launchResult.debugMessage.ifBlank { "try again" }})")
            }
            return
        }

        _isBusy.value = true
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryProductDetails { loaded ->
                        _isBusy.value = false
                        if (loaded != null) {
                            activity.runOnUiThread {
                                val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                                    .setProductDetails(loaded)
                                    .build()
                                val flowParams = BillingFlowParams.newBuilder()
                                    .setProductDetailsParamsList(listOf(productParams))
                                    .build()
                                billingClient.launchBillingFlow(activity, flowParams)
                            }
                        } else {
                            onStatusMessage("Pro unlock product is not live on Google Play yet.")
                        }
                    }
                } else {
                    _isBusy.value = false
                    onStatusMessage("Google Play Billing is unavailable on this device.")
                }
            }

            override fun onBillingServiceDisconnected() {
                _isBusy.value = false
            }
        })
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { handlePurchase(it, announce = true) }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                unlockProLocally()
                onStatusMessage("PortalDrop Pro restored ✓")
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                // Silent dismiss on user cancel
            }
            else -> {
                onStatusMessage("Purchase did not complete (${result.debugMessage.ifBlank { "code ${result.responseCode}" }})")
            }
        }
    }

    private fun queryProductDetails(onLoaded: ((ProductDetails?) -> Unit)? = null) {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRO_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        billingClient.queryProductDetailsAsync(params) { result, queryResult ->
            val details = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                queryResult.productDetailsList.firstOrNull { it.productId == PRO_PRODUCT_ID }
            } else {
                null
            }
            if (details != null) {
                productDetails = details
                details.oneTimePurchaseOfferDetails?.formattedPrice?.let { price ->
                    _formattedPrice.value = price
                }
            }
            onLoaded?.invoke(details)
        }
    }

    private fun queryExistingPurchases(notifyIfNotFound: Boolean) {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        billingClient.queryPurchasesAsync(params) { result, purchases ->
            _isBusy.value = false
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                if (notifyIfNotFound) {
                    onStatusMessage("Could not verify purchases right now.")
                }
                return@queryPurchasesAsync
            }

            val proPurchase = purchases.firstOrNull { purchase ->
                purchase.products.contains(PRO_PRODUCT_ID) &&
                    purchase.purchaseState == Purchase.PurchaseState.PURCHASED
            }

            if (proPurchase != null) {
                handlePurchase(proPurchase, announce = notifyIfNotFound)
            } else if (!com.portaloneagency.portaldrop.BuildConfig.OPEN_TESTING_UNLOCK_PRO) {
                // Only revoke if Play Billing confirmed a clean empty list
                store.isProUnlocked = false
                _isProUnlocked.value = false
                if (notifyIfNotFound) {
                    onStatusMessage("No previous PortalDrop Pro purchase found for this Google account.")
                }
            }
        }
    }

    private fun handlePurchase(purchase: Purchase, announce: Boolean) {
        if (!purchase.products.contains(PRO_PRODUCT_ID)) return

        when (purchase.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> {
                unlockProLocally()
                if (!purchase.isAcknowledged) {
                    val ackParams = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(purchase.purchaseToken)
                        .build()
                    billingClient.acknowledgePurchase(ackParams) { ackResult ->
                        if (ackResult.responseCode == BillingClient.BillingResponseCode.OK && announce) {
                            onStatusMessage("PortalDrop Pro unlocked ✓")
                        }
                    }
                } else if (announce) {
                    onStatusMessage("PortalDrop Pro unlocked ✓")
                }
            }
            Purchase.PurchaseState.PENDING -> {
                onStatusMessage("Purchase pending — Pro will unlock automatically once payment clears.")
            }
            else -> Unit
        }
    }

    private fun unlockProLocally() {
        store.isProUnlocked = true
        _isProUnlocked.value = true
    }

    fun endConnection() {
        if (billingClient.isReady) {
            billingClient.endConnection()
        }
    }
}
