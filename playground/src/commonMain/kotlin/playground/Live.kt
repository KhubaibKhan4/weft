package playground

import dev.weft.core.Document

/** One update in the live demo: what the server did, and the screen it sends. */
class LiveStep(val caption: String, val document: Document)

/** A made-up flash sale. Nothing reloads; each step replaces the document of the running screen, as a live connection would. */
val live: List<LiveStep> by lazy {
    fun items(change: (Product) -> Product) = STOCK.map(change)
    val busy = items { if (it.id == "tea") it.copy(likes = 142) else it.copy(likes = it.likes + 5) }
    val scarce = busy.map { if (it.id == "cup") it.copy(left = 3, likes = 81) else it.copy(likes = it.likes + 9) }
    listOf(
        LiveStep("The shop is open on someone's phone", shop()),
        LiveStep("The server starts a sale: 20% off", shop(sale = 20)),
        LiveStep("Likes from other people arrive", shop(busy, 20)),
        LiveStep("Stock runs low, and the screen says so", shop(scarce, 20)),
        LiveStep("The sale gets bigger: 35% off", shop(scarce, 35)),
        LiveStep("The sale ends. No app update, no reload", shop(scarce)),
    )
}
