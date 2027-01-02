package app.withfam.mobile

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.*
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Manrope
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.ArrowRight3
import io.github.rabehx.iconsax.outline.Clock
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal fun nextArrivalTime(now: ZonedDateTime, minute: Int): ZonedDateTime {
    require(minute in 0..1439)
    val time = LocalTime.of(minute / 60, minute % 60)
    val today = now.toLocalDate().atTime(time).atZone(now.zone)
    return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
}

internal fun expectedArrivalKey(admin: String, cid: String, subject: String) =
    "expectedArrival.$admin.$cid.$subject"

class ExpectedArrivalWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val admin = inputData.getString("admin") ?: return Result.failure()
        val cid = inputData.getString("circle") ?: return Result.failure()
        val subject = inputData.getString("subject") ?: return Result.failure()
        val place = inputData.getString("place") ?: return Result.failure()
        val due = inputData.getLong("due", 0)
        val since = inputData.getLong("since", 0)
        val now = System.currentTimeMillis()
        if (now < due) return Result.retry()
        if (now - due > 3600000L || CheckInApi.auth.currentUser?.uid != admin) return Result.success()
        return try {
            val (person, destination) = CheckInApi().unconfirmedArrival(admin, cid, subject, place, since)
                ?: return Result.success()
            val scheduled = EncryptedCheckInQueueStore(applicationContext).preferences
                .getLong(expectedArrivalKey(admin, cid, subject), 0L)
            if (!isStopped && scheduled == due && CheckInApi.auth.currentUser?.uid == admin) {
                val time = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(due))
                WithFamNotifications.showEventNotification(applicationContext, id.toString(), "EXPECTED_ARRIVAL",
                    "Arrival not confirmed", "No arrival update for ${person.name} at ${destination.label} by $time. Check in with them.",
                    subject, person)
            }
            Result.success()
        } catch (_: ApiFailure) { Result.success() }
          catch (_: java.io.IOException) { Result.retry() }
    }
}

@Composable
internal fun ExpectedArrival(m: FamilyModel, person: Person) {
    val admin = m.currentUid ?: return
    val family = m.family ?: return
    val cid = family.id ?: return
    if (!family.isAdmin(admin) || !person.sharesLocation || BubblePrivacy.isPeerBubbled(person) || m.places.isEmpty()) return
    val context = LocalContext.current
    val prefs = remember(context) { EncryptedCheckInQueueStore(context.applicationContext).preferences }
    val manager = remember(context) { WorkManager.getInstance(context) }
    val key = expectedArrivalKey(admin, cid, person.id)
    val jobs by remember(key) { manager.getWorkInfosForUniqueWorkFlow(key) }.collectAsState(emptyList())
    val pending = jobs.firstOrNull { !it.state.isFinished }
    fun tag(prefix: String) = pending?.tags?.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)
    val current = tag("place:")
    val due = tag("due:")?.toLongOrNull()
    val fmt = DateTimeFormatter.ofPattern("EEE, d MMM · h:mm a").withZone(ZoneId.systemDefault())
    val label = m.places.find { it.id == current }?.label
    var editing by remember(key) { mutableStateOf(false) }
    val dark = WithFamTheme.isDark
    Surface(
        onClick = { editing = true },
        shape = RoundedCornerShape(22.dp),
        color = WithFamTheme.colors.cardSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Coral.copy(alpha = if (dark) 0.22f else 0.11f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Iconsax.Outline.Clock, null, Modifier.size(20.dp), tint = Coral)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Expected arrival",
                    fontFamily = Manrope,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    if (due != null && label != null) "$label · ${fmt.format(Instant.ofEpochMilli(due))}"
                    else "Set a time to check on ${person.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Iconsax.Outline.ArrowRight3,
                null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
        }
    }
    if (!editing) return
    val patterns = m.arrivalPatterns.filter { it.subject == person.id }
    var selected by remember(key) { mutableStateOf(current ?: patterns.maxByOrNull { it.sampleCount }?.placeId) }
    val target = m.places.find { it.id == selected } ?: m.places.first()
    val suggestion = patterns.find { it.placeId == target.id }
    val now = ZonedDateTime.now()
    var whenDue by remember(key, target.id) {
        mutableStateOf(if (current == target.id && due != null && due > System.currentTimeMillis())
            Instant.ofEpochMilli(due).atZone(now.zone)
            else suggestion?.let { nextArrivalTime(now, it.typicalMinute) } ?: now.plusMinutes(30).withSecond(0).withNano(0))
    }
    val notifications = context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
    FamModalSheet(
        title = "Expected arrival",
        subtitle = "Remind me once on this phone if there’s no arrival update for ${person.name}.",
        onDismissRequest = { editing = false },
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            m.places.forEach { place ->
                val isSelected = target.id == place.id
                Surface(
                    onClick = { selected = place.id },
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = if (isSelected) Coral.copy(alpha = if (dark) 0.25f else 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        place.label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) Coral else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (suggestion != null) {
            Text(
                "Usually arrives around ${suggestion.formatTypical()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ClayOutlineButton(
            label = fmt.format(whenDue),
            height = 48.dp,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                TimePickerDialog(context, { _, h, min ->
                    whenDue = nextArrivalTime(ZonedDateTime.now(), h * 60 + min)
                }, whenDue.hour, whenDue.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
            },
        )
        if (!notifications) {
            Text("Allow WithFam notifications first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        ClayButton(
            label = if (pending == null) "Set reminder" else "Save changes",
            enabled = notifications,
            modifier = Modifier.fillMaxWidth(),
            height = 50.dp,
            onClick = {
                val start = System.currentTimeMillis()
                val end = whenDue.toInstant().toEpochMilli()
                if (end <= start) {
                    android.widget.Toast.makeText(context, "Choose a future time", android.widget.Toast.LENGTH_SHORT).show()
                    return@ClayButton
                }
                val request = OneTimeWorkRequestBuilder<ExpectedArrivalWorker>()
                    .setInitialDelay(end - start, TimeUnit.MILLISECONDS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInputData(workDataOf("admin" to admin, "circle" to cid, "subject" to person.id,
                        "place" to target.id, "due" to end, "since" to start))
                    .addTag("place:${target.id}").addTag("due:$end").build()
                prefs.edit().putLong(key, end).apply()
                manager.enqueueUniqueWork(key, ExistingWorkPolicy.REPLACE, request)
                editing = false
            },
        )
        if (pending != null) {
            TextButton(
                onClick = {
                    prefs.edit().remove(key).apply()
                    manager.cancelUniqueWork(key)
                    editing = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Remove reminder", color = MaterialTheme.colorScheme.error) }
        }
    }
}
