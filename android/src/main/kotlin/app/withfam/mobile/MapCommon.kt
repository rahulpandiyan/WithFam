package app.withfam.mobile

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.math.*

data class FamilyMapState(
    val pins: List<Pin>,
    val members: List<Person>,
    val now: Long,
    val granted: Boolean,
    val places: List<CirclePlace> = emptyList(),
)

internal fun matchCirclePlace(places: List<CirclePlace>, lat: Double, lon: Double): CirclePlace? =
    places.filter { p ->
        ArrivalEngine.haversineMeters(lat, lon, p.lat, p.lon) <= p.radiusMeters
    }.minByOrNull { p ->
        ArrivalEngine.haversineMeters(lat, lon, p.lat, p.lon)
    }

@Composable
fun rememberFamilyMapState(m: FamilyModel): FamilyMapState {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current
    var mine by remember { mutableStateOf<Pin?>(null) }
    var granted by remember { mutableStateOf(false) }
    val tracking = LiveLocationService.active.isNotEmpty()
    // Use the foreground listener only while the sharing service lacks a recent fix.
    val serviceFix = if (tracking) LiveLocationService.lastFix else null
    val serviceFresh = serviceFix != null && now - serviceFix.time.toEpochMilli() in -30000L..120000L
    LaunchedEffect(granted, serviceFresh) {
        (context as LifecycleOwner).lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            granted = context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!granted || serviceFresh) {
                mine = null
                return@repeatOnLifecycle
            }
            val gps = context.getSystemService(LocationManager::class.java)
            val listener = object : LocationListener {
                override fun onLocationChanged(point: Location) {
                    if (point.accuracy > 0 && System.currentTimeMillis() - point.time in -5000..120000)
                        mine = point.localPin()
                }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) { mine = null }
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
            try {
                // Seed immediately from cached OS fix so "You" appears in <200ms instead of waiting for cold GPS.
                val seedProviders = buildList {
                    if (Build.VERSION.SDK_INT >= 31 && gps.hasProvider("fused")) add("fused")
                    add("gps")
                    add("network")
                }
                val bestCached = seedProviders.mapNotNull { provider ->
                    runCatching { gps.getLastKnownLocation(provider) }.getOrNull()
                }.filter {
                    it.accuracy > 0 && System.currentTimeMillis() - it.time in -5000..180000
                }.maxByOrNull { it.time }
                if (bestCached != null && mine == null) {
                    mine = bestCached.localPin()
                }
                if (Build.VERSION.SDK_INT >= 31 && gps.hasProvider("fused")) {
                    gps.requestLocationUpdates(
                        "fused",
                        LocationRequest.Builder(15000L)
                            .setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY).build(),
                        context.mainExecutor,
                        listener,
                    )
                } else {
                    val provider = if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == 0) "gps" else "network"
                    if (provider in gps.allProviders) gps.requestLocationUpdates(provider, 15000, 0f, listener)
                }
                awaitCancellation()
            } catch (_: SecurityException) {
                mine = null
            } finally {
                gps.removeUpdates(listener)
            }
        }
    }
    // Refresh displayed freshness gently (every 30s) instead of ticking seconds every 5s.
    LaunchedEffect(Unit) { while (true) { delay(30000); now = System.currentTimeMillis() } }
    val peers = m.family?.people.orEmpty()
    val members = listOf(Person("self", "You", photo = m.family?.photo)) + peers
    // Display local power even without an outgoing grant. This copy stays in the UI.
    var power by remember(context) { mutableStateOf(BatteryHealth.fromAndroid(context)) }
    androidx.compose.runtime.DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context, intent: android.content.Intent) {
                power = BatteryHealth.fromAndroid(ctx)
            }
        }
        context.registerReceiver(receiver, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    val local = (if (!granted) null else if (serviceFresh) serviceFix else mine ?: serviceFix)
        ?.copy(battery = power.percent, charging = power.charging)
    val pins = (listOfNotNull(local) + m.pins)
        .filter { now - it.time.toEpochMilli() < 900000 }
        .map { pin ->
            val person = members.find { it.id == pin.subject }
            if (person != null) BubblePrivacy.maskPin(pin, person, now) else pin
        }
    return FamilyMapState(
        pins = pins,
        members = members,
        now = now,
        granted = granted,
        places = m.places,
    )
}

internal fun interpolatePin(start: Pin, target: Pin, fraction: Float) = target.copy(
    lat = start.lat + (target.lat - start.lat) * fraction,
    lon = start.lon + (target.lon - start.lon) * fraction,
)

@Composable
internal fun movingPin(target: Pin): Pin {
    var displayed by remember { mutableStateOf(target) }
    var previous by remember { mutableStateOf(target) }
    LaunchedEffect(target.time, target.lat, target.lon) {
        val start = displayed
        val gap = target.time.toEpochMilli() - previous.time.toEpochMilli()
        previous = target
        val duration = LocationPolicy.animationMillis(
            gap,
            separation(start, target),
            System.currentTimeMillis() - target.time.toEpochMilli(),
        )
        if (duration > 0 && abs(target.lon - start.lon) < 180) {
            var lastFrame = -1f
            animate(0f, 1f, animationSpec = tween(duration, easing = LinearEasing)) { fraction, _ ->
                if ((fraction - lastFrame) * duration >= 32) {
                    displayed = interpolatePin(start, target, fraction)
                    lastFrame = fraction
                }
            }
        }
        displayed = target
    }
    return displayed.copy(
        battery = target.battery,
        charging = target.charging,
        travel = target.travel,
    )
}

/**
 * Tracks the phone's live compass azimuth (0–360°, 0 = North) using ROTATION_VECTOR
 * so the "You" map cone rotates smoothly as the user turns their phone.
 * Returns null if the device has no rotation/orientation sensor.
 */
@Composable
internal fun rememberDeviceHeading(): Float? {
    val context = LocalContext.current
    var azimuth by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(context) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotationSensor = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (manager == null || rotationSensor == null) {
            return@DisposableEffect onDispose {}
        }
        val rotMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var smoothed: Float? = null
        var lastEmit = 0L

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientation)
                var deg = Math.toDegrees(orientation[0].toDouble()).toFloat()
                deg = (deg + 360f) % 360f

                val prev = smoothed
                val next = if (prev == null) deg else {
                    // Shortest-angle smoothing across the 359° -> 0° wrap.
                    var delta = deg - prev
                    if (delta > 180f) delta -= 360f
                    if (delta < -180f) delta += 360f
                    (prev + delta * 0.25f + 360f) % 360f
                }
                smoothed = next
                val now = System.currentTimeMillis()
                if (now - lastEmit >= 50L && (azimuth == null || angularDiff(next, azimuth!!) >= 1.5f)) {
                    azimuth = next
                    lastEmit = now
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        manager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }

    return azimuth
}

