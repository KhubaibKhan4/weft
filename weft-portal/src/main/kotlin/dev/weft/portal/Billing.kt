package dev.weft.portal

import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.net.http.*
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** Server-owned Stripe prices. No checkout parameters or customer IDs come from the browser. */
public class StripeBilling internal constructor(
    private val prices: Map<String,String>,
    private val request: suspend (String,Map<String,String>,String?) -> JsonObject
) {
    public constructor(key: String, pro: String, team: String) : this(mapOf("Pro" to pro, "Team" to team), transport(key))
    init {
        require(prices.values.distinct().size == prices.size && prices.values.all { it.matches(Regex("price_[A-Za-z0-9]+")) })
    }

    @Serializable
    private data class Link(val user: String, val customer: String = "", val pending: String = "", val tier: String = "", val session: String = "")
    internal data class Status(val plan: String, val state: String, val linked: Boolean, val ending: Boolean = false) {
        val occupied get() = state != "free"
    }
    private val cache = ConcurrentHashMap<String,Pair<Long,Status>>()
    private fun link(row: PortalStore.Record) = Json.decodeFromString<Link>(row.data)

    internal suspend fun status(portal: Portal, email: String, refresh: Boolean = false): Status {
        val row = portal.store.get("billing",email) ?: return Status("Free","free",false)
        val customer = link(row).customer
        if (customer.isEmpty()) return Status("Free","free",false)
        if (!refresh) cache[customer]?.takeIf { portal.clock() - it.first in 0..59_999 }?.let { return it.second }
        val data = request("subscriptions?customer=$customer&status=all&limit=100",emptyMap(),null)
        if (data.text("has_more") == "true") refuse(503,"Please contact support to verify your subscriptions.")
        val subscriptions = data.getValue("data").jsonArray.map { it.jsonObject }
            .filter { it.text("status") !in setOf("canceled","incomplete_expired") }
        val result = (subscriptions.find { it.text("status") == "active" } ?: subscriptions.firstOrNull())?.let { subscription ->
            val item = subscription.getValue("items").jsonObject.getValue("data").jsonArray.singleOrNull()?.jsonObject
            val price = item?.get("price")?.jsonObject?.text("id")
            val tier = prices.entries.find { it.value == price }?.key
            val state = subscription.text("status")
            Status(if (state == "active" && tier != null) tier else "Free",state,true,
                subscription.text("cancel_at_period_end") == "true")
        } ?: Status("Free","free",true)
        if (cache.size > 5000) cache.clear()
        cache[customer] = portal.clock() to result
        return result
    }

    internal suspend fun checkout(portal: Portal, me: Account, tier: String): String {
        val price = prices[tier] ?: refuse(400,"Choose a paid plan.")
        val config = request("prices/$price",emptyMap(),null)
        val recurring = config["recurring"] as? JsonObject
        if (config.text("active") != "true" || config.text("currency") != "usd" ||
            config.text("unit_amount") != amounts.getValue(tier).toString() ||
            recurring?.text("interval") != "month" || recurring.text("interval_count") != "1" ||
            recurring.text("usage_type") != "licensed") refuse(503,"The configured Stripe price does not match this plan.")
        val email = me.email
        val store = portal.store
        if (store.get("billing",email) == null) store.put("billing",email,0,Json.encodeToString(Link(Accounts.secret())))
        repeat(6) {
            val row = store.get("billing",email) ?: refuse(409,"Please retry checkout.")
            val current = link(row)
            suspend fun save(next: Link) = store.put("billing",email,row.version,Json.encodeToString(next))
            if (current.customer.isEmpty()) {
                val customer = request("customers",mapOf("email" to email),"customer-" + current.user).text("id")
                if (!customer.matches(Regex("cus_[A-Za-z0-9]+"))) refuse(502,"Customer creation failed.")
                save(current.copy(customer = customer))
                return@repeat
            }
            if (status(portal,email,true).occupied) refuse(409,"Manage your existing subscription in Billing.")
            if (current.pending.isEmpty()) {
                save(current.copy(pending = Accounts.secret(),tier = tier))
                return@repeat
            }
            val params = mapOf("customer" to current.customer,"mode" to "subscription",
                "line_items[0][price]" to prices.getValue(current.tier),"line_items[0][quantity]" to "1",
                "success_url" to portal.url + "/#/account/billing/return",
                "cancel_url" to portal.url + "/#/pricing")
            if (current.session.isEmpty()) {
                val created = request("checkout/sessions",params,"checkout-" + current.pending)
                val id = created.text("id")
                if (!id.startsWith("cs_")) refuse(502,"Checkout session unavailable.")
                save(current.copy(session = id))
                return@repeat
            }
            val session = request("checkout/sessions/" + current.session,emptyMap(),null)
            when (session.text("status")) {
                "open" -> {
                    if (current.tier == tier) return redirect(session,"checkout.stripe.com")
                    request("checkout/sessions/" + session.text("id") + "/expire",mapOf("expand[]" to "customer"),null)
                }
                "expired" -> Unit
                "complete" -> {
                    if (status(portal,email,true).occupied) refuse(409,"Manage your existing subscription in Billing.")
                }
                else -> refuse(409,"Refresh Billing before retrying.")
            }
            save(current.copy(pending = "", tier = "", session = ""))
        }
        refuse(409,"Checkout changed. Please retry.")
    }

    internal suspend fun canDelete(portal: Portal,email: String) {
        val record = portal.store.get("billing",email) ?: return
        val link = link(record)
        if (status(portal,email,true).occupied) refuse(409,"Cancel your subscription and wait for it to end before deleting this account.")
        if (link.pending.isNotEmpty() && (link.session.isEmpty() ||
            request("checkout/sessions/" + link.session,emptyMap(),null).text("status") == "open"))
            refuse(409,"Wait for your checkout link to expire before deleting this account.")
    }

    internal suspend fun customerId(portal: Portal, email: String): String? =
        portal.store.get("billing", email)?.let(::link)?.customer?.takeIf { it.matches(Regex("cus_[A-Za-z0-9]+")) }

    internal suspend fun manage(portal: Portal,email: String): String {
        val customer = portal.store.get("billing",email)?.let(::link)?.customer.orEmpty()
        if (customer.isEmpty()) refuse(404,"No billing account yet.")
        val data = request("billing_portal/sessions",mapOf("customer" to customer,
            "return_url" to portal.url + "/#/account/billing/return"),null)
        return redirect(data,"billing.stripe.com")
    }

    private fun redirect(data: JsonObject,host: String): String {
        val target = data.text("url")
        if (!target.startsWith("https://$host/")) refuse(502,"Unexpected Stripe destination.")
        return target
    }

    private companion object {
        val amounts = mapOf("Pro" to 1900, "Team" to 10000)
        val http by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build() }
        fun transport(key: String): suspend (String,Map<String,String>,String?) -> JsonObject {
            require(key.isNotBlank())
            return { path,params,idempotency ->
                withContext(Dispatchers.IO) {
                    try {
                        val req = HttpRequest.newBuilder(URI("https://api.stripe.com/v1/$path"))
                            .timeout(Duration.ofSeconds(12)).header("Authorization","Bearer $key")
                        if (idempotency != null) req.header("Idempotency-Key",idempotency)
                        if (params.isNotEmpty()) {
                            fun enc(s:String) = URLEncoder.encode(s,Charsets.UTF_8)
                            val form = params.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
                            req.header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form))
                        }
                        val response = http.send(req.build(),HttpResponse.BodyHandlers.ofString())
                        check(response.statusCode() in 200..299)
                        Json.parseToJsonElement(response.body()).jsonObject
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { refuse(503,"Stripe is unavailable. Check your billing status before retrying.") }
                }
            }
        }
    }
}

internal fun planLimit(plan: String): Int = when(plan) {
    "Free" -> 1
    "Pro" -> 10
    "Team" -> 50
    else -> refuse(503,"Cannot confirm your plan right now.")
}
internal fun projectLimit(limit: Int): Nothing = refuse(409,"The owner’s plan allows $limit open project(s). Close one or upgrade under Billing.")
