package app.withfam.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lightweight arrival history sample (no coordinates stored). */
data class ArrivalSample(
    val subject: String,
    val subjectName: String,
    val placeId: String,
    val placeLabel: String,
    val observedAtMs: Long,
)

enum class PatternConfidence { LOW, MEDIUM, HIGH }

data class ArrivalPattern(
    val subject: String,
    val subjectName: String,
    val placeId: String,
    val placeLabel: String,
    val typicalMinute: Int,
    val windowStartMinute: Int,
    val windowEndMinute: Int,
    val graceMinutes: Int = 15,
    val sampleCount: Int,
    val confidence: PatternConfidence,
    val isWeekdayPattern: Boolean,
) {
    val alertAfterMinute: Int get() = windowEndMinute + graceMinutes

    fun formatWindow(): String = "${formatMinute(windowStartMinute)} – ${formatMinute(windowEndMinute)}"

    fun formatTypical(): String = formatMinute(typicalMinute)

    companion object {
        fun formatMinute(minuteOfDay: Int): String {
            val wrapped = ((minuteOfDay % 1440) + 1440) % 1440
            val hour24 = wrapped / 60
            val min = wrapped % 60
            val amPm = if (hour24 < 12) "AM" else "PM"
            val hour12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            return "$hour12:${min.toString().padStart(2, '0')} $amPm"
        }
    }
}

data class LateArrivalAlert(
    val pattern: ArrivalPattern,
    val dateKey: String,
    val title: String,
    val body: String,
)

/**
 * Pure-Kotlin statistical predictor that learns each family member's usual
 * arrival window per saved place (e.g., Home 5:00 PM – 5:45 PM) using robust
 * median + MAD (resists one-off late nights), separating weekdays vs weekends
 * once enough visits exist.
 *
 * Never claims danger or safety from silence—only alerts when a learned
 * arrival window has passed without a recorded arrival.
 */
object ArrivalPatternModel {
    const val MIN_SAMPLES = 3
    private const val MIN_HALF_WINDOW = 15
    private const val MAX_HALF_WINDOW = 60
    private const val MAX_ALERT_LOOKAHEAD_MIN = 180

    fun learnPatterns(
        samples: List<ArrivalSample>,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ArrivalPattern> {
        val today = now.atZone(zone).toLocalDate()
        val targetWeekday = isWeekday(today.dayOfWeek)
        val grouped = samples
            .filter { it.placeId.isNotBlank() && it.subject.isNotBlank() }
            .groupBy { it.subject to it.placeId }

        return grouped.values.mapNotNull { group ->
            val deduped = group
                .distinctBy { it.observedAtMs.toString() + ":" + it.placeId }
                .sortedByDescending { it.observedAtMs }
            if (deduped.size < MIN_SAMPLES) return@mapNotNull null

            val matchingDayType = deduped.filter {
                isWeekday(Instant.ofEpochMilli(it.observedAtMs).atZone(zone).dayOfWeek) == targetWeekday
            }
            val useDaySpecific = matchingDayType.size >= MIN_SAMPLES
            val chosen = if (useDaySpecific) matchingDayType else deduped

            val minutes = chosen.map { sample ->
                val zdt = Instant.ofEpochMilli(sample.observedAtMs).atZone(zone)
                zdt.hour * 60 + zdt.minute
            }.sorted()

            val med = median(minutes)
            // Keep spreads tight & realistic even with outliers using MAD (scaled to ~IQR/sigma).
            val mad = median(minutes.map { abs(it - med) })
            val halfWindow = (mad * 1.4826).roundToInt().coerceIn(MIN_HALF_WINDOW, MAX_HALF_WINDOW)
            val start = (med - halfWindow).coerceIn(0, 1439)
            val end = (med + halfWindow).coerceIn(start + 15, 1439)
            val latest = deduped.first()

            val confidence = when {
                chosen.size >= 9 -> PatternConfidence.HIGH
                chosen.size >= 5 -> PatternConfidence.MEDIUM
                else -> PatternConfidence.LOW
            }
            ArrivalPattern(
                subject = latest.subject,
                subjectName = latest.subjectName.ifBlank { "Family member" },
                placeId = latest.placeId,
                placeLabel = latest.placeLabel.ifBlank { "saved place" },
                typicalMinute = med,
                windowStartMinute = start,
                windowEndMinute = end,
                graceMinutes = 15,
                sampleCount = chosen.size,
                confidence = confidence,
                isWeekdayPattern = useDaySpecific && targetWeekday,
            )
        }.sortedBy { it.typicalMinute }
    }

    /** Returns alerts for any learned pattern whose window + grace has passed today with no arrival yet. */
    fun checkLateArrivals(
        patterns: List<ArrivalPattern>,
        events: List<CircleEvent>,
        presentAtPlace: (subject: String, placeId: String) -> Boolean,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        excludeSubject: String? = null,
    ): List<LateArrivalAlert> {
        val zdt = now.atZone(zone)
        val today = zdt.toLocalDate()
        val nowMinute = zdt.hour * 60 + zdt.minute
        val dateKey = today.toString()

        return patterns.mapNotNull { pattern ->
            if (excludeSubject != null && pattern.subject == excludeSubject) return@mapNotNull null
            if (nowMinute < pattern.alertAfterMinute || nowMinute > pattern.alertAfterMinute + MAX_ALERT_LOOKAHEAD_MIN) {
                return@mapNotNull null
            }
            val alreadyArrivedToday = events.any { ev ->
                ev.subject == pattern.subject &&
                    ev.placeId == pattern.placeId &&
                    ev.type == "ARRIVED" &&
                    ev.observedAt.atZone(zone).toLocalDate() == today
            }
            if (alreadyArrivedToday || presentAtPlace(pattern.subject, pattern.placeId)) {
                return@mapNotNull null
            }
            val title = "Arrival unconfirmed · ${pattern.subjectName} at ${pattern.placeLabel}"
            val body = "Usually arrives ${pattern.formatWindow()}."
            LateArrivalAlert(
                pattern = pattern,
                dateKey = dateKey,
                title = title,
                body = body,
            )
        }
    }

    private fun isWeekday(day: DayOfWeek): Boolean =
        day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY

    private fun median(sortedValues: List<Int>): Int {
        val n = sortedValues.size
        if (n == 0) return 0
        val mid = n / 2
        return if (n % 2 == 1) sortedValues[mid]
        else ((sortedValues[mid - 1] + sortedValues[mid]) / 2.0).roundToInt()
    }
}

/** Encrypted local arrival-sample cache so learning persists beyond Firestore's latest-25 cap. */
object ArrivalHistoryStore {
    private const val PREF_KEY = "wf_arrival_samples_json"
    private const val ALERTED_KEY = "wf_late_alerted_keys"
    private const val MAX_SAMPLES = 200