private fun angularDiff(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return if (d > 180f) 360f - d else d
}

/**
 * Deterministic ~1 km neighborhood coarsening for Bubble privacy mode.
 * Snaps peers' coordinates to a fixed 0.01° cell center so GPS jitter cannot leak
 * an exact position while keeping the ~1.1 km circle honest and centered.
 */
internal object BubblePrivacy {
    const val BUBBLE_RADIUS_METERS = 550.0
    const val CELL_DEGREES = 0.01

    fun cellCenter(lat: Double, lon: Double): Pair<Double, Double> {
        val cLat = (floor(lat / CELL_DEGREES) + 0.5) * CELL_DEGREES
        val cLon = (floor(lon / CELL_DEGREES) + 0.5) * CELL_DEGREES
        return cLat to cLon
    }

    fun isPeerBubbled(person: Person?, nowMs: Long = System.currentTimeMillis()): Boolean =
        person != null && person.id != "self" && person.isBubbleActive(nowMs)

    fun maskPin(pin: Pin, person: Person, nowMs: Long = System.currentTimeMillis()): Pin {
        if (!isPeerBubbled(person, nowMs)) return pin
        val (cLat, cLon) = cellCenter(pin.lat, pin.lon)
        return pin.copy(
            lat = cLat,
            lon = cLon,
            accuracy = BUBBLE_RADIUS_METERS,
            speed = null,
            heading = null,
            travel = null,
        )
    }
}

/** Keeps accuracy circles clean, smooth, and visually proper (exact ±m figure is always shown on the card). */
internal fun displayRingRadiusMeters(accuracyMeters: Double, isSelf: Boolean): Double =
    if (isSelf) accuracyMeters.coerceIn(24.0, 56.0) else accuracyMeters.coerceIn(26.0, 64.0)

internal fun accuracyRingCoords(lat: Double, lon: Double, radiusMeters: Double, sides: Int = 72): List<Pair<Double, Double>> {
    val earthRadius = 6378137.0
    val latRad = Math.toRadians(lat)
    val lonRad = Math.toRadians(lon)
    val angDist = radiusMeters / earthRadius
    val ring = ArrayList<Pair<Double, Double>>(sides + 1)
    for (i in 0..sides) {
        val bearing = 2.0 * PI * (i % sides) / sides
        val destLat = asin(sin(latRad) * cos(angDist) + cos(latRad) * sin(angDist) * cos(bearing))
        val destLon = lonRad + atan2(
            sin(bearing) * sin(angDist) * cos(latRad),
            cos(angDist) - sin(latRad) * sin(destLat),
        )
        ring.add(Math.toDegrees(destLon) to Math.toDegrees(destLat))
    }
    return ring
}

/**
 * Renders a crisp teardrop pointer pin whose bottom tip anchors directly onto
 * the exact GPS coordinate (`IconAnchor.BOTTOM`). Uses original WithFam Coral Pop
 * colors, photo avatar or initial letter, white ring, and a clear "Last known"
 * tag when stale (so status isn't color-only).
 */
