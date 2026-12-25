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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
    val requestLocation: () -> Unit,
)

@Composable
fun rememberFamilyMapState(m: FamilyModel): FamilyMapState {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current
    var mine by remember { mutableStateOf<Pin?>(null) }
    var granted by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = it.values.any { allowed -> allowed } }
    val tracking = LiveLocationService.active.isNotEmpty()
    LaunchedEffect(granted, tracking) {
        (context as LifecycleOwner).lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            granted = context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!granted || tracking) {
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
    LaunchedEffect(Unit) { while (true) { delay(5000); now = System.currentTimeMillis() } }
    val peers = m.family?.people.orEmpty()
    val members = listOf(Person("self", "You", photo = m.family?.photo)) + peers
    val pins = (listOfNotNull(if (tracking) LiveLocationService.lastFix else mine) + m.pins)
        .filter { now - it.time.toEpochMilli() < 900000 }
    return FamilyMapState(
        pins = pins,
        members = members,
        now = now,
        granted = granted,
        requestLocation = {
            request.launch(
                arrayOf(
                    android.Manifest.permission.ACCESS_COARSE_LOCATION,
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
        },
    )
}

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
                    displayed = target.copy(
                        lat = start.lat + (target.lat - start.lat) * fraction,
                        lon = start.lon + (target.lon - start.lon) * fraction,
                    )
                    lastFrame = fraction
                }
            }
        }
        displayed = target
    }
    return displayed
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

/** Keeps accuracy circles clean and unobtrusive (exact ±m figure is always shown on the card). */
internal fun displayRingRadiusMeters(accuracyMeters: Double, isSelf: Boolean): Double =
    if (isSelf) accuracyMeters.coerceIn(6.0, 20.0) else accuracyMeters.coerceIn(6.0, 24.0)

internal fun accuracyRingCoords(lat: Double, lon: Double, radiusMeters: Double, sides: Int = 48): List<Pair<Double, Double>> {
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
): Bitmap {
    val dp = { v: Float -> v * density }
    val outerR = dp(24f)
    val innerR = dp(20.5f)
    val pointerH = dp(9f)
    val shadowPad = dp(8f)
    val label = if (isStale) "Last known" else activity
    val badgeH = if (label!=null) dp(20f) else 0f
    val badgeGap = if (label!=null) dp(2f) else 0f
    val width = if (label!=null) dp(94f).toInt() else ((outerR + shadowPad) * 2).toInt()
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
        isSelf -> if (dark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB")
        else -> Color.parseColor("#FF596A")
    }

    // Teardrop body: colored outer halo + crisp white inner rim + downward pointer tip.
    val pointerPath = Path().apply {
        moveTo(cx - dp(9.5f), cy + outerR * 0.62f)
        lineTo(cx, tipY)
        lineTo(cx + dp(9.5f), cy + outerR * 0.62f)
        close()
    }
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isStale) ringColor else ringColor
        setShadowLayer(dp(4.5f), 0f, dp(1.5f), Color.argb(95, 21, 11, 20))
    }
    canvas.drawPath(pointerPath, bodyPaint)
    canvas.drawCircle(cx, cy, outerR, bodyPaint)
    canvas.drawCircle(cx, cy, innerR + dp(1.6f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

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
            textSize = dp(17f)
            typeface = bold ?: Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        canvas.drawText(initial, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    // Small opt-in battery icon badge at bottom-left corner of pin (PRD FR-23).
    if (!isSelf && batteryPercent != null && batteryPercent in 0..100) {
        val low = batteryPercent <= BatteryHealth.LOW_THRESHOLD_PERCENT
        val bx = cx - outerR * 0.72f
        val by = cy + outerR * 0.62f
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (low) Color.parseColor("#DC2626") else Color.WHITE
            setShadowLayer(dp(2f), 0f, dp(1f), Color.argb(70, 0, 0, 0))
        }
        canvas.drawCircle(bx, by, dp(8.5f), pillPaint)
        val bPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (low) Color.WHITE else Color.parseColor("#231725")
            style = Paint.Style.STROKE
            strokeWidth = dp(1.2f)
        }
        val body = RectF(bx - dp(3.2f), by - dp(4.0f), bx + dp(3.2f), by + dp(4.5f))
        canvas.drawRoundRect(body, dp(1f), dp(1f), bPaint)
        // Battery cap
        canvas.drawRect(bx - dp(1.4f), by - dp(5.3f), bx + dp(1.4f), by - dp(4.0f),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bPaint.color })
        // Charge fill level
        val fillFrac = (batteryPercent / 100f).coerceIn(0.15f, 1f)
        val fillTop = body.bottom - dp(1f) - (body.height() - dp(2f)) * fillFrac
        canvas.drawRect(
            body.left + dp(1.1f), fillTop, body.right - dp(1.1f), body.bottom - dp(1f),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (low) Color.WHITE else Color.parseColor("#1F9D55") },
        )
    }

    if (label!=null) {
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(11f)
            typeface = bold ?: Typeface.DEFAULT
            textAlign = Paint.Align.CENTER
        }
        val pillW = subPaint.measureText(label) + dp(10f)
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
 * Renders a smooth Google-Maps-style directional fan beam (60° arc) pointing UP (north = 0°)
 * and centered on the exact GPS coordinate so Mappls/Mapbox can rotate it smoothly in real time
 * with the user's phone compass or GPS heading.
 */
internal fun createHeadingConeBitmap(color: Int, density: Float): Bitmap {
    val dp = { v: Float -> v * density }
    val radius = dp(68f)
    val size = (radius * 2f).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = size / 2f
    val cy = size / 2f

    val r = Color.red(color)
    val g = Color.green(color)
    val b = Color.blue(color)
    val shader = RadialGradient(
        cx,
        cy,
        radius,
        intArrayOf(Color.argb(120, r, g, b), Color.argb(55, r, g, b), Color.argb(0, r, g, b)),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = shader
        style = Paint.Style.FILL
    }
    val rect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
    // -90° is straight UP (North). Draw a centered 58° cone around North.
    canvas.drawArc(rect, -119f, 58f, true, paint)
    return bitmap
}

@Composable
fun PrimaryShowMe(onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Text("Show my location on this phone", color = MaterialTheme.colorScheme.onSurface)
    }
}
