package com.superbizz.alarmnote.billing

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
import com.superbizz.alarmnote.data.prefs.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BillingUiState(
    val isConnected: Boolean = false,
    val formattedPrice: String = TrialPolicy.PRO_DISPLAY_PRICE,
    val isPurchasePending: Boolean = false,
    val statusMessage: String? = null
)

/**
 * Native Google Play Billing wrapper for the $2/year Pro subscription ("superbizz_pro_yearly").
 * No serial keys needed — purchases tie directly to the user's Google Account.
 */
class PlayBillingManager(
    context: Context,
    private val prefs: AppPreferences
) : PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private var productDetails: ProductDetails? = null

    private val _uiState = MutableStateFlow(BillingUiState())
    val uiState: StateFlow<BillingUiState> = _uiState.asStateFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    fun connectAndVerify() {
        if (billingClient.isReady) {
            queryProductDetails()
            restorePurchases()
            return
        }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    _uiState.value = _uiState.value.copy(isConnected = true)
                    queryProductDetails()
                    restorePurchases()
                } else {
                    _uiState.value = _uiState.value.copy(
                        isConnected = false,
                        statusMessage = "Google Play Billing unavailable offline; cached license active."
                    )
                }
            }

            override fun onBillingServiceDisconnected() {
                _uiState.value = _uiState.value.copy(isConnected = false)
            }
        })
    }

    private fun queryProductDetails() {
        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(TrialPolicy.PRO_YEARLY_PRODUCT_ID)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, queryProductDetailsResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = queryProductDetailsResult.productDetailsList.firstOrNull()
                productDetails = details
                val offerPrice = details?.subscriptionOfferDetails
                    ?.firstOrNull()
                    ?.pricingPhases
                    ?.pricingPhaseList
                    ?.firstOrNull()
                    ?.formattedPrice
                if (!offerPrice.isNullOrBlank()) {
                    _uiState.value = _uiState.value.copy(formattedPrice = "$offerPrice / year")
                }
            }
        }
    }

    fun restorePurchases() {
        if (!billingClient.isReady) {
            connectAndVerify()
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                processPurchases(purchases, userTriggered = true)
            }
        }
    }

    fun launchYearlySubscription(activity: Activity) {
        if (!billingClient.isReady) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Connecting to Google Play Store... please try again in a moment."
            )
            connectAndVerify()
            return
        }
        val details = productDetails
        val offerToken = details?.subscriptionOfferDetails?.firstOrNull()?.offerToken
        if (details == null || offerToken.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Store subscription '${TrialPolicy.PRO_YEARLY_PRODUCT_ID}' is not active in Play Console yet."
            )
            return
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        billingClient.launchBillingFlow(activity, flowParams)
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (!purchases.isNullOrEmpty()) {
                    processPurchases(purchases, userTriggered = true)
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _uiState.value = _uiState.value.copy(
                    isPurchasePending = false,
                    statusMessage = "Purchase cancelled."
                )
            }
            else -> {
                _uiState.value = _uiState.value.copy(
                    isPurchasePending = false,
                    statusMessage = "Play Store notice: ${result.debugMessage}"
                )
            }
        }
    }

    private fun processPurchases(purchases: List<Purchase>, userTriggered: Boolean) {
        val activeProPurchase = purchases.firstOrNull { purchase ->
            purchase.products.contains(TrialPolicy.PRO_YEARLY_PRODUCT_ID) &&
                purchase.purchaseState == Purchase.PurchaseState.PURCHASED
        }

        val pendingPro = purchases.any { purchase ->
            purchase.products.contains(TrialPolicy.PRO_YEARLY_PRODUCT_ID) &&
                purchase.purchaseState == Purchase.PurchaseState.PENDING
        }

        if (activeProPurchase != null) {
            prefs.setProSubscriptionStatus(true)
            if (!activeProPurchase.isAcknowledged) {
                val ackParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(activeProPurchase.purchaseToken)
                    .build()
                billingClient.acknowledgePurchase(ackParams) { }
            }
            _uiState.value = _uiState.value.copy(
                isPurchasePending = false,
                statusMessage = "Superbizz Pro is active!"
            )
        } else {
            prefs.setProSubscriptionStatus(false)
            _uiState.value = _uiState.value.copy(
                isPurchasePending = pendingPro,
                statusMessage = when {
                    pendingPro -> "Payment pending confirmation from Google Play."
                    userTriggered -> "No active yearly subscription found for this Google account."
                    else -> _uiState.value.statusMessage
                }
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.value = _uiState.value.copy(statusMessage = null)
    }

    fun endConnection() {
        billingClient.endConnection()
    }
}
