package playground

import dev.weft.core.*
import dev.weft.test.*
import kotlin.test.*

/** The samples have to work, not only parse. Also a small example of `weft-test`. */
class SamplesTest {
    private fun sample(name: String) = Document.decode(samples.getValue(name))

    @Test fun hello() = weftTest(sample("Hello")) {
        dontSee("Popular!"); repeat(3) { tap("Like") }; see("131 likes"); see("Popular!")
        type("Your name", "Ada"); see("Hello, Ada")
    }
    @Test fun dataFromAServer() = weftTest(sample("Data from a server"), FakeNetwork().apply {
        on("GET /tasks", """[{"id":1,"title":"Water the plants"},{"id":2,"title":"Call the bank"}]"""); on("POST /done", """{"ok":true}""")
    }) {
        see("Water the plants"); tap("Done", index = 0); dontSee("Water the plants"); see("Call the bank"); see("Well done")
        tap("Done"); see("All done")
    }
    @Test fun everySampleOpens() = samples.keys.filter { it != "Data from a server" }.forEach { weftTest(sample(it)) { } }
    @Test fun teaShop() = weftTest(sample("Tea shop"), FakeNetwork().apply { on("POST /orders", """{"ok":true}""") }) {
        see("Your cart is empty"); tap("Add Sencha tea to the cart"); see("1 in your cart")
        tap("Check out"); see("Ordered. Thank you!"); see("Your cart is empty")
    }
    /** The demo updates a running screen, so what the visitor did has to stay. */
    @Test fun liveDemo() = weftTest(live.first().document) {
        see("First harvest"); see("$14.00"); tap("Add Sencha tea to the cart")
        publish(live[1].document); see("20% off today"); see("$11.20"); see("1 in your cart")
        publish(live[3].document); see("Only 3 left")
        live.drop(4).forEach { publish(it.document) }; see("First harvest"); see("$14.00"); see("1 in your cart")
    }
    @Test fun liveDemoIsClean() = live.forEach { assertEquals(emptyList(), check(json(it.document)).issues, it.caption) }
    @Test fun everySampleHasAPicture() = samples.keys.forEach { assertTrue(java.io.File("src/wasmJsMain/resources/samples/" + thumbnail(it)).isFile, "Run ./gradlew :playground:thumbnails for $it") }
    @Test fun everyPictureExists() = samples.values.forEach { text -> Regex("picture:(\\w+)").findAll(text).forEach { assertTrue(it.groupValues[1] in pictures, it.value) } }
}