    fun load(context: Context): List<ArrivalSample> {
        val raw = runCatching {
            EncryptedCheckInQueueStore(context).preferences.getString(PREF_KEY, null)
        }.getOrNull() ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ArrivalSample(
                    subject = o.getString("subject"),
                    subjectName = o.optString("subjectName", "Family member"),
                    placeId = o.getString("placeId"),
                    placeLabel = o.optString("placeLabel", "saved place"),
                    observedAtMs = o.getLong("at"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun mergeFromEvents(context: Context, events: List<CircleEvent>): List<ArrivalSample> {
        val incoming = events
            .filter { it.type == "ARRIVED" && it.placeId.isNotBlank() }
            .map {
                ArrivalSample(
                    subject = it.subject,
                    subjectName = it.subjectName,
                    placeId = it.placeId,
                    placeLabel = it.placeLabel,
                    observedAtMs = it.observedAt.toEpochMilli(),
                )
            }
        val merged = (load(context) + incoming)
            .distinctBy { "${it.subject}:${it.placeId}:${it.observedAtMs / 60_000L}" }
            .sortedByDescending { it.observedAtMs }
            .take(MAX_SAMPLES)
        runCatching {
            val arr = JSONArray()
            merged.forEach { s ->
                arr.put(
                    JSONObject()
                        .put("subject", s.subject)
                        .put("subjectName", s.subjectName)
                        .put("placeId", s.placeId)
                        .put("placeLabel", s.placeLabel)
                        .put("at", s.observedAtMs)
                )
            }
            EncryptedCheckInQueueStore(context).preferences
                .edit()
                .putString(PREF_KEY, arr.toString())
                .apply()
        }
        return merged
    }

    fun shouldAlert(context: Context, alert: LateArrivalAlert): Boolean {
        val prefs = EncryptedCheckInQueueStore(context).preferences
        val key = "${alert.pattern.subject}:${alert.pattern.placeId}:${alert.dateKey}"
        val seen = prefs.getStringSet(ALERTED_KEY, emptySet()).orEmpty()
        return key !in seen
    }

    fun markAlerted(context: Context, alert: LateArrivalAlert) {
        val prefs = EncryptedCheckInQueueStore(context).preferences
        val key = "${alert.pattern.subject}:${alert.pattern.placeId}:${alert.dateKey}"
        val today = LocalDate.now().toString()
        val kept = prefs.getStringSet(ALERTED_KEY, emptySet()).orEmpty()
            .filter { it.endsWith(today) }
            .toMutableSet()
        kept.add(key)
        prefs.edit().putStringSet(ALERTED_KEY, kept).apply()
    }
}