internal fun createAvatarPinBitmap(
    person: Person,
    isSelf: Boolean,
    isStale: Boolean,
    batteryPercent: Int?,
    dark: Boolean,
    density: Float,
    bold: Typeface?,
    regular: Typeface?,
    activity: String? = null,
    placeLabel: String? = null,
    charging: Boolean = false,
    selected: Boolean = false,
    context: Context? = null,
    showStaticTravelBadge: Boolean = true,
): Bitmap {
    val dp = { v: Float -> v * density }
    val outerR = dp(if (selected) 36f else 26f)
    val innerR = dp(if (selected) 31.5f else 22.5f)
    val pointerH = dp(if (selected) 12f else 9f)
    val shadowPad = dp(if (selected) 10f else 7.5f)
    val trimmedPlace = placeLabel?.trim()?.takeIf { it.isNotEmpty() }?.let {
        if (it.length > 16) it.take(15).trimEnd() + "…" else it
    }
    val hasTravel = !isStale && activity != null && activity != Travel.STILL.badge
    val showTravelBadge = showStaticTravelBadge && hasTravel
    val showPlaceBadge = trimmedPlace != null
    val label = when {
        isStale && trimmedPlace != null -> "$trimmedPlace · Last known"
        isStale -> "Last known"
        trimmedPlace != null -> trimmedPlace
        hasTravel -> activity
        else -> null
    }
    val badgeH = if (label != null) dp(if (selected) 23f else 20f) else 0f
    val badgeGap = if (label != null) dp(if (selected) 3f else 2f) else 0f
    val subPaint = if (label != null) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(if (selected) 12.5f else 11f)
            typeface = bold ?: Typeface.DEFAULT
            textAlign = Paint.Align.CENTER
        }
    } else null
    val pillW = if (label != null && subPaint != null) subPaint.measureText(label) + dp(if (selected) 16f else 13f) else 0f
    val sideOverflow = if (hasTravel || showPlaceBadge) dp(if (selected) 15f else 13f) else 0f
    val minPinWidth = (outerR + shadowPad + sideOverflow) * 2
    val width = if (label != null) max(minPinWidth, pillW + dp(10f)).toInt() else minPinWidth.toInt()
    // Keep the tip anchored at the measured coordinate as the label changes.
    val headTop = shadowPad + badgeH + badgeGap
    val cx = width / 2f
    val cy = headTop + outerR
    val tipY = cy + outerR + pointerH - dp(2f)
    val height = (tipY + dp(2f)).toInt().coerceAtLeast(1)

    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val ringColor = when {
        isStale -> if (dark) Color.parseColor("#8D7A8F") else Color.parseColor("#5A4B5C")
        isSelf -> if (dark) Color.parseColor("#8C527D") else Color.parseColor("#46273F")
        else -> Color.parseColor("#FF596A")
    }

    // Teardrop body: colored outer halo + crisp white inner rim + softly rounded pointer tip.
    val tipRadius = dp(if (selected) 4.2f else 3.2f)
    val baseY = cy + outerR * 0.62f
    val baseHalfW = dp(if (selected) 13.5f else 10f)
    val pointerPath = Path().apply {
        moveTo(cx - baseHalfW, baseY)
        lineTo(cx - tipRadius, tipY - tipRadius * 1.15f)
        quadTo(cx, tipY + dp(0.6f), cx + tipRadius, tipY - tipRadius * 1.15f)
        lineTo(cx + baseHalfW, baseY)
        close()
    }
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isStale) ringColor else ringColor
        setShadowLayer(dp(if (selected) 5.5f else 4.2f), 0f, dp(if (selected) 2f else 1.5f), Color.argb(if (selected) 105 else 90, 21, 11, 20))
    }
    canvas.drawPath(pointerPath, bodyPaint)
    canvas.drawCircle(cx, cy, outerR, bodyPaint)
    canvas.drawCircle(cx, cy, innerR + dp(if (selected) 2.8f else 2.2f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

    // Photo or colored initial inside the pin head.
    val rawPhoto = person.photo?.toBytes()?.let { bytes ->
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
    if (rawPhoto != null) {
        val clipPath = Path().apply { addCircle(cx, cy, innerR, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        val size = min(rawPhoto.width, rawPhoto.height)
        val sx = (rawPhoto.width - size) / 2
        val sy = (rawPhoto.height - size) / 2
        canvas.drawBitmap(
            rawPhoto,
            Rect(sx, sy, sx + size, sy + size),
            RectF(cx - innerR, cy - innerR, cx + innerR, cy + innerR),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
        if (isStale) {
            canvas.drawCircle(cx, cy, innerR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(110, 40, 32, 44)
            })
        }
        canvas.restore()
    } else {
        canvas.drawCircle(cx, cy, innerR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ringColor })
        val initial = person.name.trim().take(1).uppercase().ifEmpty { "?" }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (!isSelf && !isStale) Color.parseColor("#150B14") else Color.WHITE
            textSize = dp(if (selected) 24f else 18f)
            typeface = bold ?: Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        canvas.drawText(initial, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    // Small opt-in battery icon badge at bottom-left corner of pin (PRD FR-23).
    // Always shows the battery shell with proportional fill colored by percentage
    // (<=20% red, 21–40% amber, >40% green), plus a crisp bolt overlay when charging.
    if (!isSelf && batteryPercent != null && batteryPercent in 0..100) {
        val pct = batteryPercent.coerceIn(0, 100)
        val fillColor = when {
            pct <= BatteryHealth.LOW_THRESHOLD_PERCENT -> Color.parseColor("#DC2626")
            pct <= 40 -> Color.parseColor("#D97706")
            else -> Color.parseColor("#16A34A")
        }
        val bx = cx - outerR * 0.72f
        val by = cy + outerR * 0.62f
        val bScale = if (selected) 1f else 0.80f
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#231725") else Color.WHITE
            setShadowLayer(dp(2.5f), 0f, dp(1f), Color.argb(80, 0, 0, 0))
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.STROKE
            strokeWidth = dp(1.5f * bScale)
        }
        val pr = dp(12f * bScale)
        canvas.drawCircle(bx, by, pr, pillPaint)
        canvas.drawCircle(bx, by, pr - dp(0.75f * bScale), ringPaint)

        val shellColor = if (dark) Color.WHITE else Color.parseColor("#231725")
        val bPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = shellColor
            style = Paint.Style.STROKE
            strokeWidth = dp(1.35f * bScale)
        }
        val body = RectF(
            bx - dp(4.5f * bScale),
            by - dp(5.2f * bScale),
            bx + dp(4.5f * bScale),
            by + dp(6.0f * bScale),
        )
        canvas.drawRoundRect(body, dp(1.6f * bScale), dp(1.6f * bScale), bPaint)
        // Battery top cap
        canvas.drawRoundRect(
            RectF(bx - dp(1.9f * bScale), by - dp(7.1f * bScale), bx + dp(1.9f * bScale), by - dp(5.2f * bScale)),
            dp(0.8f * bScale),
            dp(0.8f * bScale),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = shellColor },
        )
        // Proportional charge fill colored by battery percentage
        val fillFrac = (pct / 100f).coerceIn(0.10f, 1f)
        val innerPad = dp(1.4f * bScale)
        val maxH = (body.height() - innerPad * 2f).coerceAtLeast(1f)
        val fillTop = body.bottom - innerPad - maxH * fillFrac
        canvas.drawRoundRect(
            RectF(body.left + innerPad, fillTop, body.right - innerPad, body.bottom - innerPad),
            dp(0.9f * bScale),
            dp(0.9f * bScale),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor },
        )
        // Crisp charging bolt overlay right on top of the battery when charging
        if (charging) {
            val bolt = android.graphics.Path().apply {
                moveTo(bx + dp(1.6f * bScale), by - dp(4.4f * bScale))
                lineTo(bx - dp(3.0f * bScale), by + dp(0.7f * bScale))
                lineTo(bx + dp(0.1f * bScale), by + dp(0.7f * bScale))
                lineTo(bx - dp(1.6f * bScale), by + dp(4.8f * bScale))
                lineTo(bx + dp(3.0f * bScale), by - dp(0.3f * bScale))
                lineTo(bx - dp(0.1f * bScale), by - dp(0.3f * bScale))
                close()
            }
            canvas.drawPath(bolt, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.parseColor("#231725") else Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = dp(2.0f * bScale)
                strokeJoin = Paint.Join.ROUND
            })
            canvas.drawPath(bolt, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor })
        }
    }

    // Floating 3D place badge at top-left rim (Grand Home / Office / College / Gym / Hospital / Cafe / Park / Pin)
    // matching Life360's crisp 3D place miniature right on the member pin.
    if (showPlaceBadge && placeLabel != null) {
        val pScale = if (selected) 1f else 0.88f
        val pr = dp(15.5f * pScale)
        val px = cx - outerR * 0.80f
        val py = cy - outerR * 0.56f
        drawPlace3dBadge(canvas, context, placeLabel, px, py, pr, dark, dp)
    }

    // Floating travel-mode icon bubble at top-right rim when moving (clear at a glance without reading).
    if (showTravelBadge && activity != null) {
        val tScale = if (selected) 1f else 0.84f
        val tr = dp(12.5f * tScale)
        val tx = cx + outerR * 0.78f
        val ty = cy - outerR * 0.56f
        val bubbleBg = if (isSelf) Color.parseColor("#1E469C") else Color.parseColor("#FF596A")
        val bubbleFg = if (isSelf) Color.WHITE else Color.parseColor("#150B14")
        canvas.drawCircle(tx, ty, tr + dp(1.8f * tScale), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(dp(2.5f), 0f, dp(1f), Color.argb(85, 21, 11, 20))
        })
        canvas.drawCircle(tx, ty, tr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bubbleBg })
        drawTravelIcon(canvas, activity, tx, ty, tr * 0.62f, bubbleFg, dp)
    }

    if (label != null && subPaint != null) {
        val top = dp(2f)
        val rect = RectF(cx - pillW / 2f, top, cx + pillW / 2f, top + badgeH - dp(1f))
        canvas.drawRoundRect(
            rect,
            rect.height() / 2f,
            rect.height() / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(if(isStale) "#524554" else if(isSelf) "#1E469C" else "#842443") },
        )
        val fm = subPaint.fontMetrics
        canvas.drawText(label, cx, rect.centerY() - (fm.ascent + fm.descent) / 2f, subPaint)
    }

    return bitmap
}

