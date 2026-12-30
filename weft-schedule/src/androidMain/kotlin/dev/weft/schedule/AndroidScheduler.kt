package dev.weft.schedule

import android.app.*
import android.content.*
import android.os.Build
import androidx.work.*
import dev.weft.core.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

/**
 * Reminders with AlarmManager and work with WorkManager. Both survive a restart of the phone.
 *
 * From Android 13 on, ask the person for `POST_NOTIFICATIONS` first, or reminders stay invisible. An `exact` reminder also needs
 * `SCHEDULE_EXACT_ALARM` in your manifest and the person's permission. Without them it may come a few minutes late.
 */
public class AndroidScheduler(context: Context) : Scheduler {
    private val context = context.applicationContext
    override suspend fun schedule(task: ScheduledTask): Unit = withContext(Dispatchers.IO) { val work = task.work; if (work == null) { stopWork(task.id); Reminders.add(context, task) } else { Reminders.remove(context, task.id); work(task, work) } }
    override suspend fun cancel(id: String): Unit = withContext(Dispatchers.IO) { Reminders.remove(context, id); stopWork(id) }

    private fun stopWork(id: String) { WorkManager.getInstance(context).run { cancelUniqueWork("weft:$id"); cancelUniqueWork("weft-every:$id") } }
    private fun work(task: ScheduledTask, name: String) {
        val wait = (task.at - System.currentTimeMillis()).coerceAtLeast(0); val data = Data.Builder().putString(NAME, name).build(); val manager = WorkManager.getInstance(context)
        val when_ = Constraints.Builder().setRequiredNetworkType(if (task.network) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).setRequiresCharging(task.charging).build(); val every = task.everyMs
        if (every == null) {
            manager.cancelUniqueWork("weft-every:${task.id}")
            manager.enqueueUniqueWork("weft:${task.id}", ExistingWorkPolicy.REPLACE, OneTimeWorkRequest.Builder(Job::class.java).setInitialDelay(wait, TimeUnit.MILLISECONDS).setConstraints(when_).setInputData(data).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
        } else {
            manager.cancelUniqueWork("weft:${task.id}")
            manager.enqueueUniquePeriodicWork("weft-every:${task.id}", ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, PeriodicWorkRequest.Builder(Job::class.java, every.coerceAtLeast(PeriodicWorkRequest.MIN_PERIODIC_INTERVAL_MILLIS), TimeUnit.MILLISECONDS).setInitialDelay(wait, TimeUnit.MILLISECONDS).setConstraints(when_).setInputData(data).build())
        }
    }

    public companion object {
        internal const val NAME = "name"; internal val jobs = java.util.concurrent.ConcurrentHashMap<String, suspend (Context) -> Unit>()
        /** Names a job. Do this in `Application.onCreate`, because Android starts the app for a job without opening a screen. A job that throws is tried again later. */
        public fun register(name: String, job: suspend (Context) -> Unit) { jobs[name] = job }
    }
}

internal class Job(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val job = AndroidScheduler.jobs[inputData.getString(AndroidScheduler.NAME)] ?: return Result.failure()
        return try { job(applicationContext); Result.success() } catch (e: CancellationException) { throw e } catch (_: Exception) { if (runAttemptCount < 5) Result.retry() else Result.failure() }
    }
}

/** Alarms are gone after a restart, so the reminders are written down as well. */
internal object Reminders {
    private fun saved(context: Context) = context.getSharedPreferences("weft-reminders", Context.MODE_PRIVATE)
    private fun intent(context: Context, id: String) = PendingIntent.getBroadcast(context, 0, Intent(context, Reminder::class.java).setAction("dev.weft.REMIND").setData(android.net.Uri.fromParts("weft", id, null)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun add(context: Context, task: ScheduledTask) { saved(context).edit().putString(task.id, WeftJson.encodeToString(ScheduledTask.serializer(), task)).commit(); set(context, task) }
    fun remove(context: Context, id: String) { saved(context).edit().remove(id).commit(); context.getSystemService(AlarmManager::class.java).cancel(intent(context, id)) }
    fun get(context: Context, id: String): ScheduledTask? = saved(context).getString(id, null)?.let { runCatching { WeftJson.decodeFromString(ScheduledTask.serializer(), it) }.getOrNull() }
    fun all(context: Context): List<ScheduledTask> = saved(context).all.keys.mapNotNull { get(context, it) }
    private fun set(context: Context, task: ScheduledTask) {
        val alarms = context.getSystemService(AlarmManager::class.java); val then = intent(context, task.id)
        if (task.exact && (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.at, then) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.at, then)
    }
    /** What was missed while the phone was off comes at once, and only once. */
    fun restore(context: Context) = all(context).forEach { set(context, it) }
    fun shown(context: Context, task: ScheduledTask) {
        val every = task.everyMs?.takeIf { it > 0 } ?: return remove(context, task.id); val now = System.currentTimeMillis()
        add(context, task.copy(at = task.at + ((now - task.at).coerceAtLeast(0) / every + 1) * every))
    }
}

internal class Reminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.takeIf { it.action == "dev.weft.REMIND" }?.data?.schemeSpecificPart ?: return Reminders.restore(context)
        val task = Reminders.get(context, id) ?: return; Reminders.shown(context, task)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, context.applicationInfo.loadLabel(context.packageManager), NotificationManager.IMPORTANCE_HIGH))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.putExtra(ROUTE, task.route)?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        @Suppress("DEPRECATION") val note = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context))
            .setSmallIcon(context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info).setContentTitle(task.title).setContentText(task.text).setStyle(Notification.BigTextStyle().bigText(task.text)).setAutoCancel(true)
            .setContentIntent(open?.let { PendingIntent.getActivity(context, id.hashCode(), it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }).build()
        try { manager.notify(id, 0, note) } catch (_: SecurityException) { }
    }
}

private const val CHANNEL = "weft-reminders"; private const val ROUTE = "weft.route"
/** The screen a tapped reminder wants to open. Read it in `onCreate` and `onNewIntent`. */
public fun Intent.weftRoute(): String? = getStringExtra(ROUTE)
