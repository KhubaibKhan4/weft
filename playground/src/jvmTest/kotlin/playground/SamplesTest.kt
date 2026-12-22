package playground

import dev.weft.core.*
import dev.weft.test.*
import kotlin.test.*

/** The samples have to work, not only parse. Also a small example of `weft-test`. */
class SamplesTest {
    private fun sample(name: String) = Document.decode(samples.getValue(name))

    @Test fun startHere() = weftTest(sample("Start here")) {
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
}