/**
 * Renders a modern lighthouse-style directional view beam pointing UP (north = 0°)
 * and centered on the exact GPS coordinate so Mappls/Mapbox rotates it smoothly in real
 * time with the user's phone compass or GPS heading.
 * Uses layered ambient glow + luminous inner beam core + subtle distance arc for a soft,
 * high-craft modern look instead of a flat hard-edged triangle.
 */
internal fun createHeadingConeBitmap(color: Int, density: Float): Bitmap {
    val dp = { v: Float -> v * density }
    val radius = dp(104f)
    val pad = dp(8f)
    val size = ((radius + pad) * 2f).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = size / 2f
    val cy = size / 2f

    val r = Color.red(color)
    val g = Color.green(color)
    val b = Color.blue(color)
    val outerRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

    // 1. Soft wide ambient outer glow (78° sweep around North = -90°)
    val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(
                Color.argb(110, r, g, b),
                Color.argb(58, r, g, b),
                Color.argb(20, r, g, b),
                Color.argb(0, r, g, b),
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP,
        )
        style = Paint.Style.FILL
    }
    canvas.drawArc(outerRect, -129f, 78f, true, outerPaint)

    // 2. Bright focused inner lighthouse beam core (40° sweep)
    val coreRadius = radius * 0.92f
    val coreRect = RectF(cx - coreRadius, cy - coreRadius, cx + coreRadius, cy + coreRadius)
    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx, cy, coreRadius,
            intArrayOf(
                Color.argb(165, r, g, b),
                Color.argb(85, r, g, b),
                Color.argb(24, r, g, b),
                Color.argb(0, r, g, b),
            ),
            floatArrayOf(0f, 0.30f, 0.68f, 1f),
            Shader.TileMode.CLAMP,
        )
        style = Paint.Style.FILL
    }
    canvas.drawArc(coreRect, -110f, 40f, true, corePaint)

    // 3. Soft center highlight ray (14° narrow lighthouse center glint)
    val glintRadius = radius * 0.78f
    val glintRect = RectF(cx - glintRadius, cy - glintRadius, cx + glintRadius, cy + glintRadius)
    val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx, cy, glintRadius,
            intArrayOf(
                Color.argb(190, 255, 255, 255),
                Color.argb(85, r, g, b),
                Color.argb(0, r, g, b),
            ),
            floatArrayOf(0f, 0.25f, 1f),
            Shader.TileMode.CLAMP,
        )
        style = Paint.Style.FILL
    }
    canvas.drawArc(glintRect, -97f, 14f, true, glintPaint)

    // 4. Delicate radar/range arc at 54% radius so the beam reads clearly at a glance
    val arcR = radius * 0.54f
    val arcRect = RectF(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
    val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = Color.argb(72, r, g, b)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.4f)
        strokeCap = Paint.Cap.ROUND
    }
    canvas.drawArc(arcRect, -122f, 64f, false, arcPaint)

    // 5. Crisp translucent anchor glow right beneath the pin origin
    val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx, cy, dp(16f),
            intArrayOf(Color.argb(130, r, g, b), Color.argb(0, r, g, b)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawCircle(cx, cy, dp(16f), hubPaint)
    return bitmap
}

/** Groups members standing at the same place (within [radiusMeters]) into one visual pill. */
internal fun groupPinsAtSamePlace(pins: List<Pin>, radiusMeters: Double = 55.0): List<List<Pin>> {
    val groups = mutableListOf<List<Pin>>()
    val visited = mutableSetOf<String>()
    for (pin in pins) {
        if (pin.subject in visited) continue
        val cluster = pins.filter {
            it.subject !in visited && ArrivalEngine.haversineMeters(pin.lat, pin.lon, it.lat, it.lon) <= radiusMeters
        }.sortedWith(compareBy({ it.subject == "self" }, { it.subject }))
        cluster.forEach { visited.add(it.subject) }
        groups.add(cluster)
    }
    return groups
}

/**
 * Renders a Life360-style merged white-rimmed horizontal capsule containing 2+ avatars
 * standing at the same location (e.g. `(P | Y)` at Office), anchored by a single soft
 * rounded pointer tip centered on the exact GPS coordinate.
 */
