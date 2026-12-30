package dev.weft.schedule

import dev.weft.core.*
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSError
import platform.UserNotifications.*
import kotlin.coroutines.*

/**
 * Reminders as local notifications. The first one asks the person for permission. iOS keeps at most 64 of them.
 *
 * iOS decides on its own when an app may work in the background, and only for tasks named in `Info.plist`, so `work` is not possible here.
 */
public class AppleScheduler(private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() }) : Scheduler {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()
    override suspend fun schedule(task: ScheduledTask) {
        if (task.work != null) throw WeftException("iOS cannot run '${task.work}' in the background. Use a reminder.")
        val allowed = suspendCancellableCoroutine { c -> center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge) { yes, _ -> if (c.isActive) c.resume(yes) } }
        if (!allowed) throw WeftException("Notifications are turned off for this app")
        val content = UNMutableNotificationContent().apply { setTitle(task.title); setBody(task.text); setSound(UNNotificationSound.defaultSound); setUserInfo(task.route?.let { mapOf<Any?, Any?>(ROUTE to it) }.orEmpty()) }
        // iOS repeats either from now on or at a time of day, so only the plain interval fits. It allows no less than a minute.
        val every = task.everyMs; val wait = (task.at - clock()).coerceAtLeast(1_000) / 1_000.0
        val trigger = if (every == null) UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(wait, false) else UNTimeIntervalNotificationTrigger.triggerWithTimeInterval((every / 1_000.0).coerceAtLeast(60.0), true)
        val failed: NSError? = suspendCancellableCoroutine { c -> center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(PREFIX + task.id, content, trigger)) { e -> if (c.isActive) c.resume(e) } }
        if (failed != null) throw WeftException(failed.localizedDescription)
    }
    override suspend fun cancel(id: String) { val ids = listOf(PREFIX + id); center.removePendingNotificationRequestsWithIdentifiers(ids); center.removeDeliveredNotificationsWithIdentifiers(ids) }
    private companion object { const val PREFIX = "weft."; const val ROUTE = "weft.route" }
}

/** The screen a tapped reminder wants to open. Call it in your notification delegate. */
public fun UNNotificationResponse.weftRoute(): String? = notification.request.content.userInfo["weft.route"] as? String
