package app.withfam.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.Manrope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Sleek Coral Pop v2 Member Detail overlay shown when tapping a pin on the map
 * or a member row in the bottom sheet. Leaves the live map visible at the top
 * with an overlapping avatar, clean status cards, and a pinned horizontal action bar.
 */
@Composable
fun MemberDetailOverlay(
    m: FamilyModel,
    person: Person,
    pin: Pin,
    selfPin: Pin?,
    age: Long,
    onRefresh: () -> Unit,
    onOpenJourneys: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val isSelf = person.id == "self"

    val sheetBg = if (dark) Color(0xFF17111D) else Color(0xFFFFF5F3)
    val cardBg = if (dark) Color(0xFF241B2B) else Color(0xFFFFFFFF)
    val glass = if (dark) Color(0xE8231926) else Color(0xF0FFFFFF)
    val border = if (dark) Color(0x26FFFFFF) else Color(0x16231725)
    val accent = if (isSelf) Color(0xFF2563EB) else Coral
    val fresh = age <= 120
    val freshnessLabel = when {
        age <= 45 -> "Updated just now"
        fresh -> "Updated ${if (age < 60) "$age s" else "${age / 60} min"} ago"
        else -> "Last known · ${age / 60} min ago"
    }

    var fullAddress by remember(pin.lat, pin.lon) { mutableStateOf<String?>(null) }
    var addressLoaded by remember(pin.lat, pin.lon) { mutableStateOf(false) }
    var showSavePlace by remember { mutableStateOf(false) }
    var placeName by remember { mutableStateOf("") }
    var savingPlace by remember { mutableStateOf(false) }
    var savedMsg by remember { mutableStateOf<String?>(null) }
    var savedIsError by remember { mutableStateOf(false) }

    val matchedPlace = remember(m.places, pin.lat, pin.lon) {
        m.matchPlace(pin.lat, pin.lon)
    }
    val canRemoveMatched = matchedPlace != null && m.currentUid != null && matchedPlace.createdBy == m.currentUid

    LaunchedEffect(pin.lat, pin.lon) {
        fullAddress = withContext(Dispatchers.IO) {
            lookupAddress(context.applicationContext, pin.lat, pin.lon)
        }
        addressLoaded = true
    }

    val coords = remember(pin.lat, pin.lon) { String.format(Locale.US, "%.5f, %.5f", pin.lat, pin.lon) }
    val distanceText = remember(selfPin, pin) {
        if (isSelf || selfPin == null) null else {
            val m = separation(selfPin, pin)
            if (m < 1000f) "${m.roundToInt()} m"
            else String.format(Locale.US, "%.1f km", m / 1000f)
        }
    }
    val speed = pin.speed?.takeIf { fresh }?.let { "${(it * 3.6).roundToInt()} km/h" }
    val course = pin.heading?.takeIf { fresh }?.let {
        listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(it / 45).roundToInt() % 8]
    }

    val inset = WindowInsets.systemBars.asPaddingValues()

    Box(Modifier.fillMaxSize()) {
        // Floating top bar over the live map (Back · Name + freshness · Refresh)
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = inset.calculateTopPadding() + 8.dp, start = 14.dp, end = 14.dp),
            shape = RoundedCornerShape(24.dp),
            color = glass,
            border = BorderStroke(1.dp, border),
            shadowElevation = 6.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SmallCanvasIcon("back", colors.onSurface)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        matchedPlace?.let { "At ${it.label}" }
                            ?: when {
                                isSelf -> "Your location"
                                fresh -> "Live pin"
                                else -> "Last known location"
                            },
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 16.sp,
                    )
                    Text(freshnessLabel, fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
                Surface(
                    onClick = onRefresh,
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SmallCanvasIcon("refresh", colors.onSurface)
                    }
                }
            }
        }

        // Sleek rounded detail sheet anchored to bottom (~62% height) with overlapping avatar
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.62f),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 34.dp)
                    .shadow(18.dp, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)),
                shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                color = sheetBg,
                border = BorderStroke(1.dp, border),
            ) {
                Column(Modifier.fillMaxSize()) {
                    // Fixed clearance below the overlapping 68dp avatar so scrolled text never passes behind it.
                    Spacer(Modifier.height(42.dp))

                    // Scrollable detail body (clipped strictly below the avatar)
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Name + freshness dot + Battery pill row
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                person.name,
                                style = MaterialTheme.typography.headlineMedium,
                                fontSize = 26.sp,
                            )
                            Box(
                                Modifier.size(9.dp).background(
                                    if (fresh) Color(0xFF1F9D55) else Color(0xFFD97706),
                                    CircleShape,
                                )
                            )
                            Spacer(Modifier.weight(1f))
                            pin.battery?.let { pct ->
                                val low = pct <= BatteryHealth.LOW_THRESHOLD_PERCENT
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (low) Color(0xFFFEE2E2) else cardBg,
                                    border = BorderStroke(1.dp, if (low) Color(0xFFDC2626) else border),
                                ) {
                                    Text(
                                        "$pct%",
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (low) Color(0xFFB91C1C) else colors.onSurface,
                                    )
                                }
                            }
                        }

                        // Primary location status (Saved Place match or full address)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                matchedPlace?.let { "At ${it.label}" }
                                    ?: fullAddress
                                    ?: if (addressLoaded) "Address unavailable" else "Looking up address…",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 17.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (matchedPlace != null && fullAddress != null) {
                                Text(fullAddress!!, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                buildString {
                                    append(coords)
                                    append(" · ±${pin.accuracy.roundToInt()} m")
                                    distanceText?.let { append(" · $it away") }
                                },
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                            )
                            if (speed != null || course != null || pin.travelLabel(age)!=null) {
                                Text(
                                    listOfNotNull(pin.travelLabel(age), speed, course).joinToString(" · "),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        // Action Card 1: Shared circle Saved Place (Firestore, PRD FR-15)
                        DetailRowCard(
                            iconKind = "place",
                            title = if (matchedPlace != null) "Shared place: ${matchedPlace.label}" else "Save this place for circle",
                            subtitle = if (matchedPlace != null) {
                                "Added by ${if (canRemoveMatched) "you" else matchedPlace.createdByName} · ${matchedPlace.radiusMeters.toInt()} m zone"
                            } else {
                                "Shared with your family so everyone sees Home, College, or Office"
                            },
                            cardBg = cardBg,
                            border = border,
                            accent = accent,
                            onClick = { showSavePlace = !showSavePlace },
                        )

                        if (showSavePlace) {
                            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = cardBg, border = BorderStroke(1.dp, border)) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (matchedPlace != null && canRemoveMatched) {
                                        OutlinedButton(
                                            onClick = {
                                                m.deletePlace(matchedPlace.id)
                                                showSavePlace = false
                                                savedMsg = "Removed \"${matchedPlace.label}\"."
                                                savedIsError = false
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("Remove \"${matchedPlace.label}\"", color = colors.error)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Home", "Office", "College").forEach { preset ->
                                            OutlinedButton(
                                                onClick = { placeName = preset },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            ) { Text(preset, fontSize = 12.sp, color = colors.onSurface) }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = placeName,
                                            onValueChange = { placeName = it.take(32) },
                                            modifier = Modifier.weight(1f),
                                            singleLine = true,
                                            label = { Text("Place name") },
                                        )
                                        Button(
                                            onClick = {
                                                val trimmed = placeName.trim()
                                                savingPlace = true
                                                savedMsg = null
                                                m.addPlace(trimmed, pin.lat, pin.lon, 100.0) { ok, err ->
                                                    savingPlace = false
                                                    if (ok) {
                                                        savedMsg = "Saved \"$trimmed\" for your circle."
                                                        savedIsError = false
                                                        placeName = ""
                                                        showSavePlace = false
                                                    } else {
                                                        savedMsg = err ?: "Couldn’t save place."
                                                        savedIsError = true
                                                    }
                                                }
                                            },
                                            enabled = !savingPlace && placeName.isNotBlank() && m.family?.id != null,
                                            colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                                            border = BorderStroke(1.dp, Ink),
                                        ) { Text(if (savingPlace) "…" else "Save") }
                                    }
                                }
                            }
                        }
                        savedMsg?.let {
                            Text(
                                it,
                                fontSize = 12.sp,
                                color = if (savedIsError) colors.error else Color(0xFF1F9D55),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        // Action Card 2: Arrival / Planned Journey (PRD FR-17/18)
                        DetailRowCard(
                            iconKind = "alarm",
                            title = "Arrival & no-show alerts",
                            subtitle = "Plan a journey with a deadline instead of constant watching",
                            cardBg = cardBg,
                            border = border,
                            accent = accent,
                            onClick = onOpenJourneys,
                        )

                        // Honest note on freshness (PRD principle 2)
                        Text(
                            if (fresh) "Live update shows the phone’s last reported position. It never guarantees a person’s safety."
                            else "Last known pin is over 2 minutes old. Silence never confirms safe or emergency status.",
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }

                    // Pinned horizontal quick-action bar for other family members (Directions · Call · Message)
                    if (!isSelf) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = cardBg,
                            border = BorderStroke(0.5.dp, border),
                            shadowElevation = 8.dp,
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ActionPill(
                                    label = distanceText ?: "Directions",
                                    icon = "directions",
                                    tint = accent,
                                    border = border,
                                    bg = sheetBg,
                                ) {
                                    val uri = Uri.parse(
                                        "https://www.google.com/maps/dir/?api=1&destination=${
                                            String.format(Locale.US, "%.6f,%.6f", pin.lat, pin.lon)
                                        }"
                                    )
                                    val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                                        setPackage("com.google.android.apps.maps")
                                    }
                                    runCatching { context.startActivity(mapsIntent) }
                                        .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
                                }
                                ActionPill(label = "Call", icon = "call", tint = colors.onSurface, border = border, bg = sheetBg) {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL)) }
                                }
                                ActionPill(label = "WhatsApp", icon = "message", tint = colors.onSurface, border = border, bg = sheetBg) {
                                    openWhatsApp(context,draft="Can you check in when you have a moment?")
                                }
                            }
                        }
                    }
                }
            }

            // Overlapping avatar straddling the top edge of the sheet
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .shadow(8.dp, CircleShape),
            ) {
                Avatar(person, accent, 68.dp)
            }
        }
    }
}