internal fun createGroupPinBitmap(
    group: List<Pair<Pin, Person>>,
    dark: Boolean,
    density: Float,
    bold: Typeface?,
    placeLabel: String? = null,
    anyStale: Boolean = false,
    context: Context? = null,
): Bitmap {
    val dp = { v: Float -> v * density }
    val avatarR = dp(23f)
    val rim = dp(2.8f)
    val step = dp(34f)
    val shown = group.take(4)
    val extraCount = (group.size - shown.size).coerceAtLeast(0)
    val count = shown.size + if (extraCount > 0) 1 else 0
    val capsuleH = (avatarR + rim) * 2
    val capsuleW = capsuleH + (count - 1) * step
    val shadowPad = dp(12f)
    val pointerH = dp(10.5f)
    val trimmedPlace = placeLabel?.trim()?.takeIf { it.isNotEmpty() }?.let {
        if (it.length > 16) it.take(15).trimEnd() + "…" else it
    }
    val label = when {
        anyStale && trimmedPlace != null -> "$trimmedPlace · Last known"
        trimmedPlace != null -> trimmedPlace
        anyStale -> "Last known"
        else -> null
    }
    val badgeH = if (label != null) dp(21f) else 0f
    val badgeGap = if (label != null) dp(3f) else 0f
    val subPaint = if (label != null) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(11.5f)
            typeface = bold ?: Typeface.DEFAULT
            textAlign = Paint.Align.CENTER
        }
    } else null
    val pillW = if (label != null && subPaint != null) subPaint.measureText(label) + dp(14f) else 0f
    val groupSidePad = if (trimmedPlace != null) shadowPad + dp(10f) else shadowPad
    val width = max(capsuleW + groupSidePad * 2, pillW + dp(10f)).toInt().coerceAtLeast(1)
    val headTop = shadowPad + badgeH + badgeGap
    val cy = headTop + capsuleH / 2f
    val tipY = headTop + capsuleH + pointerH - dp(2f)
    val height = (tipY + dp(2f)).toInt().coerceAtLeast(1)
    val cx = width / 2f

    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    // White capsule body + single softly rounded pointer tip at bottom-center.
    val capsuleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) Color.parseColor("#2A2131") else Color.WHITE
        setShadowLayer(dp(5f), 0f, dp(2f), Color.argb(90, 21, 11, 20))
    }
    val tipRadius = dp(3.8f)
    val baseHalfW = dp(11.5f)
    val baseY = headTop + capsuleH - dp(6f)
    val pointer = Path().apply {
        moveTo(cx - baseHalfW, baseY)
        lineTo(cx - tipRadius, tipY - tipRadius * 1.15f)
        quadTo(cx, tipY + dp(0.5f), cx + tipRadius, tipY - tipRadius * 1.15f)
        lineTo(cx + baseHalfW, baseY)
        close()
    }
    val capsuleRect = RectF(cx - capsuleW / 2f, headTop, cx + capsuleW / 2f, headTop + capsuleH)
    canvas.drawPath(pointer, capsuleBg)
    canvas.drawRoundRect(capsuleRect, capsuleH / 2f, capsuleH / 2f, capsuleBg)

    // Draw overlapping circular avatars inside the white capsule.
    val startX = capsuleRect.left + avatarR + rim
    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) Color.parseColor("#2A2131") else Color.WHITE
    }
    shown.forEachIndexed { idx, (pin, person) ->
        val acx = startX + idx * step
        val isSelf = pin.subject == "self"
        val isStale = pin.time.toEpochMilli() < System.currentTimeMillis() - 120000
        val fillColor = when {
            isStale -> if (dark) Color.parseColor("#8D7A8F") else Color.parseColor("#5A4B5C")
            isSelf -> if (dark) Color.parseColor("#8C527D") else Color.parseColor("#46273F")
            else -> Color.parseColor("#FF596A")
        }
        canvas.drawCircle(acx, cy, avatarR + dp(2.0f), dividerPaint)
        val rawPhoto = person.photo?.toBytes()?.let { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        if (rawPhoto != null) {
            val clip = Path().apply { addCircle(acx, cy, avatarR, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clip)
            val sz = min(rawPhoto.width, rawPhoto.height)
            val sx = (rawPhoto.width - sz) / 2
            val sy = (rawPhoto.height - sz) / 2
            canvas.drawBitmap(
                rawPhoto,
                Rect(sx, sy, sx + sz, sy + sz),
                RectF(acx - avatarR, cy - avatarR, acx + avatarR, cy + avatarR),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
            canvas.restore()
        } else {
            canvas.drawCircle(acx, cy, avatarR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor })
            val initial = person.name.trim().take(1).uppercase().ifEmpty { "?" }
            val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (!isSelf && !isStale) Color.parseColor("#150B14") else Color.WHITE
                textSize = dp(17f)
                typeface = bold ?: Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }
            val fm = tPaint.fontMetrics
            canvas.drawText(initial, acx, cy - (fm.ascent + fm.descent) / 2f, tPaint)
        }
    }
    if (extraCount > 0) {
        val acx = startX + shown.size * step
        canvas.drawCircle(acx, cy, avatarR + dp(2.0f), dividerPaint)
        canvas.drawCircle(acx, cy, avatarR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#231725") })
        val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(14f)
            typeface = bold ?: Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val fm = tPaint.fontMetrics
        canvas.drawText("+$extraCount", acx, cy - (fm.ascent + fm.descent) / 2f, tPaint)
    }

    // Draw the floating 3D saved-place miniature right on the top-right rim of the merged capsule (like Life360).
    if (trimmedPlace != null && placeLabel != null) {
        val pr = dp(16f)
        val px = capsuleRect.right - dp(2f)
        val py = capsuleRect.top + dp(5f)
        drawPlace3dBadge(canvas, context, placeLabel, px, py, pr, dark, dp)
    }

    if (label != null && subPaint != null) {
        val top = dp(2f)
        val rect = RectF(cx - pillW / 2f, top, cx + pillW / 2f, top + badgeH - dp(1f))
        canvas.drawRoundRect(
            rect,
            rect.height() / 2f,
            rect.height() / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor(if (anyStale) "#524554" else "#842443")
            },
        )
        val fm = subPaint.fontMetrics
        canvas.drawText(label, cx, rect.centerY() - (fm.ascent + fm.descent) / 2f, subPaint)
    }

    return bitmap
}

private val place3dBitmapCache = java.util.concurrent.ConcurrentHashMap<Int, Bitmap>()

private fun decodePlace3dBitmap(context: Context, resId: Int): Bitmap? {
    place3dBitmapCache[resId]?.let { if (!it.isRecycled) return it }
    val decoded = runCatching { BitmapFactory.decodeResource(context.resources, resId) }.getOrNull() ?: return null
    place3dBitmapCache[resId] = decoded
    return decoded
}

/**
 * Draws the cohesive 3D place miniature (Home, Office, College, Gym, Hospital, Cafe, Park, or Pin)
 * inside a floating soft-white circular badge on a map pin rim. Falls back gracefully to the crisp
 * vector glyph when [context] is null (e.g., pure unit tests).
 */
private fun drawPlace3dBadge(
    canvas: Canvas,
    context: Context?,
    label: String,
    cx: Float,
    cy: Float,
    r: Float,
    dark: Boolean,
    dp: (Float) -> Float,
) {
    val bmp = context?.let { decodePlace3dBitmap(it, placeArt(label)) }
    if (bmp != null) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#2A2131") else Color.WHITE
            setShadowLayer(dp(3.4f), 0f, dp(1.4f), Color.argb(95, 21, 11, 20))
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.argb(90, 255, 255, 255) else Color.argb(38, 21, 11, 20)
            style = Paint.Style.STROKE
            strokeWidth = dp(1.2f)
        }
        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)
        val iconR = r * 0.86f
        val dst = RectF(cx - iconR, cy - iconR, cx + iconR, cy + iconR)
        canvas.drawBitmap(bmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    } else {
        val accent = placeBadgeColor(label, dark)
        val ir = r * 0.80f
        canvas.drawCircle(cx, cy, ir + dp(1.8f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(dp(2.6f), 0f, dp(1f), Color.argb(85, 21, 11, 20))
        })
        canvas.drawCircle(cx, cy, ir, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        drawPlaceGlyph(canvas, label, cx, cy, ir * 0.62f, Color.WHITE, accent, dp)
    }
}

