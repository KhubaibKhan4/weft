package sample.android

import dev.weft.core.*

@Suppress("UNUSED_PARAMETER")
internal object CrashReports {
    const val available = false
    fun consent(enabled: Boolean) {}
    fun screen(shown: ShownScreen?) {}
    fun problem(problem: Problem) {}
}
