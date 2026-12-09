package com.audiobook.reader.support

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One tip size: a consumable in-app product, so the same tip can be given again. */
data class Tip(val id: String, val emoji: String, val label: String, val price: String, val details: ProductDetails)

sealed interface TipsState {
    data object Loading : TipsState
    data class Ready(val tips: List<Tip>) : TipsState
    data class Unavailable(val reason: String) : TipsState
}

/**
 * Tips ("buy me a coffee") through Google Play Billing. The products are created in Play Console
 * (Monetize → In-app products) with the ids in [PRODUCTS]; prices and currencies come from Play.
 * Every tip is consumed right after purchase: it unlocks nothing, it is just a thank-you.
 */
object Tips {
    /** Product id → emoji and label, smallest first. Create these in Play Console. */
    val PRODUCTS = linkedMapOf(
        "tip_coffee" to ("☕" to "A coffee"),
        "tip_coffee_cake" to ("🍰" to "Coffee and cake"),
        "tip_lunch" to ("🍝" to "Lunch"),
    )

    private const val TAG = "Tips"
    private lateinit var ctx: Context
    private var client: BillingClient? = null
    private val _state = MutableStateFlow<TipsState>(TipsState.Loading)
    val state: StateFlow<TipsState> = _state

    /** Set after a tip went through; the UI shows a thank-you and clears it. */
    private val _thanks = MutableStateFlow(false)
    val thanks: StateFlow<Boolean> = _thanks
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun init(context: Context) {
        ctx = context.applicationContext
    }

    /** Connects to Play (if needed) and loads the tips with their local prices. */
    fun load() {
        val c = client ?: BillingClient.newBuilder(ctx)
            .setListener { result, purchases -> onPurchases(result, purchases) }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
            .also { client = it }
        if (c.isReady) { queryProducts(c); return }
        _state.value = TipsState.Loading
        c.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode != BillingResponseCode.OK) {
                    _state.value = TipsState.Unavailable(unavailableText(result))
                    return
                }
                queryProducts(c)
                consumeLeftovers(c)
            }

            override fun onBillingServiceDisconnected() {}
        })
    }

    private fun queryProducts(c: BillingClient) {
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            PRODUCTS.keys.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(ProductType.INAPP).build() }
        ).build()
        c.queryProductDetailsAsync(params) { result, details ->
            if (result.responseCode != BillingResponseCode.OK) {
                _state.value = TipsState.Unavailable(unavailableText(result))
                return@queryProductDetailsAsync
            }
            val byId = details.productDetailsList.associateBy { it.productId }
            val tips = PRODUCTS.mapNotNull { (id, look) ->
                val d = byId[id] ?: return@mapNotNull null
                val price = d.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice
                    ?: d.oneTimePurchaseOfferDetails?.formattedPrice ?: return@mapNotNull null
                Tip(id, look.first, look.second, price, d)
            }
            _state.value = if (tips.isEmpty()) TipsState.Unavailable("Tips are not set up for this version of the app yet.") else TipsState.Ready(tips)
        }
    }

    fun buy(activity: Activity, tip: Tip) {
        val c = client ?: return
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(tip.details).build())
        ).build()
        val r = c.launchBillingFlow(activity, params)
        if (r.responseCode != BillingResponseCode.OK && r.responseCode != BillingResponseCode.USER_CANCELED) {
            _message.value = "Google Play could not start the payment (${r.debugMessage.ifEmpty { "code ${r.responseCode}" }})."
        }
    }

    private fun onPurchases(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> purchases.orEmpty().forEach { handle(it) }
            BillingResponseCode.USER_CANCELED -> {}
            BillingResponseCode.ITEM_ALREADY_OWNED -> client?.let { consumeLeftovers(it) }
            else -> _message.value = "The payment did not go through (${result.debugMessage.ifEmpty { "code ${result.responseCode}" }})."
        }
    }

    private fun handle(p: Purchase) {
        when (p.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> consume(p, thank = true)
            Purchase.PurchaseState.PENDING -> _message.value = "Thank you! Your tip will go through once the payment is confirmed."
            else -> {}
        }
    }

    /** Consuming finishes the purchase (Play refunds unfinished ones after 3 days) and allows tipping again. */
    private fun consume(p: Purchase, thank: Boolean) {
        val c = client ?: return
        c.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r, _ ->
            if (r.responseCode == BillingResponseCode.OK) {
                if (thank) _thanks.value = true
            } else {
                Log.w(TAG, "consume failed: ${r.responseCode} ${r.debugMessage}")
            }
        }
    }

    /** Tips paid while the app was closed (or pending ones that completed later). */
    private fun consumeLeftovers(c: BillingClient) {
        c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(ProductType.INAPP).build()) { r, list ->
            if (r.responseCode == BillingResponseCode.OK) {
                list.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { consume(it, thank = true) }
            }
        }
    }

    private fun unavailableText(r: BillingResult) = when (r.responseCode) {
        BillingResponseCode.BILLING_UNAVAILABLE, BillingResponseCode.FEATURE_NOT_SUPPORTED ->
            "Tips need the Google Play Store app and a Google account on this phone."
        BillingResponseCode.SERVICE_UNAVAILABLE, BillingResponseCode.NETWORK_ERROR, BillingResponseCode.SERVICE_DISCONNECTED ->
            "Google Play can't be reached right now. Check the internet connection and try again."
        else -> "Tips are not available right now (${r.responseCode})."
    }

    fun clearThanks() { _thanks.value = false }
    fun clearMessage() { _message.value = null }
}
