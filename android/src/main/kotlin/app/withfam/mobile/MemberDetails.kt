package app.withfam.mobile

import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.location.Geocoder
import android.location.Location
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.google.firebase.firestore.Blob
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.util.Locale
import app.withfam.mobile.ui.WithFamTheme
import kotlin.math.*
import kotlinx.coroutines.*

fun Location.measuredSpeed(): Double? = speed.toDouble().takeIf {
    hasSpeed() && Travel.reliableSpeed(it, if (hasSpeedAccuracy()) speedAccuracyMetersPerSecond else null)
}
fun Location.measuredHeading(): Double? = bearing.toDouble().takeIf {
    hasBearing() && it in 0.0..<360.0 && (measuredSpeed() ?: 0.0) >= 1.0 &&
        (!hasBearingAccuracy() || bearingAccuracyDegrees <= 45f)
}
fun Location.localPin() = Pin("self",latitude,longitude,accuracy.toDouble(),Instant.ofEpochMilli(time),
    measuredSpeed(),measuredHeading())

private fun decode(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    if (bounds.outWidth !in 1..256 || bounds.outHeight !in 1..256) return null
    return BitmapFactory.decodeByteArray(bytes,0,bytes.size)
}

fun thumbnail(context: Context, uri: Uri): ByteArray {
    val resolver = context.contentResolver
    try {
        val image = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(max(1,max(info.size.width,info.size.height)/320))
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,opts) }
            opts.inSampleSize = max(1,max(opts.outWidth,opts.outHeight)/320)
            opts.inJustDecodeBounds = false
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,opts) } ?: throw IOException()
        }
        val size = min(image.width,image.height)
        val crop = Bitmap.createBitmap(image,(image.width-size)/2,(image.height-size)/2,size,size)
        return ByteArrayOutputStream().apply {
            Bitmap.createScaledBitmap(crop,144,144,true).compress(Bitmap.CompressFormat.JPEG,80,this)
        }.toByteArray().also { if (it.size !in 1..32768) throw IOException() }
    } catch (e: RuntimeException) { throw IOException(e) }
}

@Composable
fun Avatar(person: Person, color: Color, size: Dp = 44.dp) {
    val photo = remember(person.photo) { person.photo?.toBytes()?.let(::decode)?.asImageBitmap() }
    Box(Modifier.size(size).background(Color.White,CircleShape).padding(2.dp)
        .clip(CircleShape).background(color),contentAlignment=Alignment.Center) {
        if (photo != null) Image(photo,person.name,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Text(person.name.trim().take(1).uppercase(),color=Color.White,fontWeight=FontWeight.Bold,fontSize=17.sp)
    }
}

@Composable
fun PhotoSettings(m: FamilyModel,f: Family) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(m::changePhoto) }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Avatar(Person("self",m.name.orEmpty(),photo=f.photo),Color(0xFF46273F),52.dp)
        OutlinedButton({ picker.launch("image/*") },enabled=!m.busy) {
            Text(if (f.photo == null) "Add my photo" else "Change photo",color=MaterialTheme.colorScheme.onSurface)
        }
        if (f.photo != null) TextButton({ m.changePhoto(null) },enabled=!m.busy) {
            Text("Remove",color=MaterialTheme.colorScheme.error)
        }
    }
    Text("Your circle sees a cropped copy of this photo.",style=MaterialTheme.typography.bodySmall)
}

private val addressCache = java.util.concurrent.ConcurrentHashMap<String, String>()

private fun cacheKey(lat: Double, lon: Double): String =
    String.format(Locale.US, "%.4f,%.4f", lat, lon)

@Suppress("DEPRECATION")
fun lookupAddress(context: Context, lat: Double, lon: Double): String? {
    val key = cacheKey(lat, lon)
    addressCache[key]?.let { return it }
    return try {
        val address = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
        val fullLine = address?.getAddressLine(0)?.trim()
        val resolved = when {
            !fullLine.isNullOrBlank() -> fullLine
            address != null -> listOfNotNull(
                address.featureName,
                address.thoroughfare,
                address.subLocality,
                address.locality,
                address.postalCode,
            ).distinct().joinToString(", ").ifBlank { null }
            else -> null
        }
        if (resolved != null) {
            if (addressCache.size > 120) addressCache.clear()
            addressCache[key] = resolved
        }
        resolved
    } catch (_: IOException) { null } catch (_: RuntimeException) { null }
}

