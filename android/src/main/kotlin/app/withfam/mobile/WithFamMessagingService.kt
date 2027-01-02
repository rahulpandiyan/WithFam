package app.withfam.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.LocusId
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Icon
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
    const val POWER_CHANNEL = "battery_updates_v5"
    const val ARRIVED_CHANNEL = "place_arrived_v8"
    const val DEPARTED_CHANNEL = "place_departed_v8"
    const val DRIVE_START_CHANNEL = "drive_start_v8"
    const val TRIP_SUMMARY_CHANNEL = "trip_summary_v5"
    const val ROUTINE_CHANNEL = "routine_alerts_v5"
    const val SOS_CHANNEL = "sos_alerts_v8"

    private const val SEEN_KEY = "seen_event_ids"
    private const val DEVICE_ID_KEY = "fcm_device_id"

    // Use resource NAME URI (not numeric R.raw ID) so sounds never break when AAPT2 renumbers resources.
    private fun soundUri(context: Context, rawName: String): Uri =
        Uri.parse("android.resource://${context.packageName}/raw/$rawName")

    private fun notifAudio(usage: Int = AudioAttributes.USAGE_NOTIFICATION): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    fun channelForType(type: String): String = when (type) {
        "BATTERY_LOW", "BATTERY_CRITICAL" -> POWER_CHANNEL
        "ARRIVED" -> ARRIVED_CHANNEL
        "DEPARTED" -> DEPARTED_CHANNEL
        "TRIP_START" -> DRIVE_START_CHANNEL
        "TRIP_END" -> TRIP_SUMMARY_CHANNEL
        "RIDE_CHECK", "SOS" -> SOS_CHANNEL
        else -> ROUTINE_CHANNEL
    }

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // Clean up legacy channels so Android picks up the v7/v4 user-supplied MP3s immediately.
        listOf(
            "place_alerts_v1", "sos_alerts_v1", "battery_updates_v1", "trip_summary_v1", "routine_alerts_v1",
            "place_arrived_v2", "place_departed_v2", "drive_start_v2", "sos_alerts_v2",
            "place_arrived_v3", "place_departed_v3", "drive_start_v3", "sos_alerts_v3",
            "place_arrived_v4", "place_departed_v4", "drive_start_v4", "sos_alerts_v4",
            "place_arrived_v5", "place_departed_v5", "drive_start_v5", "sos_alerts_v5",
            "place_arrived_v6", "place_departed_v6", "drive_start_v6", "sos_alerts_v6",
            "place_arrived_v7", "place_departed_v7", "drive_start_v7", "sos_alerts_v7",
            "battery_updates_v2", "trip_summary_v2", "routine_alerts_v2",
            "battery_updates_v3", "trip_summary_v3", "routine_alerts_v3",
            "battery_updates_v4", "trip_summary_v4", "routine_alerts_v4",
        ).forEach { nm.deleteNotificationChannel(it) }

        nm.createNotificationChannel(
            NotificationChannel(POWER_CHANNEL, "Family battery alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Plays when a family member's battery is low or very low."
                setSound(soundUri(context, "wf_low_battery"), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(ARRIVED_CHANNEL, "Place check-ins", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Plays when a family member arrives at a saved place."
                setSound(soundUri(context, "wf_arrived"), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(DEPARTED_CHANNEL, "Place departures", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Plays when a family member leaves a saved place."
                setSound(soundUri(context, "wf_departed"), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(DRIVE_START_CHANNEL, "Trip started", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Plays when a family member starts a trip or drive."
                setSound(soundUri(context, "wf_drive_start"), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(SOS_CHANNEL, "SOS safety alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Manual SOS and unanswered ride checks."
                setSound(soundUri(context, "wf_alert"), notifAudio(AudioAttributes.USAGE_ALARM))
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(TRIP_SUMMARY_CHANNEL, "Trip complete", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Summary of distance, duration, and speed after a ride ends."
                setSound(soundUri(context, "wf_drive_complete"), notifAudio())
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(ROUTINE_CHANNEL, "Late arrival reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminds you when a family member has not reached a usual place on time."
                setSound(soundUri(context, "wf_general_alert"), notifAudio())
                enableVibration(true)
            }
        )
    }

    private val CORAL_INT = Color.parseColor("#FF596A")
    private val PLUM_INT = Color.parseColor("#46273F")
    private val SOS_RED_INT = Color.parseColor("#B91F37")

    /** Renders a crisp circular member photo (with Coral Pop ring + real WithFam app icon badge) for notifications. */
    fun avatarBitmap(context: Context, person: Person?, fallbackName: String, type: String = "", sizePx: Int = 192): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val avatarR = sizePx * 0.49f
        val ringW = sizePx * 0.025f
        val innerR = avatarR - ringW

        val rawPhoto = person?.photo?.toBytes()?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
        val ringColor = if (type == "SOS" || type == "RIDE_CHECK") SOS_RED_INT else CORAL_INT
        canvas.drawCircle(cx, cy, avatarR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ringColor })
        if (rawPhoto != null) {
            val circleBmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val cc = Canvas(circleBmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            cc.drawCircle(cx, cy, innerR, p)
            p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            val side = minOf(rawPhoto.width, rawPhoto.height)
            val sx = (rawPhoto.width - side) / 2
            val sy = (rawPhoto.height - side) / 2
            cc.drawBitmap(rawPhoto, Rect(sx, sy, sx + side, sy + side), Rect((cx - innerR).toInt(), (cy - innerR).toInt(), (cx + innerR).toInt(), (cy + innerR).toInt()), p)
            canvas.drawBitmap(circleBmp, 0f, 0f, null)
            circleBmp.recycle()
        } else {
            canvas.drawCircle(cx, cy, innerR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PLUM_INT })
            val initial = (person?.name?.ifBlank { fallbackName } ?: fallbackName).trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = sizePx * 0.39f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val fm = tp.fontMetrics
            canvas.drawText(initial, cx, cy - (fm.ascent + fm.descent) / 2f, tp)
        }
        // Android Conversation API draws the official WithFam smallIcon badge cleanly at bottom-right.
        return out
    }

    private fun applyConversationStyle(
        context: Context,
        builder: Notification.Builder,
        senderKey: String,
        title: String,
        body: String,
        avatar: Bitmap,
        launchIntent: Intent,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val shortcutId = "wf_member_${senderKey.ifBlank { title.lowercase() }}"
        val icon = Icon.createWithBitmap(avatar)
        val sender = android.app.Person.Builder()
            .setKey(shortcutId)
            .setName(title)
            .setIcon(icon)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val sm = context.getSystemService(ShortcutManager::class.java)
                val shortcutIntent = Intent(launchIntent).apply {
                    action = Intent.ACTION_VIEW
                }
                val shortcut = ShortcutInfo.Builder(context, shortcutId)
                    .setShortLabel(title.take(24).ifBlank { "Family" })
                    .setLongLived(true)
                    .setPerson(sender)
                    .setIcon(icon)
                    .setIntent(shortcutIntent)
                    .build()
                sm?.pushDynamicShortcut(shortcut)
            }
            builder.setShortcutId(shortcutId)
            builder.setLocusId(LocusId(shortcutId))
        }
        val selfPerson = android.app.Person.Builder().setName("You").build()
        val style = Notification.MessagingStyle(selfPerson)
            .addMessage(body, timestampMs, sender)
        builder.setStyle(style)
        builder.setLargeIcon(avatar)
    }

    /** Alerts family members gently when someone misses a learned arrival window (once per day per place). */
    fun showLateArrivalNotification(context: Context, alert: LateArrivalAlert, person: Person? = null) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notifId = ("late:${alert.pattern.subject}:${alert.pattern.placeId}:${alert.dateKey}").hashCode()
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("wf_tab", "map")
            putExtra("wf_type", "LATE_ARRIVAL")
            putExtra("wf_subject_uid", alert.pattern.subject)
            putExtra("wf_title", alert.title)
            putExtra("wf_body", alert.body)
        }
        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val avatar = avatarBitmap(context, person, alert.pattern.subjectName, "LATE_ARRIVAL")
        val builder = Notification.Builder(context, ROUTINE_CHANNEL)
            .setSmallIcon(R.drawable.ic_withfam_notification)
            .setColor(CORAL_INT)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setShowWhen(true)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
        applyConversationStyle(context, builder, alert.pattern.subject, alert.title, alert.body, avatar, launchIntent)
        val notif = builder.build()
        nm.notify(notifId, notif)
    }

    /** Shows an immediate local summary notification after an automatically detected trip ends. */
    fun showTripSummaryNotification(context: Context, trip: AutoTrip) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val dist = if (trip.distanceMeters < 1000.0) "${trip.distanceMeters.toInt()} m"
        else String.format(java.util.Locale.US, "%.1f km", trip.distanceMeters / 1000.0)
        val route = when {
            trip.startPlace != null && trip.endPlace != null -> "${trip.startPlace} → ${trip.endPlace}"
            trip.startPlace != null -> "From ${trip.startPlace}"
            trip.endPlace != null -> "To ${trip.endPlace}"
            else -> "${trip.mode} trip"
        }
        val title = "Trip complete"
        val body = buildString {
            append("🏁 $route · $dist in ${trip.durationMinutes} min")
            if (trip.avgSpeedKmh > 0) append(" · Avg ${trip.avgSpeedKmh}")
            if (trip.peakSpeedKmh > 0) append(" · Top ${trip.peakSpeedKmh} km/h")
        }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("wf_tab", "journeys")
            putExtra("wf_type", "TRIP_SUMMARY")
            putExtra("wf_event_id", trip.id)
            putExtra("wf_title", title)
            putExtra("wf_body", body)
        }
        val openIntent = PendingIntent.getActivity(
            context,
            trip.id.hashCode(),
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = Notification.Builder(context, TRIP_SUMMARY_CHANNEL)
            .setSmallIcon(R.drawable.ic_withfam_notification)
            .setColor(CORAL_INT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        nm.notify(trip.id.hashCode(), notif)
    }

    fun deviceId(context: Context): String {
        val prefs = EncryptedCheckInQueueStore(context).preferences
        return prefs.getString(DEVICE_ID_KEY, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(DEVICE_ID_KEY, it).apply()
        }
    }

    fun syncCurrentToken(context: Context) {
        val owner = CheckInApi.auth.currentUser?.takeIf { it.isEmailVerified }?.uid ?: return
        val work = androidx.work.OneTimeWorkRequestBuilder<RefreshPushToken>()
            .setConstraints(androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .setInputData(androidx.work.workDataOf("owner" to owner))
            .build()
        androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
            "push-token-$owner", androidx.work.ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    fun showEventNotification(
        context: Context,
        eventId: String,
        type: String,
        title: String,
        body: String,
        subjectUid: String = "",
        person: Person? = null,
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
            "RIDE_CHECK", "RIDE_REPLY", "SOS", "DAILY_OK" -> "safety"
            "ARRIVED", "DEPARTED", "BATTERY_LOW", "BATTERY_CRITICAL", "CIRCLE_MSG", "EXPECTED_ARRIVAL" -> "map"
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
        val avatar = avatarBitmap(context, person, title, type)
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_withfam_notification)
            .setColor(if (type == "SOS" || type == "RIDE_CHECK") SOS_RED_INT else CORAL_INT)
            .setContentTitle(title)
            .setContentText(body)
            .setShowWhen(true)
            .setGroup("wf_family_alerts")
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(if (type == "SOS") Notification.CATEGORY_ALARM else Notification.CATEGORY_MESSAGE)
        applyConversationStyle(context, builder, subjectUid, title, body, avatar, launchIntent)
        val notif = builder.build()
        nm.notify(eventId.hashCode(), notif)
    }

    /** Clean, scannable title: just the family member's name (Android already shows app name + timestamp). */
    fun formatTitle(type: String, subjectName: String, placeLabel: String): String =
        subjectName.trim().ifBlank { "Family member" }

    /** Short, clear, catchy status line with expressive emoji and no redundant clock time. */
    fun formatBody(type: String, placeLabel: String, observedAt: java.time.Instant? = null): String {
        val place = placeLabel.trim().ifBlank { "saved place" }
        return when (type) {
            "BATTERY_LOW" -> if (placeLabel.isNotBlank()) "⚠️ Low battery · ${placeLabel.trim()}% left" else "⚠️ Low battery"
            "BATTERY_CRITICAL" -> if (placeLabel.isNotBlank()) "⚠️ Very low battery · ${placeLabel.trim()}% left" else "⚠️ Very low battery"
            "ARRIVED" -> "📍 Now at $place"
            "DEPARTED" -> "💨 Just left $place"
            "TRIP_START" -> if (placeLabel.isNotBlank()) "🛵 On the way to ${placeLabel.trim()}" else "🛵 On the move"
            "TRIP_END" -> "🏁 ${placeLabel.trim().ifBlank { "Trip complete" }}"
            "RIDE_CHECK" -> "⚠️ Possible impact (unconfirmed) — please call"
            "RIDE_REPLY" -> "✅ Responded to ride check"
            "DAILY_OK" -> "☀️ Checked in: I’m OK"
            "RING_PHONE" -> "🔔 Ringing your phone"
            "ON_MY_WAY" -> "🏠 On the way to ${placeLabel.trim().ifBlank { "Home" }}"
            "CIRCLE_MSG" -> placeLabel.trim().ifBlank { "Open WithFam for details" }
            "SOS" -> if (placeLabel.isNotBlank()) "🚨 Needs help near ${placeLabel.trim()}" else "🚨 Needs help right now"
            else -> "Open WithFam for details"
        }
    }
}

class WithFamMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        WithFamNotifications.syncCurrentToken(applicationContext)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val eventId = data["eventId"] ?: message.messageId.orEmpty()
        val type = data["type"].orEmpty()
        val subjectUid = data["subject"].orEmpty()
        val subjectName = data["subjectName"].orEmpty().ifBlank { "Family member" }
        val placeLabel = data["placeLabel"].orEmpty().ifBlank { if (type in setOf("ARRIVED", "DEPARTED")) "saved place" else "" }
        val observedAtMs = data["observedAt"]?.toLongOrNull() ?: 0L
        val observedAt = observedAtMs.takeIf { it > 0L }?.let { java.time.Instant.ofEpochMilli(it) }
        // FR-62: Honest opt-in Remote Ringer — silently ignored unless owner turned it on.
        if (type == "RING_PHONE") {
            val myUid = CheckInApi.auth.currentUser?.uid
            val targetUid = data["placeLabel"].orEmpty().ifBlank { data["placeId"].orEmpty() }
            if (RemoteRingerStore.shouldTriggerRing(
                    enabled = RemoteRingerStore.isEnabled(applicationContext),
                    targetUid = targetUid,
                    myUid = myUid,
                    observedAtMs = observedAtMs,
                )
            ) {
                RemoteRinger.startRinging(applicationContext, subjectName)
            }
            return
        }
        val title = data["title"]?.takeIf { it.isNotBlank() }
            ?: message.notification?.title?.takeIf { it.isNotBlank() }
            ?: WithFamNotifications.formatTitle(type, subjectName, placeLabel)
        val body = data["body"]?.takeIf { it.isNotBlank() }
            ?: message.notification?.body?.takeIf { it.isNotBlank() }
            ?: WithFamNotifications.formatBody(type, placeLabel, observedAt)
        val person = if (subjectUid.isNotBlank()) runCatching {
            val prefs = EncryptedCheckInQueueStore(applicationContext).preferences
            val raw = prefs.getString("cached_family", null)
            val cid = raw?.let { org.json.JSONObject(it).optString("id") }?.takeIf { it.isNotBlank() }
            if (cid != null) {
                val snap = com.google.android.gms.tasks.Tasks.await(
                    com.google.firebase.firestore.FirebaseFirestore.getInstance()
                        .collection("wfCircles").document(cid)
                        .collection("members").document(subjectUid).get(),
                    2500L,
                    java.util.concurrent.TimeUnit.MILLISECONDS,
                )
                Person(subjectUid, snap.getString("name").orEmpty().ifBlank { subjectName }, false, snap.getBlob("photo"))
            } else null
        }.getOrNull() else null
        WithFamNotifications.showEventNotification(applicationContext, eventId, type, title, body, subjectUid, person)
    }
}

class RefreshPushToken(context: Context, params: androidx.work.WorkerParameters) :
    androidx.work.Worker(context, params) {
    override fun doWork(): Result {
        val owner = inputData.getString("owner") ?: return Result.failure()
        if (CheckInApi.auth.currentUser?.uid != owner) return Result.success()
        return try {
            CheckInApi().syncDeviceToken(owner, WithFamNotifications.deviceId(applicationContext))
            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }
}
