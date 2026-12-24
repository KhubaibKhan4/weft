package sample.server

import dev.weft.server.*
import sample.*

object SampleScreens : HotScreens { override fun screens() = sample.screens() }

/** Serves the sample screens and shows every change in the running app. Choose "Local server" there. */
fun main() {
    val hot = HotReload(SampleScreens::class.java); hot.start()
    val server = DevServer(hot.live, SAMPLE_PORT, Signer.demo()::sign)
    println("Serving on http://127.0.0.1:${server.port}")
    Thread.currentThread().join()
}