private fun lookup(context: Context, p: Pin): String? = lookupAddress(context, p.lat, p.lon)

private fun openDirectionsInGoogleMaps(context: Context, lat: Double, lon: Double) {
    val coords = String.format(Locale.US, "%.6f,%.6f", lat, lon)
    val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$coords")
    val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        setPackage("com.google.android.apps.maps")
    }
    try {
        context.startActivity(mapsIntent)
    } catch (_: android.content.ActivityNotFoundException) {
        // Graceful fallback if Google Maps isn't installed: open via browser/default handler.
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }
}

@Composable
private fun DirectionIcon(tint: Color, modifier: Modifier = Modifier) {
    Icon(
        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_solar_directions),
        contentDescription = "Directions",
        tint = tint,
        modifier = modifier.size(21.dp),
    )
}

@Composable
private fun locality(pin: Pin): String? {
    val context = LocalContext.current.applicationContext
    var address by remember(pin.subject) { mutableStateOf<String?>(null) }
    var origin by remember(pin.subject) { mutableStateOf<Pin?>(null) }
    val latest by rememberUpdatedState(pin)
    LaunchedEffect(pin.subject) {
        snapshotFlow { latest }.collect { p ->
            val previous = origin
            if (previous != null && separation(previous, p) < 50 && address != null) return@collect
            origin = p
            val rev = mapplsReverseGeocode(p.lat, p.lon)
            val richMappls = rev?.let { it.shortArea ?: it.formattedAddress }?.takeIf { addr ->
                addr.count { it == ',' } >= 2
            }
            address = richMappls ?: if (Geocoder.isPresent()) {
                withContext(Dispatchers.IO) { lookup(context, p) }
            } else {
                rev?.formattedAddress
            }
            delay(30000)
        }
    }
    return origin?.let { if (separation(it, pin) <= 150) address else null }
}

fun separation(a: Pin, b: Pin): Float {
    val result = FloatArray(1)
    Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, result)
    return result[0]
}

private val sinceTimeFmt = java.time.format.DateTimeFormatter.ofPattern("h:mm a")
    .withZone(java.time.ZoneId.systemDefault())

fun formatSinceTime(instant: Instant): String {
    val local = instant.atZone(java.time.ZoneId.systemDefault())
    val day = local.toLocalDate()
    val today = java.time.LocalDate.now()
    val prefix = when(day) {
        today -> "Since "
        today.minusDays(1) -> "Since yesterday, "
        else -> "Since " + local.format(java.time.format.DateTimeFormatter.ofPattern("MMM d")) + ", "
    }
    return prefix + sinceTimeFmt.format(instant)
}

fun formatLastUpdated(ageSeconds: Long, verbose: Boolean = false): String {
    val safe = ageSeconds.coerceAtLeast(0)
    return when {
        safe < 90 -> if (verbose) "Updated just now" else "Updated now"
        safe <= 120 -> if (verbose) "Updated 1 min ago" else "1 min ago"
        safe < 3600 -> {
            val mins = safe / 60
            if (verbose) "Last updated $mins min ago" else "Last known · $mins min ago"
        }
        else -> {
            val hrs = safe / 3600
            if (verbose) "Last updated $hrs hr ago" else "Last known · $hrs hr ago"
        }
    }
}

/**
 * Crisp horizontal battery icon whose inner bar fills proportionally to [percent] (0–100),
 * never always full. Shows a clean centered lightning bolt when [charging].
 */
