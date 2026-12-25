package dev.weft.portal

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import java.time.*

/**
 * `./gradlew :weft-portal:demo` opens a portal with made-up apps, people and visitors. Sign in as ann@example.com or ed@example.com, with
 * the password "tea and biscuits". It forgets everything when it stops.
 */
fun main(): Unit = runBlocking(Dispatchers.Default) {
    val store = MemoryPortalStore(); val portal = Portal(store, "http://localhost:$PORT", this)
    val ann = portal.accounts.create("ann@example.com", "Ann Ames", "tea and biscuits", first = true); val ed = portal.accounts.create("ed@example.com", "Ed Eaton", "tea and biscuits")
    val tea = portal.create("Tea shop", ann); portal.create("Book club", ann)
    portal.edit(tea.id) { it.copy(members = it.members + (ed.email to Role.Editor), goals = listOf("ordered"), facts = it.facts + ("country" to listOf("PK", "IN", "GB"))) }
    val r = portal.running(tea.id)
    fun screen(id: String, title: String, vararg to: Pair<String, String>) = document(id) { content { column(spacing = 12) { modifier("padding" to 16); text(title, "headlineSmall"); to.forEach { (label, route) -> button(label) { on("click") { navigate(route) } } } } } }
    r.rollouts.publish(screen("home", "Good morning", "See all teas" to "teas", "Your basket" to "basket", "Help" to "help"), by = ann.email)
    r.rollouts.publish(screen("teas", "All teas", "Sencha" to "tea", "Earl Grey" to "tea"), by = ann.email)
    r.rollouts.publish(screen("tea", "Sencha", "Add to basket" to "basket", "Back to all teas" to "teas"), by = ann.email)
    r.rollouts.publish(screen("basket", "Your basket", "Pay" to "pay"), by = ann.email); r.rollouts.publish(screen("help", "How can we help?", "Write to us" to "contact"), by = ann.email)
    r.screens.saveDraft(ScreenDraft("pay", screen("pay", "Pay", "Done" to "home").encode(), ed.email, System.currentTimeMillis(), 1)); r.screens.saveDraft(ScreenDraft("autumn-sale", screen("autumn-sale", "Autumn sale").encode(), ed.email, System.currentTimeMillis(), 1))
    r.rollouts.start(screen("home", "Good morning", "Order your usual tea" to "basket", "See all teas" to "teas", "Help" to "help"), 50, by = ann.email, goal = "ordered")
    val today = LocalDate.now(ZoneOffset.UTC); val luck = java.util.Random(4)
    store.addCounts(tea.id, (0L..40L).flatMap { d -> val day = today.minusDays(d).toString(); val n = 90 + luck.nextInt(60) - d.toInt()
        listOf(EventCount(day, "screen_opened", "home", n.toLong()), EventCount(day, "screen_opened", "teas", n / 2L), EventCount(day, "screen_opened", "tea", n / 3L), EventCount(day, "screen_opened", "basket", n / 4L), EventCount(day, "ordered", "basket", n / 8L), EventCount(day, "searched", "teas", n / 5L), EventCount(day, "problem", "tea", luck.nextInt(3).toLong())) })
    launch { var n = 0; while (true) { val who = "user${n++}"; r.rollouts.current("home", who); portal.count(tea.id, Portal.OPENED, "home"); if (n % 100 < if (r.rollouts.included("home", who)) 26 else 12) { r.rollouts.reached("ordered", who); portal.count(tea.id, "ordered", "basket") }; delay(60) } }
    embeddedServer(Netty, port = PORT, host = "127.0.0.1") { routing { weftPortal(portal) } }.start(wait = true)
}

private val PORT = System.getenv("PORT")?.toIntOrNull() ?: 8792