@Composable
private fun DetailRowCard(
    iconKind: String,
    title: String,
    subtitle: String,
    cardBg: Color,
    border: Color,
    accent: Color,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = cardBg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = 0.12f),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SmallCanvasIcon(iconKind, accent)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = colors.onSurface)
                Text(subtitle, fontSize = 12.5.sp, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: String,
    tint: Color,
    border: Color,
    bg: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, border),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier.heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            SmallCanvasIcon(icon, tint)
            Text(label, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = tint)
        }
    }
}

@Composable
private fun SmallCanvasIcon(kind: String, tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            "back" -> {
                drawLine(tint, Offset(w * 0.80f, h * 0.50f), Offset(w * 0.22f, h * 0.50f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawPath(Path().apply {
                    moveTo(w * 0.46f, h * 0.24f)
                    lineTo(w * 0.20f, h * 0.50f)
                    lineTo(w * 0.46f, h * 0.76f)
                }, tint, style = s)
            }
            "refresh" -> {
                drawArc(tint, startAngle = -35f, sweepAngle = 290f, useCenter = false, style = s)
                drawPath(Path().apply {
                    moveTo(w * 0.72f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.30f)
                    lineTo(w * 0.66f, h * 0.36f)
                }, tint, style = s)
            }
            "place" -> {
                drawPath(Path().apply {
                    moveTo(w * 0.5f, h * 0.88f)
                    cubicTo(w * 0.18f, h * 0.56f, w * 0.18f, h * 0.18f, w * 0.5f, h * 0.14f)
                    cubicTo(w * 0.82f, h * 0.18f, w * 0.82f, h * 0.56f, w * 0.5f, h * 0.88f)
                    close()
                }, tint, style = s)
                drawCircle(tint, w * 0.12f, Offset(w * 0.5f, h * 0.42f))
            }
            "alarm" -> {
                drawCircle(tint, w * 0.34f, Offset(w * 0.5f, h * 0.54f), style = s)
                drawLine(tint, Offset(w * 0.5f, h * 0.36f), Offset(w * 0.5f, h * 0.56f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.5f, h * 0.56f), Offset(w * 0.64f, h * 0.64f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.24f), Offset(w * 0.30f, h * 0.14f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.82f, h * 0.24f), Offset(w * 0.70f, h * 0.14f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
            }
            "directions" -> {
                drawPath(Path().apply {
                    moveTo(w * 0.5f, h * 0.10f)
                    lineTo(w * 0.90f, h * 0.50f)
                    lineTo(w * 0.5f, h * 0.90f)
                    lineTo(w * 0.10f, h * 0.50f)
                    close()
                }, tint, style = s)
                drawPath(Path().apply {
                    moveTo(w * 0.36f, h * 0.58f)
                    lineTo(w * 0.62f, h * 0.36f)
                    moveTo(w * 0.46f, h * 0.36f)
                    lineTo(w * 0.62f, h * 0.36f)
                    lineTo(w * 0.62f, h * 0.52f)
                }, tint, style = s)
            }
            "call" -> {
                drawPath(Path().apply {
                    moveTo(w * 0.24f, h * 0.16f)
                    lineTo(w * 0.38f, h * 0.32f)
                    lineTo(w * 0.28f, h * 0.44f)
                    cubicTo(w * 0.36f, h * 0.60f, w * 0.42f, h * 0.66f, w * 0.58f, h * 0.72f)
                    lineTo(w * 0.70f, h * 0.62f)
                    lineTo(w * 0.84f, h * 0.76f)
                    lineTo(w * 0.72f, h * 0.88f)
                    cubicTo(w * 0.40f, h * 0.86f, w * 0.14f, h * 0.60f, w * 0.12f, h * 0.28f)
                    close()
                }, tint, style = s)
            }
            "message" -> {
                drawPath(Path().apply {
                    moveTo(w * 0.16f, h * 0.22f)
                    lineTo(w * 0.84f, h * 0.22f)
                    lineTo(w * 0.84f, h * 0.68f)
                    lineTo(w * 0.42f, h * 0.68f)
                    lineTo(w * 0.20f, h * 0.84f)
                    lineTo(w * 0.20f, h * 0.68f)
                    lineTo(w * 0.16f, h * 0.68f)
                    close()
                }, tint, style = s)
            }
        }
    }
}
