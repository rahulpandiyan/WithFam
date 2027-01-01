package app.withfam.mobile

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * FR-62: Honest, opt-in Remote Ringer ("Ring my phone") — inspired by Kin-Tracker.
 *
 * Strictly owner-controlled:
 *  - OFF by default (explicit opt-in toggle in Settings -> Privacy & safety).
 *  - Targets only one member UID (`placeId` / `targetUid`) so nobody else rings.
 *  - Ignores stale events older than 2 minutes (delayed pushes never wake someone at 3 AM).
 *  - Auto-stops after 30 seconds and includes a 1-tap "Stop ringing" notification action.
 *  - Respects Android Do Not Disturb / system policy (no hidden volume overrides).
 */
object RemoteRingerStore {
    private const val KEY_ENABLED = "wf_remote_ringer_enabled"
    private const val KEY_LAST_SENT = "wf_remote_ringer_last_sent_ms"
    const val COOLDOWN_MS = 60_000L
    const val MAX_EVENT_AGE_MS = 2 * 60_000L
    const val AUTO_STOP_MS = 30_000L

    fun isEnabled(context: Context): Boolean =
        EncryptedCheckInQueueStore(context.applicationContext).preferences.getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun lastSentMs(context: Context): Long =
        EncryptedCheckInQueueStore(context.applicationContext).preferences.getLong(KEY_LAST_SENT, 0L)

    fun markSent(context: Context, nowMs: Long = System.currentTimeMillis()) {
        EncryptedCheckInQueueStore(context.applicationContext).preferences.edit()
            .putLong(KEY_LAST_SENT, nowMs)
            .apply()
    }

    /** Pure check: only rings if owner opted in, event targets THIS user, and event is fresh. */
    fun shouldTriggerRing(
        enabled: Boolean,
        targetUid: String,
        myUid: String?,
        observedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!enabled || myUid.isNullOrBlank() || targetUid.isBlank()) return false
        if (targetUid != myUid) return false
        if (observedAtMs > 0L && (nowMs - observedAtMs) > MAX_EVENT_AGE_MS) return false
        return true
    }

    /** Pure check: 60-second cooldown prevents spam-ringing another family member. */
    fun canSendRing(lastSentMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        lastSentMs <= 0L || (nowMs - lastSentMs) >= COOLDOWN_MS
}

object RemoteRinger {
    private const val NOTIFICATION_ID = 9411
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var activeRingtone: Ringtone? = null
    @Volatile
    private var activeVibrator: Vibrator? = null
    private var stopRunnable: Runnable? = null

    fun startRinging(context: Context, senderName: String) {
        val app = context.applicationContext
        stopRinging(app)
        mainHandler.post {
            activeRingtone = runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                RingtoneManager.getRingtone(app, uri)?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    play()
                }
            }.getOrNull()

            activeVibrator = runCatching {
                val v = if (Build.VERSION.SDK_INT >= 31) {
                    (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 400), 0))
                v
            }.getOrNull()

            showStopNotification(app, senderName)

            val task = Runnable { stopRinging(app) }
            stopRunnable = task
            mainHandler.postDelayed(task, RemoteRingerStore.AUTO_STOP_MS)
        }
    }

    fun stopRinging(context: Context) {
        stopRunnable?.let(mainHandler::removeCallbacks)
        stopRunnable = null
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
        runCatching { activeVibrator?.cancel() }
        activeVibrator = null
        runCatching {
            context.applicationContext.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
    }

    private fun showStopNotification(context: Context, senderName: String) {
        WithFamNotifications.ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val stopIntent = PendingIntent.getBroadcast(
            context,
            NOTIFICATION_ID,
            Intent(context, RemoteRingerStopReceiver::class.java).setAction(RemoteRingerStopReceiver.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = Notification.Builder(context, WithFamNotifications.channelForType("SOS"))
            .setSmallIcon(R.drawable.ic_withfam_notification)
            .setColor(0xFFFF596A.toInt())
            .setContentTitle("${senderName.ifBlank { "Family member" }} is ringing your phone")
            .setContentText("Tap Stop ringing to silence (auto-stops in 30 s).")
            .setOngoing(true)
            .setAutoCancel(true)
            .setContentIntent(stopIntent)
            .addAction(Notification.Action.Builder(null, "Stop ringing", stopIntent).build())
            .build()
        nm.notify(NOTIFICATION_ID, notif)
    }
}

class RemoteRingerStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_STOP) {
            RemoteRinger.stopRinging(context)
        }
    }

    companion object {
        const val ACTION_STOP = "app.withfam.mobile.STOP_REMOTE_RING"
    }
}
