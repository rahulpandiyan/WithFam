package app.withfam.mobile

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.WithFamTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class TrafficRouteSegment(
    val level: TrafficLevel,
    val points: List<Pair<Double, Double>>,
)

data class RouteTrafficEstimate(
    val destinationLabel: String,
    val distanceMeters: Double,
    val trafficDurationSec: Double,
    val baseDurationSec: Double?,
    val delayMinutes: Int,
    val etaInstant: Instant,
    val level: TrafficLevel,
    val points: List<Pair<Double, Double>>,
    val segments: List<TrafficRouteSegment> = emptyList(),
    val encodedGeometry: String = "",
)

/**
 * Builds merged per-segment traffic runs from Mappls `LegAnnotation` arrays so the map
 * renders real green / amber / red congestion along each stretch of road instead of one solid color.
 */
fun buildTrafficSegments(
    points: List<Pair<Double, Double>>,
    congestion: List<String>?,
    durations: List<Double>?,
    baseDurations: List<Double>?,
    fallbackLevel: TrafficLevel,
): List<TrafficRouteSegment> {
    if (points.size < 2) return emptyList()
    val segCount = points.size - 1

    fun levelAt(idx: Int): TrafficLevel {
        val raw = congestion?.getOrNull(idx)?.lowercase(Locale.ROOT)
        when (raw) {
            "severe", "heavy" -> return TrafficLevel.HEAVY
            "moderate" -> return TrafficLevel.SLOW
            "low" -> return TrafficLevel.CLEAR
        }
        val d = durations?.getOrNull(idx)
        val b = baseDurations?.getOrNull(idx)
        if (d != null && b != null && b > 0.2) {
            val ratio = d / b
            return when {
                ratio >= 1.45 -> TrafficLevel.HEAVY
                ratio >= 1.20 -> TrafficLevel.SLOW
                ratio >= 1.08 -> TrafficLevel.MODERATE
                else -> TrafficLevel.CLEAR
            }
        }
        return fallbackLevel
    }

    val merged = mutableListOf<TrafficRouteSegment>()
    var runLevel = levelAt(0)
    var runPoints = mutableListOf(points[0], points[1])
    for (i in 1 until segCount) {
        val lvl = levelAt(i)
        if (lvl == runLevel) {
            runPoints.add(points[i + 1])
        } else {
            merged.add(TrafficRouteSegment(runLevel, runPoints.toList()))
            runLevel = lvl
            runPoints = mutableListOf(points[i], points[i + 1])
        }
    }
    merged.add(TrafficRouteSegment(runLevel, runPoints.toList()))
    return merged
}

private val etaClockFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())

fun classifyRouteDelay(trafficSec: Double, baseSec: Double?): Pair<TrafficLevel, Int> {
    val safeTraffic = trafficSec.coerceAtLeast(0.0)
    if (baseSec == null || baseSec <= 30.0) return TrafficLevel.CLEAR to 0
    val delayMin = max(0, ((safeTraffic - baseSec) / 60.0).roundToInt())
    val ratio = safeTraffic / baseSec
    val level = when {
        delayMin >= 10 || ratio >= 1.45 -> TrafficLevel.HEAVY
        delayMin >= 4 || ratio >= 1.20 -> TrafficLevel.SLOW
        delayMin >= 1 -> TrafficLevel.MODERATE
        else -> TrafficLevel.CLEAR
    }
    return level to delayMin
}

fun formatRouteDistance(meters: Double): String =
    if (meters < 1000.0) "${meters.roundToInt()} m"
    else String.format(Locale.US, "%.1f km", meters / 1000.0)

fun formatEtaClock(instant: Instant): String = etaClockFmt.format(instant)

fun formatDelayLabel(est: RouteTrafficEstimate): String = when {
    est.delayMinutes >= 1 -> "+${est.delayMinutes} min traffic"
    est.baseDurationSec != null -> "No major delay"
    else -> "Live ETA"
}

/** Decodes Google/OSRM/Mappls encoded polyline strings into `(lat, lon)` pairs. */
fun decodePolyline(encoded: String, precision: Double = 1e6): List<Pair<Double, Double>> {
    if (encoded.isBlank()) return emptyList()
    val coords = mutableListOf<Pair<Double, Double>>()
    var index = 0
    val len = encoded.length
    var lat = 0
    var lon = 0
    while (index < len) {
        var result = 0
        var shift = 0
        var b: Int
        do {
            if (index >= len) return coords
            b = encoded[index++].code - 63
            result = result or ((b and 0x1f) shl shift)
            shift += 5
        } while (b >= 0x20)
        val dlat = if ((result and 1) != 0) (result shr 1).inv() else result shr 1
        lat += dlat

        result = 0
        shift = 0
        do {
            if (index >= len) return coords
            b = encoded[index++].code - 63
            result = result or ((b and 0x1f) shl shift)
            shift += 5
        } while (b >= 0x20)
        val dlon = if ((result and 1) != 0) (result shr 1).inv() else result shr 1
        lon += dlon

        coords.add((lat / precision) to (lon / precision))
    }
    return coords
}

