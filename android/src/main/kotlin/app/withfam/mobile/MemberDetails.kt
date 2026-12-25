package app.withfam.mobile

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
import kotlin.math.*
import kotlinx.coroutines.*

fun Location.measuredSpeed(): Double? = speed.toDouble().takeIf {
    hasSpeed() && it in 0.0..75.0 && (!hasSpeedAccuracy() || speedAccuracyMetersPerSecond <= 3f)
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
        Avatar(Person("self",m.name.orEmpty(),photo=f.photo),Color(0xff185cc0),52.dp)
        OutlinedButton({ picker.launch("image/*") },enabled=!m.busy) {
            Text(if (f.photo == null) "Add my photo" else "Change photo",color=MaterialTheme.colorScheme.onSurface)
        }
        if (f.photo != null) TextButton({ m.changePhoto(null) },enabled=!m.busy) {
            Text("Remove",color=MaterialTheme.colorScheme.error)
        }
    }
    Text("Your circle can see this photo. Only a small cropped copy is uploaded.")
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
    Canvas(modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            // Sleek rotated diamond-style navigation / directions arrow.
            moveTo(w * 0.50f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.50f)
            lineTo(w * 0.50f, h * 0.88f)
            lineTo(w * 0.12f, h * 0.50f)
            close()
        }
        drawPath(path, tint.copy(alpha = 0.16f))
        drawPath(path, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8.dp.toPx()))
        val arrow = Path().apply {
            moveTo(w * 0.36f, h * 0.58f)
            lineTo(w * 0.62f, h * 0.36f)
            moveTo(w * 0.44f, h * 0.36f)
            lineTo(w * 0.62f, h * 0.36f)
            lineTo(w * 0.62f, h * 0.54f)
        }
        drawPath(
            arrow,
            tint,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@Composable
private fun locality(pin: Pin): String? {
    val context = LocalContext.current.applicationContext
    var address by remember(pin.subject) { mutableStateOf<String?>(null) }
    var origin by remember(pin.subject) { mutableStateOf<Pin?>(null) }
    val latest by rememberUpdatedState(pin)
    LaunchedEffect(pin.subject) {
        if (!Geocoder.isPresent()) return@LaunchedEffect
        snapshotFlow { latest }.collect { p ->
            val previous = origin
            if (previous != null && separation(previous, p) < 50 && address != null) return@collect
            origin = p
            address = withContext(Dispatchers.IO) { lookup(context, p) }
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

@Composable
fun MemberRow(
    person: Person,
    pin: Pin,
    age: Long,
    selected: Boolean,
    matchedPlace: CirclePlace? = null,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val address = locality(pin)
    val fresh = age <= 120
    val status = when {
        age <= 45 -> "Recent"
        fresh -> "Delayed"
        else -> "Last known"
    }
    val speed = pin.speed?.takeIf { fresh }?.let { "${(it * 3.6).roundToInt()} km/h" }
    val battery = pin.battery?.let { "$it%" }
    val detail = listOfNotNull(pin.travelLabel(age), speed, battery).joinToString(" · ")
    val colors = MaterialTheme.colorScheme
    val accent = if (person.id == "self") Color(0xFF2563EB) else Color(0xFFFF596A)
    val iconTint = if (person.id == "self") Color(0xFF2563EB) else Color(0xFFBC2348)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = if (selected) BorderStroke(2.dp, colors.primary) else null,
    ) {
        Row(
            Modifier.padding(start = 12.dp, top = 11.dp, bottom = 11.dp, end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(person, accent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(person.name, style = MaterialTheme.typography.titleMedium, fontSize = 17.sp)
                    Box(
                        Modifier
                            .size(7.dp)
                            .background(if (fresh) Color(0xFF1F9D55) else Color(0xFFD97706), CircleShape)
                    )
                    if (detail.isNotEmpty()) {
                        Text(
                            detail,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                val primaryLine = matchedPlace?.let { "At ${it.label}" } ?: address
                if (primaryLine != null) {
                    Text(
                        primaryLine,
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 14.sp,
                        fontWeight = if (matchedPlace != null) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "$status · ${if (age < 60) "$age s" else "${age / 60} min"} ago · ±${pin.accuracy.roundToInt()} m",
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
            // Exact Google Maps directions button for other family members only (48dp accessible touch target).
            if (person.id != "self") {
                Surface(
                    onClick = { openDirectionsInGoogleMaps(context, pin.lat, pin.lon) },
                    shape = CircleShape,
                    color = iconTint.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, iconTint.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .size(44.dp)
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