private fun placeKind(label: String): String = when (label.trim().lowercase()) {
    "home", "house" -> "home"
    "office", "work" -> "office"
    "college", "school", "university" -> "school"
    else -> "other"
}

private fun placeBadgeColor(label: String, dark: Boolean): Int = when (placeKind(label)) {
    "home" -> if (dark) Color.parseColor("#E04659") else Color.parseColor("#D6384B")
    "office" -> if (dark) Color.parseColor("#2563EB") else Color.parseColor("#1D4ED8")
    "school" -> if (dark) Color.parseColor("#D97706") else Color.parseColor("#B45309")
    else -> if (dark) Color.parseColor("#7C3AED") else Color.parseColor("#6D28D9")
}

/** Draws a crisp universal House / Office Building / School Cap / Pin glyph inside a pin badge. */
private fun drawPlaceGlyph(
    canvas: Canvas,
    label: String,
    cx: Float,
    cy: Float,
    s: Float,
    fg: Int,
    cutout: Int,
    dp: (Float) -> Float,
) {
    val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fg
        style = Paint.Style.FILL
    }
    val iconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fg
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cutout }
    when (placeKind(label)) {
        "home" -> {
            val roof = Path().apply {
                moveTo(cx, cy - s * 0.95f)
                lineTo(cx - s * 1.0f, cy - s * 0.02f)
                lineTo(cx + s * 1.0f, cy - s * 0.02f)
                close()
            }
            canvas.drawPath(roof, iconPaint)
            canvas.drawRoundRect(
                RectF(cx - s * 0.72f, cy - s * 0.08f, cx + s * 0.72f, cy + s * 0.85f),
                dp(1.2f), dp(1.2f), iconPaint,
            )
            canvas.drawRoundRect(
                RectF(cx - s * 0.22f, cy + s * 0.26f, cx + s * 0.22f, cy + s * 0.86f),
                dp(0.8f), dp(0.8f), cutPaint,
            )
        }
        "office" -> {
            canvas.drawRoundRect(
                RectF(cx - s * 0.68f, cy - s * 0.88f, cx + s * 0.68f, cy + s * 0.86f),
                dp(1.4f), dp(1.4f), iconPaint,
            )
            for (row in 0..1) {
                for (col in -1..1 step 2) {
                    val wx = cx + col * s * 0.30f
                    val wy = cy - s * 0.35f + row * s * 0.45f
                    canvas.drawRoundRect(
                        RectF(wx - s * 0.14f, wy - s * 0.14f, wx + s * 0.14f, wy + s * 0.14f),
                        dp(0.6f), dp(0.6f), cutPaint,
                    )
                }
            }
            canvas.drawRect(cx - s * 0.16f, cy + s * 0.42f, cx + s * 0.16f, cy + s * 0.87f, cutPaint)
        }
        "school" -> {
            val cap = Path().apply {
                moveTo(cx, cy - s * 0.72f)
                lineTo(cx + s * 1.02f, cy - s * 0.16f)
                lineTo(cx, cy + s * 0.38f)
                lineTo(cx - s * 1.02f, cy - s * 0.16f)
                close()
            }
            canvas.drawPath(cap, iconPaint)
            canvas.drawArc(
                RectF(cx - s * 0.56f, cy - s * 0.05f, cx + s * 0.56f, cy + s * 0.78f),
                12f, 156f, false, iconStroke,
            )
            canvas.drawLine(cx + s * 0.90f, cy - s * 0.12f, cx + s * 0.90f, cy + s * 0.58f, iconStroke)
            canvas.drawCircle(cx + s * 0.90f, cy + s * 0.62f, dp(1.3f), iconPaint)
        }
        else -> {
            canvas.drawCircle(cx, cy - s * 0.22f, s * 0.56f, iconPaint)
            val tail = Path().apply {
                moveTo(cx - s * 0.44f, cy - s * 0.02f)
                lineTo(cx, cy + s * 0.92f)
                lineTo(cx + s * 0.44f, cy - s * 0.02f)
                close()
            }
            canvas.drawPath(tail, iconPaint)
            canvas.drawCircle(cx, cy - s * 0.22f, s * 0.22f, cutPaint)
        }
    }
}

/** Draws a crisp universal travel-mode glyph inside the floating pin badge. */
private fun drawTravelIcon(
    canvas: Canvas,
    activity: String,
    cx: Float,
    cy: Float,
    r: Float,
    fg: Int,
    dp: (Float) -> Float,
) {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; style = Paint.Style.FILL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fg
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    when (activity) {
        Travel.WALK.badge, Travel.RUN.badge -> {
            // Head + torso + stride legs
            canvas.drawCircle(cx + r * 0.12f, cy - r * 0.62f, r * 0.24f, fill)
            canvas.drawLine(cx + r * 0.06f, cy - r * 0.36f, cx - r * 0.06f, cy + r * 0.22f, stroke)
            canvas.drawLine(cx - r * 0.06f, cy + r * 0.22f, cx - r * 0.46f, cy + r * 0.80f, stroke)
            canvas.drawLine(cx - r * 0.06f, cy + r * 0.22f, cx + r * 0.42f, cy + r * 0.80f, stroke)
            canvas.drawLine(cx + r * 0.04f, cy - r * 0.18f, cx + r * 0.50f, cy + r * 0.06f, stroke)
            canvas.drawLine(cx + r * 0.04f, cy - r * 0.18f, cx - r * 0.42f, cy + r * 0.10f, stroke)
        }
        Travel.CYCLE.badge, Travel.MOTO.badge, Travel.RIDE.badge -> {
            // Two wheels + frame
            canvas.drawCircle(cx - r * 0.52f, cy + r * 0.34f, r * 0.32f, stroke)
            canvas.drawCircle(cx + r * 0.52f, cy + r * 0.34f, r * 0.32f, stroke)
            canvas.drawLine(cx - r * 0.52f, cy + r * 0.34f, cx - r * 0.05f, cy - r * 0.18f, stroke)
            canvas.drawLine(cx - r * 0.05f, cy - r * 0.18f, cx + r * 0.40f, cy + r * 0.18f, stroke)
            canvas.drawLine(cx + r * 0.32f, cy - r * 0.38f, cx + r * 0.52f, cy + r * 0.34f, stroke)
        }
        Travel.BUS.badge, Travel.RAIL.badge -> {
            canvas.drawRoundRect(RectF(cx - r * 0.62f, cy - r * 0.72f, cx + r * 0.62f, cy + r * 0.58f), dp(2f), dp(2f), stroke)
            canvas.drawLine(cx - r * 0.62f, cy - r * 0.06f, cx + r * 0.62f, cy - r * 0.06f, stroke)
            canvas.drawCircle(cx - r * 0.32f, cy + r * 0.30f, r * 0.12f, fill)
            canvas.drawCircle(cx + r * 0.32f, cy + r * 0.30f, r * 0.12f, fill)
            canvas.drawLine(cx - r * 0.38f, cy + r * 0.58f, cx - r * 0.52f, cy + r * 0.84f, stroke)
            canvas.drawLine(cx + r * 0.38f, cy + r * 0.58f, cx + r * 0.52f, cy + r * 0.84f, stroke)
        }
        Travel.CAR.badge, Travel.AUTO.badge -> {
            val body = RectF(cx - r * 0.82f, cy - r * 0.06f, cx + r * 0.82f, cy + r * 0.46f)
            canvas.drawRoundRect(body, dp(2f), dp(2f), fill)
            val roof = Path().apply {
                moveTo(cx - r * 0.56f, cy - r * 0.04f)
                lineTo(cx - r * 0.34f, cy - r * 0.58f)
                lineTo(cx + r * 0.34f, cy - r * 0.58f)
                lineTo(cx + r * 0.56f, cy - r * 0.04f)
                close()
            }
            canvas.drawPath(roof, fill)
            canvas.drawCircle(cx - r * 0.46f, cy + r * 0.50f, r * 0.22f, fill)
            canvas.drawCircle(cx + r * 0.46f, cy + r * 0.50f, r * 0.22f, fill)
        }
        else -> {
            // Directional arrow for generic moving state
            val arrow = Path().apply {
                moveTo(cx + r * 0.65f, cy)
                lineTo(cx - r * 0.45f, cy - r * 0.55f)
                lineTo(cx - r * 0.18f, cy)
                lineTo(cx - r * 0.45f, cy + r * 0.55f)
                close()
            }
            canvas.drawPath(arrow, fill)
        }
    }
}

