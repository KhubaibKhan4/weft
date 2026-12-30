package dev.weft.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** What only the app itself can do. Leave out what it does not use: the actions that need it then fail with a clear message. */
public class DeviceServices(
    /** For the actions `purchase`, `restorePurchases` and `loadProducts`. */
    public val purchases: Purchases? = null,
    /** For the actions `schedule` and `cancelSchedule`. */
    public val scheduler: Scheduler? = null,
    /** Encrypted storage for the `secure` paths of a document, such as `androidSecureStorage(context)` or `KeychainStorage()`. */
    public val secureStorage: Storage? = null,
)

/** Something to buy. [price] is ready to show, such as `4,99 €`. */
@Serializable
public data class Product(val id: String, val title: String, val price: String, val description: String = "", val subscription: Boolean = false)

/** [token] proves the purchase to your server. Never unlock something valuable without checking it there. */
public data class Purchase(val product: String, val status: Status, val token: String = "") {
    public enum class Status {
        Bought,
        /** Paid later, for example in cash, or on a web page whose result only your server learns. */
        Pending,
        Cancelled,
    }
}

/** A store, or a payment service. */
public interface Purchases {
    public suspend fun products(ids: List<String>): List<Product>
    /** Shows the store's dialog. Throws a [WeftException] if it fails, but not if the person closes it. */
    public suspend fun buy(product: String): Purchase
    /** The products this person owns now. */
    public suspend fun owned(): List<Purchase>
}

/** A reminder that shows a notification, or with [work] a job without one. */
@Serializable
public data class ScheduledTask(
    val id: String,
    /** Epoch milliseconds. */
    val at: Long,
    val title: String = "",
    val text: String = "",
    /** Repeats after this time. Android allows no less than 15 minutes for work. */
    val everyMs: Long? = null,
    /** The screen a tap on the notification opens. */
    val route: String? = null,
    /** Name of a job that the app registered. */
    val work: String? = null,
    /** On the minute, such as an alarm clock. Otherwise the system may wait a little to save power. */
    val exact: Boolean = false,
    /** Work waits for a network. */
    val network: Boolean = false,
    /** Work waits for a charger. */
    val charging: Boolean = false,
)

/** Runs [ScheduledTask]s, also while the app is closed. A task replaces the one with the same id. */
public interface Scheduler {
    public suspend fun schedule(task: ScheduledTask)
    public suspend fun cancel(id: String)
}

/** A product and the web page where people pay for it, such as a Stripe Payment Link. */
@Serializable
public data class PaymentLink(val product: Product, val url: String)

/**
 * Sells through web pages, for example with Stripe. The app only learns that the page was opened: your server hears from the payment service,
 * and [owned] asks your server. App Store and Google Play ask for their own payments for most digital goods, so check their rules first.
 */
public class PaymentLinks(
    links: List<PaymentLink>,
    /** Adds something that tells your server who pays, such as `client_reference_id` for Stripe. */
    private val prepare: (url: String) -> String = { it },
    private val owned: suspend () -> List<Purchase> = { emptyList() },
    /** Opens the page, such as with `LocalUriHandler`. */
    private val open: suspend (url: String) -> Unit,
) : Purchases {
    private val links = links.associateBy { it.product.id }
    init { links.forEach { require(it.url.startsWith("https://")) { "A payment page has to begin with https://" } } }
    override suspend fun products(ids: List<String>): List<Product> = ids.mapNotNull { links[it]?.product }
    override suspend fun buy(product: String): Purchase { open(prepare((links[product] ?: throw WeftException("There is no product '$product'")).url)); return Purchase(product, Purchase.Status.Pending) }
    override suspend fun owned(): List<Purchase> = owned.invoke()
}

/** What a project sells, and through whom on each platform. It comes from the portal's **Payments** page and holds nothing secret. */
@Serializable
public data class PaymentSettings(
    /** `android`, `ios`, `desktop` or `web`, to `GooglePlay`, `RevenueCat` or `Stripe`. */
    val use: Map<String, String> = emptyMap(),
    /** Ids at Google Play and RevenueCat. */
    val products: List<String> = emptyList(),
    /** The public key for each platform. */
    val revenueCat: Map<String, String> = emptyMap(),
    val stripe: List<PaymentLink> = emptyList(),
)

/** Runs tasks while the app is open. On the web and on desktops nothing else can, without a server that sends push messages. */
public class OpenAppScheduler(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    /** Shows the reminder or does the work. */
    private val run: suspend (ScheduledTask) -> Unit,
) : Scheduler {
    private val waiting = mutableMapOf<String, kotlinx.coroutines.Job>()
    override suspend fun schedule(task: ScheduledTask) {
        waiting.remove(task.id)?.cancel()
        waiting[task.id] = scope.launch {
            var at = task.at
            while (true) {
                while (clock() < at) delay((at - clock()).coerceAtMost(60_000)) // a computer that slept is late, not wrong
                try { run(task) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
                val every = task.everyMs?.takeIf { it > 0 } ?: break; at += ((clock() - at) / every + 1) * every
            }
        }
    }
    override suspend fun cancel(id: String) { waiting.remove(id)?.cancel() }
}
