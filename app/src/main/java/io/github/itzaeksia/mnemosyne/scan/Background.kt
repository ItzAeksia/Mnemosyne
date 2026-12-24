package io.github.itzaeksia.mnemosyne.scan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import io.github.itzaeksia.mnemosyne.MainActivity
import io.github.itzaeksia.mnemosyne.MnemosyneApp
import io.github.itzaeksia.mnemosyne.R
import io.github.itzaeksia.mnemosyne.data.Settings
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

fun isCharging(context: Context): Boolean = context.getSystemService(BatteryManager::class.java).isCharging

/** Scans while the app is away, whenever Android gives it time. */
object Jobs {
    const val SCAN = 1
    const val NEW_PICTURES = 2
    const val DAILY = 3

    private fun job(context: Context, id: Int) = JobInfo.Builder(id, ComponentName(context, ScanJob::class.java))

    /** Sets everything up again. Safe to call at any time. */
    fun plan(context: Context, settings: Settings, left: Int) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!settings.welcomed || settings.paused) return jobs.cancelAll()
        if (left > 0) scan(context, settings) else jobs.cancel(SCAN)
        // Wakes the app when a picture is added. Android forgets this each time it's used, so it's set again.
        if (jobs.getPendingJob(NEW_PICTURES) == null) jobs.schedule(
            job(context, NEW_PICTURES)
                .addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(4_000).setTriggerContentMaxDelay(60_000).build(),
        )
        if (jobs.getPendingJob(DAILY) == null) jobs.schedule(job(context, DAILY).setPeriodic(TimeUnit.HOURS.toMillis(12)).setPersisted(true).build())
    }

    private fun scan(context: Context, settings: Settings) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(SCAN)?.isRequireCharging == settings.chargingOnly) return
        jobs.schedule(
            job(context, SCAN).setPersisted(true).setRequiresCharging(settings.chargingOnly).setRequiresBatteryNotLow(!settings.chargingOnly)
                .setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_LINEAR).build(),
        )
    }
}

class ScanJob : JobService() {
    /** Each run has its own, because Android can start one while another is still finishing. */
    private class Run { @Volatile var stopped = false }
    private val runs = HashMap<Int, Run>()

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as MnemosyneApp
        val run = Run()
        runs[params.jobId] = run
        thread(name = "scan job", priority = Thread.MIN_PRIORITY) {
            var again = false
            try {
                val settings = app.settings.settings.value
                if (settings.welcomed && !settings.paused) {
                    if (params.jobId == Jobs.SCAN || !settings.chargingOnly || isCharging(this)) again = app.scanner.scan { !run.stopped } == Outcome.STOPPED
                    else app.scanner.match()
                }
            } catch (e: Exception) {
                // Tried again next time. A job must never take the app down with it.
            }
            if (!run.stopped) {
                // Finished before planning, or this one would look as if it were still waiting.
                jobFinished(params, again && params.jobId == Jobs.SCAN)
                Jobs.plan(app, app.settings.settings.value, app.scanner.state.value.count.left)
            }
        }
        return true
    }

    /** Android wants the time back. True asks for it again when there's more. */
    override fun onStopJob(params: JobParameters): Boolean {
        runs.remove(params.jobId)?.stopped = true
        return true
    }
}

/** Scans with a notification showing, so a long scan carries on when the app is closed. */
class ScanService : Service() {
    @Volatile private var ended = false
    private var working = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as MnemosyneApp
        if (intent?.action == PAUSE) {
            app.settings.change { it.copy(paused = true) }
            if (!working) stopSelf()
            return START_NOT_STICKY
        }
        try {
            val note = notification(app.scanner.state.value)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(NOTE, note)
        } catch (e: Exception) {
            // Android limits how long this may run each day. The background job takes over.
            finish()
            return START_NOT_STICKY
        }
        if (working) return START_NOT_STICKY
        working = true
        thread(name = "scan", priority = Thread.MIN_PRIORITY + 1) {
            val notes = getSystemService(NotificationManager::class.java)
            val telling = thread(name = "scan notification", isDaemon = true) {
                try {
                    while (!ended) {
                        Thread.sleep(2000)
                        if (!ended) notes.notify(NOTE, notification(app.scanner.state.value))
                    }
                } catch (e: InterruptedException) {
                    // Finished.
                }
            }
            try {
                // A small scan may already be running from the screen. This takes over when it's done.
                while (app.scanner.scan { !ended } == Outcome.BUSY && !ended) Thread.sleep(500)
            } catch (e: Exception) {
                // The background job tries again.
            }
            ended = true
            telling.interrupt()
            telling.join(3000)
            finish()
        }
        return START_NOT_STICKY
    }

    private fun finish() {
        val app = application as MnemosyneApp
        Jobs.plan(app, app.settings.settings.value, app.scanner.state.value.count.left)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Newer Android versions end this after some hours. The background job carries on from the same place. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ended = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        ended = true
        super.onDestroy()
    }

    private fun notification(state: ScanState): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Scanning", NotificationManager.IMPORTANCE_LOW).apply { description = "Shows how far a long scan has got" },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getService(this, 1, Intent(this, ScanService::class.java).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val count = state.count
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (state.cooling) "Letting the phone cool down" else "Reading your pictures")
            .setContentText(if (count.all == 0) "Getting ready" else "%,d of %,d".format(count.read + count.failed, count.all))
            .setProgress(count.all, count.read + count.failed, count.all == 0)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Pause", pause).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "scan"
        private const val NOTE = 1
        private const val PAUSE = "pause"

        /** Only works while the app is on screen, which is where the buttons are. */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, ScanService::class.java))
            } catch (e: IllegalStateException) {
                // The background job does it instead.
            }
        }
    }
}