/**
 * Separates members into the local group to frame on the map (default 25 km radius
 * seeded from "self" when present, otherwise the densest pin) and far-away members
 * that stay docked as clickable edge bubbles so one inter-city traveler never zooms
 * the map out to an unreadable country view.
 */
internal fun clusterLocalPins(
    pins: List<Pin>,
    maxRadiusMeters: Double = 25_000.0,
): Pair<List<Pin>, List<Pin>> {
    if (pins.size <= 2) {
        if (pins.size == 2 && ArrivalEngine.haversineMeters(pins[0].lat, pins[0].lon, pins[1].lat, pins[1].lon) > maxRadiusMeters) {
            val anchor = pins.firstOrNull { it.subject == "self" } ?: pins.first()
            return listOf(anchor) to pins.filterNot { it.subject == anchor.subject }
        }
        return pins to emptyList()
    }
    val anchor = pins.firstOrNull { it.subject == "self" }
        ?: pins.maxByOrNull { p -> pins.count { ArrivalEngine.haversineMeters(p.lat, p.lon, it.lat, it.lon) <= maxRadiusMeters } }
        ?: return pins to emptyList()
    val local = pins.filter { ArrivalEngine.haversineMeters(anchor.lat, anchor.lon, it.lat, it.lon) <= maxRadiusMeters }
    val far = pins.filterNot { it in local }
    return local to far
}

/**
 * Fans out pins that would sit nearly on top of each other visually (e.g., two family
 * members at the same Home/Office) using a zoom-aware display-only horizontal offset
 * (~44 dp on screen at overview zoom, ~56 dp when zoomed in) so every face stays clearly
 * visible and individually tappable at EVERY zoom level. Never mutates real coordinates
 * used for distance, Geocoder, or Google Maps directions.
 */
internal fun fanOutOverlappingPins(
    pins: List<Pin>,
    spreadMeters: Double? = null,
    cameraZoom: Double = 15.0,
    spreadDp: Double = 46.0,
): Map<String, Pair<Double, Double>> {
    val result = mutableMapOf<String, Pair<Double, Double>>()
    val visited = mutableSetOf<String>()
    for (pin in pins) {
        if (pin.subject in visited) continue
        val cosLat = cos(Math.toRadians(pin.lat)).coerceAtLeast(0.2)
        val metersPerDp = 156_543.03392 * cosLat / 2.0.pow(cameraZoom.coerceIn(1.0, 21.0))
        val effectiveSpread = spreadMeters ?: (spreadDp * metersPerDp)
        val hitRadius = max(35.0, effectiveSpread * 0.9)
        val group = pins.filter {
            it.subject !in visited && ArrivalEngine.haversineMeters(pin.lat, pin.lon, it.lat, it.lon) < hitRadius
        }
        group.forEach { visited.add(it.subject) }
        if (group.size <= 1) {
            result[pin.subject] = pin.lat to pin.lon
        } else {
            val sorted = group.sortedBy { it.subject }
            val mid = (sorted.size - 1) / 2.0
            sorted.forEachIndexed { idx, p ->
                val dxMeters = (idx - mid) * effectiveSpread
                val dLon = (dxMeters / (111_320.0 * cosLat))
                result[p.subject] = p.lat to (p.lon + dLon)
            }
        }
    }
    return result
}

/** Screen-clamped Life360-style indicator for a family member currently off-screen. */
internal data class OffScreenPin(
    val person: Person,
    val isSelf: Boolean,
    val isStale: Boolean,
    val xPx: Float,
    val yPx: Float,
    val angleDeg: Float,
    val distanceLabel: String?,
)

