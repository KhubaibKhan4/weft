package dev.weft.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.*
import dev.weft.core.*
import dev.weft.core.Purchase
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlin.coroutines.resume

/**
 * Sells through Google Play. The products have to exist in the Play Console, and the app has to come from Google Play or be signed the same way.
 *
 * Google gives the money back if a purchase is not confirmed within three days. By default the app confirms it at once. Better, let your server
 * check the token and confirm it, and return whether it did from [confirm].
 */
public class PlayPurchases(
    context: Context,
    /** The activity in front, on which Google Play shows its sheet. */
    private val activity: () -> Activity?,
    /** Products people can buy again and again, such as coins. */
    private val consumable: Set<String> = emptySet(),
    /** True if your server already confirmed this purchase, false to let the app do it. Throw to leave it unconfirmed. */
    private val confirm: suspend (Purchase) -> Boolean = { false },
) : Purchases {
    private val buying = Mutex(); private val connecting = Mutex()
    @Volatile private var answer: CompletableDeferred<Pair<BillingResult, List<com.android.billingclient.api.Purchase>>>? = null
    private val client = BillingClient.newBuilder(context.applicationContext)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()).enableAutoServiceReconnection()
        .setListener { result, purchases -> answer?.complete(result to purchases.orEmpty()) }.build()

    private suspend fun ready() = connecting.withLock {
        if (client.isReady) return@withLock
        val result = suspendCancellableCoroutine { c ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) { if (c.isActive) c.resume(result) }
                override fun onBillingServiceDisconnected() { }
            })
        }
        check(result)
    }
    private fun check(result: BillingResult) {
        if (result.responseCode == BillingClient.BillingResponseCode.OK) return
        throw WeftException(when (result.responseCode) {
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> "Google Play cannot sell anything on this phone"
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE, BillingClient.BillingResponseCode.NETWORK_ERROR, BillingClient.BillingResponseCode.SERVICE_DISCONNECTED -> "Google Play cannot be reached"
            BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> "This is not for sale here"
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> "You already own this"
            else -> "Google Play answered ${result.responseCode}"
        })
    }

    private suspend fun details(ids: List<String>): List<ProductDetails> {
        ready(); val found = mutableListOf<ProductDetails>()
        // Google Play does not mix the two kinds in one question.
        for (type in listOf(BillingClient.ProductType.INAPP, BillingClient.ProductType.SUBS)) {
            val left = ids - found.map { it.productId }.toSet(); if (left.isEmpty()) break
            val ask = QueryProductDetailsParams.newBuilder().setProductList(left.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build() }).build()
            val (result, all) = suspendCancellableCoroutine { c -> client.queryProductDetailsAsync(ask) { r, d -> if (c.isActive) c.resume(r to d.productDetailsList) } }
            check(result); found += all
        }
        return found
    }

    override suspend fun products(ids: List<String>): List<Product> {
        if (ids.isEmpty()) return emptyList(); val all = details(ids).associateBy { it.productId }
        return ids.mapNotNull { id -> all[id]?.let { d -> Product(d.productId, d.name, d.price(), d.description, d.productType == BillingClient.ProductType.SUBS) } }
    }
    private fun ProductDetails.price() = oneTimePurchaseOfferDetails?.formattedPrice ?: subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice.orEmpty()

    override suspend fun buy(product: String): Purchase = buying.withLock {
        val d = details(listOf(product)).firstOrNull() ?: throw WeftException("Google Play does not know '$product'")
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).apply { d.subscriptionOfferDetails?.firstOrNull()?.let { setOfferToken(it.offerToken) } }.build()
        val wait = CompletableDeferred<Pair<BillingResult, List<com.android.billingclient.api.Purchase>>>(); answer = wait
        try {
            val shown = withContext(Dispatchers.Main) { client.launchBillingFlow(activity() ?: throw WeftException("The app is not in front"), BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item)).build()) }
            check(shown); val (result, all) = wait.await()
            if (result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) return@withLock Purchase(product, Purchase.Status.Cancelled)
            check(result); val bought = all.firstOrNull { product in it.products } ?: throw WeftException("Google Play did not say what was bought")
            settle(bought, product)
        } finally { answer = null }
    }

    private suspend fun settle(p: com.android.billingclient.api.Purchase, product: String): Purchase {
        val done = p.purchaseState == com.android.billingclient.api.Purchase.PurchaseState.PURCHASED
        val mine = Purchase(product, if (done) Purchase.Status.Bought else Purchase.Status.Pending, p.purchaseToken); if (!done) return mine
        val once = product in consumable; if (p.isAcknowledged && !once || confirm(mine)) return mine
        check(suspendCancellableCoroutine { c ->
            if (once) client.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r, _ -> if (c.isActive) c.resume(r) }
            else client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r -> if (c.isActive) c.resume(r) }
        })
        return mine
    }

    /** Also confirms what was paid while the app was closed, so call it when the app starts. */
    override suspend fun owned(): List<Purchase> {
        ready(); val all = mutableListOf<Purchase>()
        for (type in listOf(BillingClient.ProductType.INAPP, BillingClient.ProductType.SUBS)) {
            val (result, found) = suspendCancellableCoroutine { c -> client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { r, p -> if (c.isActive) c.resume(r to p) } }
            check(result); for (p in found) for (id in p.products) all += settle(p, id)
        }
        return all
    }
}
