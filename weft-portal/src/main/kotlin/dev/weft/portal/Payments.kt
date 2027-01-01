package dev.weft.portal

import dev.weft.core.*
import kotlinx.serialization.json.*
import java.net.URI

private val ID = Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,199}"); private val SERVICES = setOf("GooglePlay", "RevenueCat", "Stripe")

internal suspend fun Portal.payments(app: App): PaymentSettings? = store.get("payments", app.id)?.let { WeftJson.decodeFromString(PaymentSettings.serializer(), it.data) }

/** Every copy of the app gets these, so nothing secret may be in them. */
internal suspend fun Portal.savePayments(app: App, body: JsonObject, sandbox: Boolean = false): PaymentSettings {
    val next = try { WeftJson.decodeFromJsonElement(PaymentSettings.serializer(), body) } catch (_: IllegalArgumentException) { refuse(422, "These are not payment settings.") }
    val secret = Regex("\\b(sk|rk|whsec)_"); if (secret.containsMatchIn(body.toString())) refuse(422, "This is a secret key. It must never be in an app. Use the public one, and make a new secret key if this one was shared.")
    for ((platform, service) in next.use) {
        if (service !in SERVICES || platform !in setOf("android", "ios", "desktop", "web")) refuse(422, "Choose a service.")
        if (service == "GooglePlay" && platform != "android") refuse(422, "Google Play only sells on Android."); if (service == "RevenueCat" && platform !in setOf("android", "ios")) refuse(422, "Weft uses RevenueCat on Android and iOS only.")
        if (service == "RevenueCat" && next.revenueCat[platform].isNullOrEmpty()) refuse(422, "RevenueCat needs its public key for ${if (platform == "ios") "iOS" else "Android"}.")
    }
    for ((platform, key) in next.revenueCat) if (platform !in setOf("android", "ios") || !Regex("(${if (platform == "ios") "appl" else "goog|amzn"}|test)_[A-Za-z0-9]{1,100}").matches(key)) refuse(422, if (platform == "ios") "The key for iOS begins with appl_." else "The key for Android begins with goog_.")
    if (next.products.size > 200 || next.stripe.size > 200) refuse(422, "Use at most 200 products."); next.products.forEach { if (!ID.matches(it)) refuse(422, "\"${it.take(60)}\" is not a product id.") }
    for (link in next.stripe) {
        val p = link.product; if (!ID.matches(p.id)) refuse(422, "Each product needs an id of letters, digits, dots and dashes."); if (p.title.isBlank() || p.title.length > 100 || p.price.length > 40 || p.description.length > 300) refuse(422, "${p.id} needs a name, and a price as people should read it.")
        if (link.url.length > 500 || try { URI(link.url).run { scheme != "https" || host == null || userInfo != null } } catch (_: java.net.URISyntaxException) { true }) refuse(422, "${p.id} needs the address of its payment page, such as https://buy.stripe.com/...")
    }
    if (next.stripe.map { it.product.id }.distinct().size < next.stripe.size) refuse(422, "Two products have the same id."); if ("Stripe" in next.use.values && next.stripe.isEmpty()) refuse(422, "Add a payment link for Stripe.")
    if (sandbox) {
        if (next.use.isEmpty()) refuse(422, "Select a payment provider first.")
        if (next.use.values.any { it != "Stripe" } && next.products.isEmpty()) refuse(422, "Add a test product.")
        if (next.revenueCat.values.any { !it.startsWith("test_") }) refuse(422, "Use RevenueCat test keys only.")
        if (next.stripe.any { !it.url.startsWith("https://buy.stripe.com/test_") }) refuse(422, "Use Stripe test links only.")
        return next
    }
    repeat(5) { if (store.put("payments", app.id, store.get("payments", app.id)?.version ?: 0, WeftJson.encodeToString(PaymentSettings.serializer(), next))) return next }
    refuse(409, "Someone else is changing this. Try again.")
}
