package dev.weft.revenuecat

import com.revenuecat.purchases.kmp.Purchases as Store
import com.revenuecat.purchases.kmp.PurchasesConfiguration
import com.revenuecat.purchases.kmp.models.*
import dev.weft.core.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.*

/**
 * Sells through RevenueCat, which talks to the App Store and Google Play. [apiKey] is the public key of this platform. It begins with `appl_` or
 * `goog_`. A key that begins with `sk_` is secret and must never be in an app.
 */
public class RevenueCatPurchases(apiKey: String, /** Your own id for this person, or null for an anonymous one. */ userId: String? = null) : Purchases {
    init {
        require(!apiKey.startsWith("sk_")) { "This is the secret key. Use the public one." }
        if (!Store.isConfigured) Store.configure(PurchasesConfiguration(apiKey) { appUserId = userId })
    }
    private val store get() = Store.sharedInstance
    private suspend fun find(ids: List<String>): List<StoreProduct> = suspendCancellableCoroutine { c -> store.getProducts(ids, onError = { c.fail(it) }, onSuccess = { if (c.isActive) c.resume(it) }) }

    override suspend fun products(ids: List<String>): List<Product> {
        if (ids.isEmpty()) return emptyList(); val all = find(ids)
        return ids.mapNotNull { id -> all.find { it.id == id || it.id.substringBefore(':') == id }?.let { Product(id, it.title, it.price.formatted, it.localizedDescription.orEmpty(), it.type == ProductType.SUBS) } }
    }
    override suspend fun buy(product: String): Purchase {
        val item = find(listOf(product)).firstOrNull() ?: throw WeftException("The store does not know '$product'")
        return suspendCancellableCoroutine { c ->
            store.purchase(item, onError = { error, cancelled ->
                if (!c.isActive) Unit
                else if (cancelled) c.resume(Purchase(product, Purchase.Status.Cancelled))
                else if (error.code == PurchasesErrorCode.PaymentPendingError) c.resume(Purchase(product, Purchase.Status.Pending))
                else c.fail(error)
            }, onSuccess = { bought, _ -> if (c.isActive) c.resume(Purchase(product, Purchase.Status.Bought, bought.transactionId.orEmpty())) })
        }
    }
    override suspend fun owned(): List<Purchase> = suspendCancellableCoroutine { c ->
        store.restorePurchases(onError = { c.fail(it) }, onSuccess = { info -> if (c.isActive) c.resume((info.activeSubscriptions.map { it.substringBefore(':') } + info.nonSubscriptionTransactions.map { it.productIdentifier }).distinct().map { Purchase(it, Purchase.Status.Bought) }) })
    }
    private fun kotlinx.coroutines.CancellableContinuation<*>.fail(error: PurchasesError) { if (isActive) resumeWithException(WeftException(error.message)) }
}