internal fun computeEdgeIndicators(
    pins: List<Pin>,
    members: List<Person>,
    now: Long,
    viewWidth: Float,
    viewHeight: Float,
    topSafePx: Float,
    bottomSafePx: Float,
    sideMarginPx: Float,
    minSpacingPx: Float,
    project: (Pin) -> Pair<Float, Float>?,
): List<OffScreenPin> {
    if (viewWidth <= sideMarginPx * 2 || viewHeight <= topSafePx + bottomSafePx + 20f) return emptyList()
    val left = sideMarginPx
    val right = viewWidth - sideMarginPx
    val top = topSafePx
    val bottom = viewHeight - bottomSafePx
    val cx = (left + right) / 2f
    val cy = (top + bottom) / 2f
    val halfW = (right - left) / 2f
    val halfH = (bottom - top) / 2f
    val selfPin = pins.firstOrNull { it.subject == "self" }

    val items = mutableListOf<OffScreenPin>()
    for (pin in pins) {
        val person = members.find { it.id == pin.subject } ?: continue
        val (sx, sy) = project(pin) ?: continue
        // Already comfortably visible on screen — keep normal full pin only.
        if (sx in 0f..viewWidth && sy in (topSafePx - sideMarginPx)..(viewHeight - bottomSafePx + sideMarginPx * 0.6f)) {
            continue
        }
        val dx = sx - cx
        val dy = sy - cy
        if (abs(dx) < 0.01f && abs(dy) < 0.01f) continue
        val scaleX = if (abs(dx) > 0.01f) halfW / abs(dx) else Float.MAX_VALUE
        val scaleY = if (abs(dy) > 0.01f) halfH / abs(dy) else Float.MAX_VALUE
        val t = min(scaleX, scaleY)
        val clampedX = (cx + dx * t).coerceIn(left, right)
        val clampedY = (cy + dy * t).coerceIn(top, bottom)
        val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val stale = now - pin.time.toEpochMilli() > 120000
        val distLabel = if (pin.subject != "self" && selfPin != null) {
            val meters = separation(selfPin, pin)
            if (meters >= 1000f) "${String.format(java.util.Locale.US, if (meters >= 100000f) "%.0f" else "%.1f", meters / 1000f)} km"
            else "${meters.roundToInt()} m"
        } else null
        items.add(OffScreenPin(person, pin.subject == "self", stale, clampedX, clampedY, angleDeg, distLabel))
    }

    // Light collision separation so multiple far-away members stack cleanly along the same edge.
    for (i in 1 until items.size) {
        var cur = items[i]
        for (j in 0 until i) {
            val other = items[j]
            val d = hypot(cur.xPx - other.xPx, cur.yPx - other.yPx)
            if (d < minSpacingPx) {
                val onSideEdge = abs(cur.xPx - left) < 4f || abs(cur.xPx - right) < 4f
                cur = if (onSideEdge) {
                    val ny = (other.yPx + minSpacingPx).coerceIn(top, bottom)
                    cur.copy(yPx = ny)
                } else {
                    val nx = (other.xPx + minSpacingPx).coerceIn(left, right)
                    cur.copy(xPx = nx)
                }
            }
        }
        items[i] = cur
    }
    return items
}

@Composable
internal fun EdgeMemberBubbles(
    items: List<OffScreenPin>,
    dark: Boolean,
    density: Float,
    onTap: (String) -> Unit,
) {
    val bubbleSize = 52.dp
    val ringSize = 68.dp
    val halfPx = (ringSize.value * density) / 2f
    items.forEach { item ->
        val ringColor = when {
            item.isStale -> if (dark) ComposeColor(0xFF8D7A8F) else ComposeColor(0xFF5A4B5C)
            item.isSelf -> if (dark) ComposeColor(0xFF8C527D) else ComposeColor(0xFF46273F)
            else -> ComposeColor(0xFFFF596A)
        }
        val photo = remember(item.person.photo) {
            item.person.photo?.toBytes()?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
        Box(
            modifier = Modifier
                .size(ringSize)
                .offset {
                    IntOffset(
                        x = (item.xPx - halfPx).roundToInt(),
                        y = (item.yPx - halfPx).roundToInt(),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // Directional pointer chevron hugging the avatar edge toward the member's true bearing.
            Canvas(Modifier.size(ringSize)) {
                rotate(degrees = item.angleDeg) {
                    val w = size.width
                    val cy = size.height / 2f
                    val path = ComposePath().apply {
                        moveTo(w - 1.dp.toPx(), cy)
                        lineTo(w - 10.dp.toPx(), cy - 6.dp.toPx())
                        lineTo(w - 10.dp.toPx(), cy + 6.dp.toPx())
                        close()
                    }
                    drawPath(path, ringColor)
                }
            }
            Surface(
                onClick = { onTap(item.person.id) },
                shape = CircleShape,
                color = ComposeColor.White,
                border = BorderStroke(2.5.dp, ringColor),
                shadowElevation = 6.dp,
                modifier = Modifier.size(bubbleSize),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(ringColor),
                    contentAlignment = Alignment.Center,
                ) {
                    if (photo != null) {
                        Image(photo, item.person.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Text(
                            item.person.name.trim().take(1).uppercase().ifEmpty { "?" },
                            color = if (!item.isSelf && !item.isStale) ComposeColor(0xFF150B14) else ComposeColor.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                        )
                    }
                }
            }
            item.distanceLabel?.let { dist ->
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (item.isStale) ComposeColor(0xFF524554) else ComposeColor(0xFF150B14),
                    shadowElevation = 3.dp,
                    modifier = Modifier.align(Alignment.BottomCenter).offset(y = 3.dp),
                ) {
                    Text(
                        dist,
                        color = ComposeColor.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

internal data class AnimatedPinBadge(
    val id: String,
    val tipXPx: Float,
    val tipYPx: Float,
    val animatedRes: Int,
    val fallbackStaticRes: Int,
    val selected: Boolean,
)

/**
 * Renders real hardware-decoded animated 3D WebP transport badges (spinning wheels /
 * crossing walking stride) right over the top-right rim of moving map profile pins.
 */
@Composable
internal fun AnimatedPinTravelBadges(
    items: List<AnimatedPinBadge>,
    density: Float,
    dark: Boolean,
    onTap: (String) -> Unit,
) {
    items.forEach { item ->
        val outerR = (if (item.selected) 36f else 26f) * density
        val pointerH = (if (item.selected) 12f else 9f) * density
        val badgeDp = if (item.selected) 35.dp else 29.dp
        val iconDp = if (item.selected) 30.dp else 25.dp
        val halfPx = (badgeDp.value * density) / 2f
        // The bitmap anchor includes the 2 dp padding below the pointer.
        val pinCy = item.tipYPx - pointerH - outerR
        val centerX = item.tipXPx + outerR * 0.78f
        val centerY = pinCy - outerR * 0.56f
        Surface(
            onClick = { onTap(item.id) },
            shape = CircleShape,
            color = ComposeColor.White,
            border = BorderStroke(
                width = 1.6.dp,
                color = if (item.selected) ComposeColor(0xFFFF596A)
                else if (dark) ComposeColor(0xFF46273F) else ComposeColor(0xFFEAE2E6),
            ),
            shadowElevation = 4.dp,
            modifier = Modifier
                .size(badgeDp)
                .offset {
                    IntOffset(
                        x = (centerX - halfPx).roundToInt(),
                        y = (centerY - halfPx).roundToInt(),
                    )
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                TravelModeAnimation(
                    animatedRes = item.animatedRes,
                    fallbackStaticRes = item.fallbackStaticRes,
                    size = iconDp,
                )
            }
        }
    }
}

@Composable
fun PrimaryShowMe(onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Text("Show my location on this phone", color = MaterialTheme.colorScheme.onSurface)
    }
}
