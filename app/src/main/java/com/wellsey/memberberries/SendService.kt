package com.wellsey.memberberries

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Where a send to Snippy has got to. Watched by the screen, and by the notification. */
sealed interface Transfer {
    data object Idle : Transfer
    data class Running(val done: Int, val total: Int) : Transfer
    data class Ready(val files: List<File>, val autoCut: Boolean, val title: String) : Transfer
    data class Failed(val message: String) : Transfer
    data class Saved(val count: Int, val folder: String) : Transfer

    companion object {
        val state = MutableStateFlow<Transfer>(Idle)
        /** True while the app is on screen, so it can open Snippy itself. */
        @Volatile var onScreen = false
    }
}

/**
 * Fetches the originals from Immich as a foreground service, so it carries on when the app is minimised
 * or the screen goes off. Android won't let a background app open another app, so if it finishes while
 * you're away, a notification takes you back and on to Snippy.
 */
class SendService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var saving = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            job?.cancel()
            Transfer.state.value = Transfer.Idle
            finish(null)
            return START_NOT_STICKY
        }
        val ids = intent?.getStringArrayListExtra("ids")
        val im = Immich.saved(this)
        if (ids.isNullOrEmpty() || im == null || job?.isActive == true) return START_NOT_STICKY
        val picks = Pending.assets.filter { it.id in ids.toSet() }.sortedBy { ids.indexOf(it.id) }
        val autoCut = intent.getBooleanExtra("autocut", true)
        val title = intent.getStringExtra("title").orEmpty()
        saving = intent.getBooleanExtra("save", false)
        channel()
        startForeground(ID, progress(0, picks.size), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "memberberries:send").apply { acquire(60 * 60_000L) }
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "memberberries:send").apply { acquire() }
        Transfer.state.value = Transfer.Running(0, picks.size)
        job = scope.launch {
            try {
                val step: (Int, Int) -> Unit = { d, t ->
                    Transfer.state.value = Transfer.Running(d, t)
                    notifier().notify(ID, progress(d, t))
                }
                if (saving) {
                    val n = Handoff.saveToPhone(this@SendService, im, picks, title, step)
                    val folder = "Pictures/" + Handoff.folderFor(title)
                    Transfer.state.value = Transfer.Saved(n, folder)
                    finish(savedNote(n, folder))
                } else {
                    val files = Handoff.fetch(this@SendService, im, picks, step)
                    Transfer.state.value = Transfer.Ready(files, autoCut, title)
                    finish(if (Transfer.onScreen) null else ready(files.size, title))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Couldn't fetch the files from Immich."
                Transfer.state.value = Transfer.Failed(msg)
                finish(failed(msg))
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(after: Notification?) {
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (after != null) notifier().notify(DONE_ID, after)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { if (wake?.isHeld == true) wake?.release() }
        runCatching { if (wifi?.isHeld == true) wifi?.release() }
        super.onDestroy()
    }

    private fun notifier() = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private fun channel() {
        notifier().createNotificationChannel(NotificationChannel(CHANNEL, "Sending to Snippy", NotificationManager.IMPORTANCE_LOW))
        notifier().createNotificationChannel(NotificationChannel(READY, "Ready for Snippy", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progress(done: Int, total: Int): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle(if (saving) "Saving to your phone" else "Fetching from Immich")
        .setContentText("$done of $total")
        .setProgress(total, done, false)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openApp())
        .addAction(Notification.Action.Builder(null, "Cancel",
            PendingIntent.getService(this, 1, Intent(this, SendService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build())
        .build()

    private fun ready(n: Int, title: String): Notification = Notification.Builder(this, READY)
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle("Ready for Snippy")
        .setContentText("$n photos and videos${if (title.isNotBlank()) " from $title" else ""}. Tap to open them in Snippy.")
        .setAutoCancel(true)
        .setContentIntent(openApp())
        .build()

    private fun savedNote(n: Int, folder: String): Notification = Notification.Builder(this, READY)
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle("Saved $n to your phone")
        .setContentText("In $folder")
        .setAutoCancel(true)
        .setContentIntent(openApp())
        .build()

    private fun failed(msg: String): Notification = Notification.Builder(this, READY)
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle("Couldn't fetch everything")
        .setContentText(msg)
        .setAutoCancel(true)
        .setContentIntent(openApp())
        .build()

    companion object {
        private const val CHANNEL = "send"
        private const val READY = "ready"
        private const val ID = 7
        const val DONE_ID = 8
        private const val STOP = "stop"

        fun start(ctx: Context, picks: List<Asset>, autoCut: Boolean, title: String, save: Boolean = false) {
            Pending.assets = picks
            ctx.startForegroundService(
                Intent(ctx, SendService::class.java)
                    .putStringArrayListExtra("ids", ArrayList(picks.map { it.id }))
                    .putExtra("autocut", autoCut)
                    .putExtra("title", title)
                    .putExtra("save", save)
            )
        }

        fun cancel(ctx: Context) {
            ctx.startService(Intent(ctx, SendService::class.java).setAction(STOP))
        }
    }
}

/** The picks being sent, handed from the screen to the service (same process). */
object Pending {
    @Volatile var assets: List<Asset> = emptyList()
}