@Composable
internal fun RouteTrafficCard(
    estimate: RouteTrafficEstimate,
    onViewRoute: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = WithFamTheme.isDark
    val badgeColor = trafficColor(estimate.level, dark)
    val mins = max(1, (estimate.trafficDurationSec / 60.0).roundToInt())
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "To ${estimate.destinationLabel}",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        "ETA ${formatEtaClock(estimate.etaInstant)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = badgeColor.copy(alpha = if (dark) 0.20f else 0.12f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).background(badgeColor, CircleShape))
                        Text(
                            formatDelayLabel(estimate),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "$mins min · ${formatRouteDistance(estimate.distanceMeters)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                androidx.compose.material3.TextButton(
                    onClick = onViewRoute,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 32.dp),
                ) {
                    Text(
                        "View route",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = app.withfam.mobile.ui.Coral,
                    )
                }
            }
            if (estimate.segments.size > 1) {
                TrafficLegendRow()
            }
        }
    }
}

enum class TrafficLevel {
    HEAVY,
    SLOW,
    MODERATE,
    CLEAR,
}

data class TrafficCondition(
    val level: TrafficLevel,
    val label: String,
    val detail: String,
    val speedKmh: Int,
)

/**
 * Assesses road-flow conditions purely from a fresh GPS pin while away from saved places.
 * Never infers traffic for someone who is parked, walking, stale (>3 min), or at a saved place.
 */
fun assessTraffic(
    pin: Pin,
    ageSeconds: Long,
    atSavedPlace: Boolean,
): TrafficCondition? {
    if (atSavedPlace || ageSeconds > 180L || ageSeconds < -30L) return null
    val speedMps = pin.speed ?: return null
    val travel = pin.travel
    if (travel == Travel.WALK || travel == Travel.RUN || travel == Travel.STILL || travel == Travel.CYCLE || travel == Travel.RAIL) return null

    val kmh = (speedMps * 3.6).roundToInt()
    if (kmh <= 0) return null

    return when {
        kmh in 1..10 && (pin.inTransit(ageSeconds) || travel != null || kmh >= 3) -> TrafficCondition(
            level = TrafficLevel.HEAVY,
            label = "Heavy traffic",
            detail = "Moving slowly · $kmh km/h",
            speedKmh = kmh,
        )
        kmh in 11..22 -> TrafficCondition(
            level = TrafficLevel.SLOW,
            label = "Slow traffic",
            detail = "Moving at $kmh km/h",
            speedKmh = kmh,
        )
        kmh in 23..35 -> TrafficCondition(
            level = TrafficLevel.MODERATE,
            label = "Moderate flow",
            detail = "Moving at $kmh km/h",
            speedKmh = kmh,
        )
        kmh > 35 -> TrafficCondition(
            level = TrafficLevel.CLEAR,
            label = "Clear road",
            detail = "Moving smoothly · $kmh km/h",
            speedKmh = kmh,
        )
        else -> null
    }
}

internal fun trafficColor(level: TrafficLevel, dark: Boolean): Color = when (level) {
    TrafficLevel.HEAVY -> if (dark) Color(0xFFF87171) else Color(0xFFDC2626)
    TrafficLevel.SLOW -> if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
    TrafficLevel.MODERATE -> if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    TrafficLevel.CLEAR -> if (dark) Color(0xFF4ADE80) else Color(0xFF16A34A)
}

internal fun openLiveTrafficInGoogleMaps(
    context: Context,
    lat: Double,
    lon: Double,
    zoom: Int = 14,
) {
    val center = String.format(Locale.US, "%.4f,%.4f", lat, lon)
    val uri = Uri.parse("https://www.google.com/maps/@").buildUpon()
        .appendQueryParameter("api", "1")
        .appendQueryParameter("map_action", "map")
        .appendQueryParameter("center", center)
        .appendQueryParameter("zoom", zoom.coerceIn(11, 16).toString())
        .appendQueryParameter("layer", "traffic")
        .build()
    val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        setPackage("com.google.android.apps.maps")
    }
    try {
        context.startActivity(mapsIntent)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Install Google Maps or a browser to view live traffic.", Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
internal fun TrafficBadgePill(
    condition: TrafficCondition,
    modifier: Modifier = Modifier,
) {
    val color = trafficColor(condition.level, WithFamTheme.isDark)
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = color.copy(alpha = if (WithFamTheme.isDark) 0.18f else 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .background(color, CircleShape)
            )
            Text(
                text = "${condition.label} · ${condition.speedKmh} km/h",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = color,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun TrafficLegendRow(modifier: Modifier = Modifier) {
    val dark = WithFamTheme.isDark
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            "Clear" to trafficColor(TrafficLevel.CLEAR, dark),
            "Slow" to trafficColor(TrafficLevel.SLOW, dark),
            "Heavy" to trafficColor(TrafficLevel.HEAVY, dark),
        ).forEach { (label, color) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size(width = 10.dp, height = 4.dp).background(color, CircleShape))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