@Composable
internal fun BatteryGaugeIcon(
    percent: Int,
    charging: Boolean,
    modifier: Modifier = Modifier.size(width = 18.dp, height = 10.dp),
    outlineColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val pct = percent.coerceIn(0, 100)
    // Color strictly by battery percentage even while charging (<=20% red, 21–40% amber, >40% green).
    val fillColor = when {
        pct <= BatteryHealth.LOW_THRESHOLD_PERCENT -> Color(0xFFDC2626)
        pct <= 40 -> Color(0xFFD97706)
        else -> Color(0xFF16A34A)
    }
    androidx.compose.foundation.Canvas(modifier) {
        val capW = 2.dp.toPx()
        val strokeW = 1.25.dp.toPx()
        val bodyW = size.width - capW - 1.dp.toPx()
        val bodyH = size.height
        val corner = 2.2.dp.toPx()

        // Outer battery shell
        drawRoundRect(
            color = outlineColor.copy(alpha = 0.85f),
            topLeft = androidx.compose.ui.geometry.Offset(strokeW / 2f, strokeW / 2f),
            size = androidx.compose.ui.geometry.Size(bodyW - strokeW, bodyH - strokeW),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeW),
        )
        // Right positive terminal nub
        val capH = bodyH * 0.44f
        drawRoundRect(
            color = outlineColor.copy(alpha = 0.85f),
            topLeft = androidx.compose.ui.geometry.Offset(bodyW + 0.5.dp.toPx(), (bodyH - capH) / 2f),
            size = androidx.compose.ui.geometry.Size(capW - 0.5.dp.toPx(), capH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
        // Proportional inner charge bar
        val pad = strokeW + 1.1.dp.toPx()
        val maxFillW = (bodyW - pad * 2f).coerceAtLeast(1f)
        val frac = (pct / 100f).coerceIn(0f, 1f)
        if (pct > 0) {
            val fillW = (maxFillW * frac).coerceAtLeast(1.8.dp.toPx())
            drawRoundRect(
                color = fillColor,
                topLeft = androidx.compose.ui.geometry.Offset(pad, pad),
                size = androidx.compose.ui.geometry.Size(fillW, (bodyH - pad * 2f).coerceAtLeast(1f)),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx(), 1.dp.toPx()),
            )
        }
        // Subtle lightning bolt when charging
        if (charging) {
            val bx = bodyW * 0.50f
            val by = bodyH * 0.50f
            val bolt = androidx.compose.ui.graphics.Path().apply {
                moveTo(bx + 1.4.dp.toPx(), by - 4.2.dp.toPx())
                lineTo(bx - 2.3.dp.toPx(), by + 0.5.dp.toPx())
                lineTo(bx + 0.1.dp.toPx(), by + 0.5.dp.toPx())
                lineTo(bx - 1.4.dp.toPx(), by + 4.2.dp.toPx())
                lineTo(bx + 2.3.dp.toPx(), by - 0.5.dp.toPx())
                lineTo(bx - 0.1.dp.toPx(), by - 0.5.dp.toPx())
                close()
            }
            drawPath(bolt, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6.dp.toPx()))
            drawPath(bolt, fillColor)
        }
    }
}

@Composable
internal fun AvatarWithBattery(
    person: Person,
    accent: Color,
    size: androidx.compose.ui.unit.Dp,
    batteryPercent: Int?,
    charging: Boolean,
    ringColor: Color,
) {
    Box(
        modifier = Modifier.width(size + 6.dp).height(if (batteryPercent != null) size + 10.dp else size),
        contentAlignment = Alignment.TopCenter,
    ) {
        Avatar(person, accent, size)
        if (batteryPercent != null && batteryPercent in 0..100) {
            val low = !charging && batteryPercent <= BatteryHealth.LOW_THRESHOLD_PERCENT
            val pillBg = when {
                charging -> Color(0xFFE7F9EE)
                low -> Color(0xFFFEE2E2)
                else -> MaterialTheme.colorScheme.surface
            }
            val textColor = when {
                charging -> Color(0xFF166534)
                low -> Color(0xFFB91C1C)
                else -> MaterialTheme.colorScheme.onSurface
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = pillBg,
                border = BorderStroke(1.5.dp, ringColor),
                shadowElevation = 2.dp,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    BatteryGaugeIcon(
                        percent = batteryPercent,
                        charging = charging,
                        modifier = Modifier.size(width = 14.dp, height = 8.dp),
                        outlineColor = textColor,
                    )
                    Text(
                        "$batteryPercent%",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = textColor,
                        maxLines = 1,
                        lineHeight = 10.sp,
                    )
                }
            }
        }
    }
}

