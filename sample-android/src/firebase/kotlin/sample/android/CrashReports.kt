package sample.android

import com.google.firebase.crashlytics.FirebaseCrashlytics
import dev.weft.core.*

internal object CrashReports {
    const val available = true
    private val sdk get() = FirebaseCrashlytics.getInstance()
    fun consent(enabled: Boolean) {
        sdk.setCrashlyticsCollectionEnabled(enabled)
        if (!enabled) sdk.deleteUnsentReports()
    }
    fun screen(shown: ShownScreen?) {
        sdk.setCustomKey("weft_screen", shown?.id.orEmpty())
        sdk.setCustomKey("weft_revision", shown?.revision ?: 0L)
    }
    fun problem(problem: Problem) {
        // Avoid uploading exception messages that could contain payloads or server addresses.
        val safe = IllegalStateException(if (problem.loading) "Weft load error" else "Weft render error")
        problem.cause?.let { safe.stackTrace = it.stackTrace }
        sdk.recordException(safe)
    }
}
