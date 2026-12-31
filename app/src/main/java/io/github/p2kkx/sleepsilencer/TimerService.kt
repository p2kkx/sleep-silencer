package io.github.p2kkx.sleepsilencer

import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Progress of a running timer, all values in seconds. */
data class TimerState(val total: Long, val interval: Long, val nextAt: Long, val period: Long = nextAt, val elapsed: Long = 0) {
    val remaining get() = (total - elapsed).coerceAtLeast(0)
    val untilNext get() = (nextAt - elapsed).coerceAtLeast(0)
    val due get() = elapsed >= nextAt
    val finished get() = elapsed >= total

    /** Moves on to the next reduction; reductions missed by a late wake-up are skipped, not made up for. */
    fun lowered() = copy(nextAt = nextAt + ((elapsed - nextAt) / interval + 1) * interval, period = interval)
}

/** Runs the timer independently of the activity, so it goes on behind other apps and with the screen off. */
class TimerService : Service() {
    companion object {
        private const val CHANNEL = "timer"
        private const val STOP = "stop"

        /** The running timer, null when stopped. */
        var state by mutableStateOf<TimerState?>(null)
            private set

        fun start(c: Context, startMin: Int, durationMin: Int, intervalMin: Int, volumeSteps: Int, blackout: Boolean) =
            ContextCompat.startForegroundService(
                c, Intent(c, TimerService::class.java)
                    .putExtra("start", startMin * 60L).putExtra("duration", durationMin * 60L).putExtra("interval", intervalMin * 60L)
                    .putExtra("steps", volumeSteps).putExtra("blackout", blackout)
            )

        fun stop(c: Context) = c.stopService(Intent(c, TimerService::class.java))
    }

    private val scope = CoroutineScope(Dispatchers.Main)
    private var worker: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val duration = intent.getLongExtra("duration", 60)
        val steps = intent.getIntExtra("steps", 1)
        val blackout = intent.getBooleanExtra("blackout", false)
        showNotification(duration)

        worker?.cancel()
        releaseWakeLock()
        // without it the CPU sleeps once the screen is off and nothing plays
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleeep:timer").apply { acquire((duration + 60) * 1000) }

        val startedAt = SystemClock.elapsedRealtime()
        var timer = TimerState(duration, intent.getLongExtra("interval", 60), intent.getLongExtra("start", 60))
        state = timer
        worker = scope.launch {
            var locked = false
            while (!timer.finished && !locked) {
                delay(1000)
                timer = timer.copy(elapsed = (SystemClock.elapsedRealtime() - startedAt) / 1000)
                if (timer.due) {
                    locked = lowerVolume(steps, blackout)
                    timer = timer.lowered()
                }
                state = timer
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        state = null
        super.onDestroy()
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    /** Lowers the volume; if already silent for a full interval and blackout is on, locks the screen. Returns true when locked. */
    private fun lowerVolume(steps: Int, blackout: Boolean): Boolean {
        try {
            val audio = getSystemService(AudioManager::class.java)
            if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                val dpm = getSystemService(DevicePolicyManager::class.java)
                if (blackout && dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))) {
                    dpm.lockNow()
                    return true
                }
                return false
            }
            repeat(steps) { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0) }
        } catch (_: Throwable) { }
        return false
    }

    private fun showNotification(durationSec: Long) {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName("Running timer").build()
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(this, 0, Intent(this, TimerService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Sleep timer is running")
            .setWhen(System.currentTimeMillis() + durationSec * 1000)
            .setUsesChronometer(true).setChronometerCountDown(true)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, notification, type)
    }
}
