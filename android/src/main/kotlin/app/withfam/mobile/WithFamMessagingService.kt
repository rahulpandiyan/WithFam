package app.withfam.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Shared notification helper & FCM wake-up receiver (PRD FR-16, FR-20, FR-21).
 * Uses dedicated versioned Android channels with custom MP3 sounds bundled in res/raw/.
 * Deduplicates by eventId so FCM + live Firestore listener never alert twice.
 */
object WithFamNotifications {
    const val ARRIVED_CHANNEL = "place_arrived_v4"
    const val DEPARTED_CHANNEL = "place_departed_v4"
    const val DRIVE_START_CHANNEL = "drive_start_v4"
    const val SOS_CHANNEL = "sos_alerts_v4"

    private const val SEEN_KEY = "seen_event_ids"
    private const val DEVICE_ID_KEY = "fcm_device_id"

    private fun soundUri(context: Context, resId: Int): Uri =
        Uri.parse("android.resource://${context.packageName}/$resId")

    private fun notifAudio(usage: Int = AudioAttributes.USAGE_NOTIFICATION): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    fun channelForType(type: String): String = when (type) {
        "ARRIVED" -> ARRIVED_CHANNEL
        "DEPARTED" -> DEPARTED_CHANNEL
        "TRIP_START" -> DRIVE_START_CHANNEL
        "RIDE_CHECK", "SOS" -> SOS_CHANNEL
        else -> ARRIVED_CHANNEL
    }

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // Clean up legacy channels so Android picks up the v4 sounds immediately.
        listOf(
            "place_alerts_v1", "sos_alerts_v1",
            "place_arrived_v2", "place_departed_v2", "drive_start_v2", "sos_alerts_v2",
            "place_arrived_v3", "place_departed_v3", "drive_start_v3", "sos_alerts_v3",
        ).forEach { nm.deleteNotificationChannel(it) }

        nm.createNotificationChannel(
            NotificationChannel(ARRIVED_CHANNEL, "Place check-ins", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Plays when a family member arrives at a saved place."
                setSound(soundUri(context, R.raw.wf_arrived), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(DEPARTED_CHANNEL, "Place departures", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Plays when a family member leaves a saved place."
                setSound(soundUri(context, R.raw.wf_departed), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(DRIVE_START_CHANNEL, "Trip started", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Plays when a family member starts a trip or drive."
                setSound(soundUri(context, R.raw.wf_drive_start), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(SOS_CHANNEL, "SOS safety alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Manual SOS and unanswered ride checks."
                setSound(soundUri(context, R.raw.wf_alert), notifAudio(AudioAttributes.USAGE_ALARM))
                enableVibration(true)
            }
        )
    }

    fun deviceId(context: Context): String {
        val prefs = EncryptedCheckInQueueStore(context).preferences
        return prefs.getString(DEVICE_ID_KEY, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(DEVICE_ID_KEY, it).apply()
        }
    }

    fun syncCurrentToken(context: Context) {
        if (CheckInApi.auth.currentUser?.isEmailVerified != true) return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            if (!token.isNullOrBlank()) {
                val appCtx = context.applicationContext
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    runCatching { CheckInApi().registerDeviceToken(deviceId(appCtx), token) }
                }
            }
        }
    }

    fun showEventNotification(
        context: Context,
        eventId: String,
        type: String,
        title: String,
        body: String,
        subjectUid: String = "",
    ) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = EncryptedCheckInQueueStore(context).preferences
        val seen = prefs.getStringSet(SEEN_KEY, emptySet()).orEmpty().toMutableSet()
        if (eventId.isNotBlank() && !seen.add(eventId)) return
        // Keep bounded deduplication history.
        val trimmed = if (seen.size > 150) seen.toList().takeLast(100).toSet() else seen
        prefs.edit().putStringSet(SEEN_KEY, trimmed).apply()

        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = channelForType(type)
        val targetTab = when (type) {
            "RIDE_CHECK", "RIDE_REPLY", "SOS" -> "safety"
            "ARRIVED", "DEPARTED" -> "map"
            else -> "journeys"
        }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("wf_tab", targetTab)
            putExtra("wf_type", type)
            putExtra("wf_event_id", eventId)
            putExtra("wf_title", title)
            putExtra("wf_body", body)
            if (subjectUid.isNotBlank()) putExtra("wf_subject_uid", subjectUid)
        }
        val openIntent = PendingIntent.getActivity(
            context,
            eventId.hashCode(),
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_withfam_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(if (type == "SOS") Notification.CATEGORY_ALARM else Notification.CATEGORY_STATUS)
            .build()
        nm.notify(eventId.hashCode(), notif)
    }

    fun formatTitle(type: String, subjectName: String, placeLabel: String): String = when (type) {
        "ARRIVED" -> "$subjectName arrived at $placeLabel"
        "DEPARTED" -> "$subjectName left $placeLabel"
        "TRIP_START" -> "$subjectName started a trip"
        "RIDE_CHECK" -> "Check on $subjectName"
        "RIDE_REPLY" -> "$subjectName responded"
        "SOS" -> "SOS from $subjectName"
        else -> "Update from $subjectName"
    }

    fun formatBody(type: String, placeLabel: String): String = when (type) {
        "ARRIVED" -> "Checked in at $placeLabel."
        "DEPARTED" -> "Checked out of $placeLabel."
        "TRIP_START" -> if (placeLabel.isNotBlank()) "Heading to $placeLabel." else "On the move."
        "RIDE_CHECK" -> "No reply after a possible impact. Please call. A crash is unconfirmed."
        "RIDE_REPLY" -> "They responded to the ride check. Contact them for details."
        "SOS" -> if (placeLabel.isNotBlank()) "Manual SOS near $placeLabel. Call or check in now."
        else "Manual SOS triggered. Call or check in now."
        else -> "Open WithFam to view details."
    }
}

class WithFamMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (CheckInApi.auth.currentUser?.isEmailVerified != true) return
        val appCtx = applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { CheckInApi().registerDeviceToken(WithFamNotifications.deviceId(appCtx), token) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val eventId = data["eventId"] ?: message.messageId.orEmpty()
        val type = data["type"].orEmpty()
        val subjectUid = data["subject"].orEmpty()
        val subjectName = data["subjectName"].orEmpty().ifBlank { "Family member" }
        val placeLabel = data["placeLabel"].orEmpty().ifBlank { "saved place" }
        val title = message.notification?.title?.takeIf { it.isNotBlank() }
            ?: WithFamNotifications.formatTitle(type, subjectName, placeLabel)
        val body = message.notification?.body?.takeIf { it.isNotBlank() }
            ?: WithFamNotifications.formatBody(type, placeLabel)
        WithFamNotifications.showEventNotification(applicationContext, eventId, type, title, body, subjectUid)
    }
}
