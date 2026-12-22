package sample.server

import dev.weft.core.Document
import dev.weft.server.LiveDocuments
import sample.*

/** The shop's data, kept in memory. Every change publishes the screens again; clients receive only the difference. */
class Shop(val live: LiveDocuments = LiveDocuments()) {
    data class Order(val id: Int, val cart: Map<String, Int>, val total: Double)

    private var items = STOCK
    private var sale = 0
    private val replies = object : LinkedHashMap<String, Any>() { override fun removeEldestEntry(eldest: Map.Entry<String, Any>) = size > 10_000 }
    private val placed = mutableListOf<Order>()
    val orders: List<Order> @Synchronized get() = placed.toList()
    val stock: List<Item> @Synchronized get() = items

    init { publish() }

    private fun publish() { screens(items, sale).forEach { live.publish(it, push = if (it.id == "shop") setOf("items") else emptySet()) } }

    /** Runs [work] once per idempotency key, so a request replayed after a lost reply has no second effect. */
    @Suppress("UNCHECKED_CAST")
    @Synchronized private fun <T : Any> once(key: String?, work: () -> T): T = if (key == null) work() else replies.getOrPut(key, work) as T

    @Synchronized fun like(id: String, key: String?): Int? {
        if (items.none { it.id == id }) return null
        return once("like:$id:$key".takeIf { key != null }) {
            items = items.map { if (it.id == id) it.copy(likes = it.likes + 1) else it }
            publish()
            items.first { it.id == id }.likes
        }
    }

    /** Works out the total itself. A price from the client is never trusted. Returns null for an invalid cart.
     * A real shop would also refuse when the total differs from the one the user saw, since an order can wait offline. */
    @Synchronized fun order(cart: Map<String, Int>, key: String?): Order? {
        val wanted = cart.filterValues { it != 0 }
        if (wanted.isEmpty() || wanted.any { (id, n) -> n !in 1..9 || items.none { it.id == id } }) return null
        return once("order:$key".takeIf { key != null }) {
            Order(placed.size + 1, wanted, wanted.entries.sumOf { (id, n) -> items.first { it.id == id }.price * (100 - sale) / 100 * n }).also { placed += it }
        }
    }

    @Synchronized fun startSale(percent: Int) { sale = percent.coerceIn(0, 90); publish() }
}
