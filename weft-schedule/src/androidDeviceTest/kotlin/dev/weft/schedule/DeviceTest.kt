package dev.weft.schedule

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import dev.weft.core.*
import kotlinx.coroutines.*
import kotlin.test.*

/** On a phone or an emulator: `./gradlew :weft-schedule:connectedAndroidDeviceTest`. */
class DeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scheduler = AndroidScheduler(context); private fun soon(ms: Long) = System.currentTimeMillis() + ms
    private suspend fun until(seconds: Int, what: () -> Boolean): Boolean { repeat(seconds * 5) { if (what()) return true; delay(200) }; return what() }

    @Test fun workRunsAndCanBeCancelled() = runBlocking<Unit> {
        var ran = 0; var never = 0; AndroidScheduler.register("sync") { ran++ }; AndroidScheduler.register("never") { never++ }
        scheduler.schedule(ScheduledTask("never", soon(3_000), work = "never")); scheduler.cancel("never"); scheduler.schedule(ScheduledTask("sync", soon(500), work = "sync"))
        assertTrue(until(30) { ran == 1 }, "the work did not run"); delay(4_000); assertEquals(0, never); assertEquals(1, ran)
    }

    @Test fun aReminderIsShownAndForgotten() = runBlocking<Unit> {
        if (Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val notes = context.getSystemService(NotificationManager::class.java); notes.cancelAll(); fun shown() = notes.activeNotifications.filter { it.tag == "tea" }
        scheduler.schedule(ScheduledTask("gone", soon(2_000), title = "Never")); scheduler.cancel("gone")
        scheduler.schedule(ScheduledTask("tea", soon(1_500), title = "Your tea is ready", text = "Green, 80 degrees", route = "orders")); assertNotNull(Reminders.get(context, "tea"))
        assertTrue(until(90) { shown().isNotEmpty() }, "no notification came"); assertEquals("Your tea is ready", shown().single().notification.extras.getString("android.title"))
        assertNull(Reminders.get(context, "tea"), "a reminder that was shown stays saved"); assertTrue(notes.activeNotifications.none { it.tag == "gone" }); notes.cancelAll()
    }

    @Test fun aRepeatedReminderComesAgainLater() = runBlocking<Unit> {
        scheduler.schedule(ScheduledTask("daily", soon(1_000), title = "Drink", everyMs = 3_600_000)); val first = Reminders.get(context, "daily")!!.at
        assertTrue(until(90) { Reminders.get(context, "daily")!!.at == first + 3_600_000 }); scheduler.cancel("daily"); assertNull(Reminders.get(context, "daily"))
    }

    @Test fun secretsAreEncryptedOnTheDisk() = runBlocking<Unit> {
        val storage = androidSecureStorage(context, "test-secure"); storage.write("password", "tea and biscuits"); assertEquals("tea and biscuits", androidSecureStorage(context, "test-secure").read("password"))
        val files = context.dataDir.walkTopDown().filter { it.isFile }.filter { f -> f.readBytes().toString(Charsets.ISO_8859_1).contains("tea and biscuits") }.toList(); assertEquals(emptyList(), files)
        storage.write("password", null); assertNull(storage.read("password"))
    }
}