@Composable
fun MemberRow(
    person: Person,
    pin: Pin,
    age: Long,
    selected: Boolean,
    matchedPlace: CirclePlace? = null,
    arrivedAt: Instant? = null,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val bubbled = BubblePrivacy.isPeerBubbled(person)
    val address = if (bubbled) null else locality(pin)
    val fresh = age in 0..120
    val statusLine = when {
        bubbled -> formatLastSeenContext(age, pin.battery, pin.charging, bubbled = true)
        !fresh -> formatLastSeenContext(age, pin.battery, pin.charging, bubbled = false, matchedPlaceLabel = matchedPlace?.label)
        arrivedAt != null -> formatSinceTime(arrivedAt)
        else -> formatLastUpdated(age, verbose = false)
    }
    val detail = if (bubbled) "" else if (!fresh && pin.battery in 0..14 && pin.charging == false)
        "Battery reserve · Updates paused" else pin.sheetMovement(age, matchedPlace).orEmpty()
    val colors = MaterialTheme.colorScheme
    val rowBg = if (selected) colors.primaryContainer else WithFamTheme.colors.sheetSurface
    val isDark = WithFamTheme.isDark
    val accent = if (person.id == "self") (if (isDark) Color(0xFF8C527D) else Color(0xFF46273F)) else Color(0xFFFF596A)
    val iconTint = if (person.id == "self") (if (isDark) Color(0xFFE0B8D6) else Color(0xFF46273F)) else (if (isDark) Color(0xFFFF8595) else Color(0xFFBC2348))
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = rowBg,
    ) {
        Row(
            Modifier.padding(start = 8.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarWithBattery(
                person = person,
                accent = accent,
                size = 52.dp,
                batteryPercent = pin.battery,
                charging = pin.charging == true,
                ringColor = rowBg,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(person.name, style = MaterialTheme.typography.titleMedium, fontSize = 17.sp, modifier=Modifier.weight(1f,fill=false),maxLines=1,overflow=TextOverflow.Ellipsis)
                    Box(
                        Modifier
                            .size(7.dp)
                            .background(if (fresh) WithFamTheme.colors.statusLive else WithFamTheme.colors.statusWarning, CircleShape)
                    )
                }
                if (detail.isNotEmpty() && detail != "Stopped") Text(detail,style=MaterialTheme.typography.labelMedium)
                val traffic = remember(pin.lat, pin.lon, pin.speed, pin.travel, age, matchedPlace, bubbled) {
                    if (bubbled) null else assessTraffic(pin, age, matchedPlace != null)
                }
                if (traffic != null) {
                    TrafficBadgePill(traffic, modifier = Modifier.padding(top = 1.dp))
                }
                val primaryLine = if (bubbled) "Approximate area (~1 km)" else matchedPlace?.let { "At ${it.label}" } ?: address
                if (primaryLine != null) {
                    Text(
                        primaryLine,
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 14.sp,
                        fontWeight = if (!bubbled && matchedPlace != null) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    statusLine,
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                )
            }
            if (bubbled) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFFFF596A).copy(alpha = if (isDark) 0.22f else 0.12f),
                    border = BorderStroke(1.dp, Color(0xFFFF596A).copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Iconsax.Outline.ShieldTick, null, Modifier.size(14.dp), tint = Color(0xFFFF596A))
                        Text("Bubble", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF596A))
                    }
                }
            } else if (matchedPlace != null) {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(placeArt(matchedPlace.label)),
                    contentDescription = matchedPlace.label,
                    modifier = Modifier.size(48.dp),
                )
            } else if (person.id != "self") {
                // Exact Google Maps directions button only when not at a saved place.
                Surface(
                    onClick = { openDirectionsInGoogleMaps(context, pin.lat, pin.lon) },
                    shape = CircleShape,
                    color = iconTint.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, iconTint.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .size(42.dp)
                        .semantics { contentDescription = "Directions to ${person.name} in Google Maps" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        DirectionIcon(tint = iconTint)
                    }
                }
            }
        }
    }
}
