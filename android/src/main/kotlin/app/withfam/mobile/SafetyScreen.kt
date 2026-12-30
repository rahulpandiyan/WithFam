package app.withfam.mobile

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class HelpCategory(val label: String, val accent: Color) {
    TOW("Tow", Color(0xFFD97706)),
    FUEL("Fuel", Color(0xFF0284C7)),
    MEDICAL("Medical", Color(0xFFE11D48)),
    POLICE("Police", Color(0xFF4F46E5)),
}

@Composable
fun SafetyScreen(m: FamilyModel, onOpenSos: (Boolean) -> Unit, onContacts: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val circle = m.family?.people.orEmpty()
    val saved = remember(m.currentUid) { loadTrustedContacts(context) }
    if (RideGuard.ui.deadline > 0L) RideCard(m)

    val myFix = LiveLocationService.lastFix ?: bestUserCoords(context)?.let { (lat, lon) ->
        Pin("self", lat, lon, 50.0, java.time.Instant.now())
    }

    // 1. Apple-style Circle SOS hero surface (no heavy borders, clean focus).
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = if (WithFamTheme.isDark) Color(0xFF391C27) else Color(0xFFFFE9E5),
        contentColor = colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(Color(0xFFB91F37).copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic3d_mega),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        words("Circle SOS"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        if (circle.isEmpty()) "Add family to receive live alerts."
                        else "Send an instant alert with your live spot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { onOpenSos(true) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Text(words("Practice"), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                }
            }
            Button(
                onClick = { onOpenSos(false) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = CircleShape,
                elevation = actionDepth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB91F37), contentColor = Color.White),
            ) {
                Icon(Iconsax.Outline.Danger, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(words("Open SOS"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
        }
    }

    // 2. Actionable roadside connect tools (Share exact location + NHAI 1033 tow/patrol dispatch).
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            words("Roadside actions"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickActionTile(
                icon = Iconsax.Outline.Share,
                tint = Coral,
                title = words("Share spot"),
                subtitle = "Send live pin",
                modifier = Modifier.weight(1f),
                onClick = {
                    val fix = myFix
                    if (fix == null) {
                        Toast.makeText(context, "Waiting for a GPS fix to share.", Toast.LENGTH_SHORT).show()
                    } else {
                        val coords = String.format(Locale.US, "%.6f,%.6f", fix.lat, fix.lon)
                        val shareText = "I need help here:\nhttps://maps.google.com/?q=$coords\n($coords)"
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        runCatching { context.startActivity(Intent.createChooser(send, "Share my location")) }
                            .onFailure { Toast.makeText(context, "Could not open share sheet.", Toast.LENGTH_SHORT).show() }
                    }
                },
            )
            QuickActionTile(
                icon = Iconsax.Outline.TruckFast,
                tint = Color(0xFFD97706),
                title = words("Highway tow"),
                subtitle = "NHAI 1033 crane",
                modifier = Modifier.weight(1f),
                onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:1033"))) }
                        .onFailure { Toast.makeText(context, "Couldn’t open the dialer. Call 1033 directly.", Toast.LENGTH_LONG).show() }
                },
            )
        }
    }

    // 3. Live nearby rescue & breakdown services via Mappls Nearby API (iOS inset-grouped list).
    var selectedCategory by rememberSaveable { mutableStateOf(0) }
    val activeCategory = HelpCategory.entries[selectedCategory]
    var servicePlaces by remember { mutableStateOf<List<MapplsNearbyItem>>(emptyList()) }
    var serviceEtas by remember { mutableStateOf<Map<String, MatrixEtaResult>>(emptyMap()) }
    var loadingServices by remember { mutableStateOf(false) }

    val bucketLat = myFix?.lat?.let { (it * 200).toInt() }
    val bucketLon = myFix?.lon?.let { (it * 200).toInt() }

    LaunchedEffect(bucketLat, bucketLon, activeCategory) {
        val fix = myFix ?: return@LaunchedEffect
        loadingServices = true
        serviceEtas = emptyMap()
        val results = withContext(Dispatchers.IO) {
            when (activeCategory) {
                HelpCategory.TOW -> {
                    val tow = mapplsNearby(fix.lat, fix.lon, "towing", "Towing", limit = 2)
                    val garage = mapplsNearby(fix.lat, fix.lon, "car service", "Repair", limit = 3)
                    val mechanic = if (tow.isEmpty() && garage.isEmpty()) {
                        mapplsNearby(fix.lat, fix.lon, "garage", "Mechanic", limit = 3)
                    } else {
                        emptyList()
                    }
                    (tow + garage + mechanic)
                }
                HelpCategory.FUEL -> {
                    val fuel = mapplsNearby(fix.lat, fix.lon, "petrol pump", "Fuel", limit = 3)
                    val tyre = mapplsNearby(fix.lat, fix.lon, "tyre", "Tyre shop", limit = 2)
                    (fuel + tyre)
                }
                HelpCategory.MEDICAL -> {
                    val hosp = mapplsNearby(fix.lat, fix.lon, "hospital", "Hospital", limit = 3)
                    val pharm = mapplsNearby(fix.lat, fix.lon, "pharmacy", "Pharmacy", limit = 2)
                    (hosp + pharm)
                }
                HelpCategory.POLICE -> {
                    mapplsNearby(fix.lat, fix.lon, "police station", "Police", limit = 4)
                }
            }.distinctBy { it.name.lowercase(Locale.ROOT) }
                .sortedBy { it.distanceMeters ?: Long.MAX_VALUE }
                .take(5)
        }
        servicePlaces = results
        loadingServices = false
        // Fetch live traffic driving ETAs from each nearby place -> user so they know how far help is.
        if (results.isNotEmpty()) {
            val origins = results.mapIndexed { idx, item -> idx.toString() to (item.lat to item.lon) }
            val etas = withContext(Dispatchers.IO) { mapplsDistanceMatrixEta(origins, fix.lat, fix.lon) }
            serviceEtas = etas
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            words("Nearby services"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        CircleTabs(
            labels = HelpCategory.entries.map { it.label },
            selected = selectedCategory,
            select = { selectedCategory = it },
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = wfColors.cardSurface,
            shadowElevation = 1.dp,
        ) {
            when {
                myFix == null -> {
                    Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Turn on location to find nearby breakdown, fuel, and medical services.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                loadingServices && servicePlaces.isEmpty() -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Coral, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Finding nearby ${activeCategory.label.lowercase()}…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                servicePlaces.isEmpty() -> {
                    Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "No nearby ${activeCategory.label.lowercase()} services found right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    Column(Modifier.fillMaxWidth()) {
                        servicePlaces.forEachIndexed { idx, item ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 68.dp, end = 16.dp),
                                    thickness = 0.6.dp,
                                    color = wfColors.glassBorder,
                                )
                            }
                            ServicePlaceRow(
                                item = item,
                                accent = activeCategory.accent,
                                eta = serviceEtas[idx.toString()],
                                onCall = {
                                    val phone = item.phone
                                    if (phone != null) {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }
                                            .onFailure { Toast.makeText(context, "Couldn’t open the dialer.", Toast.LENGTH_SHORT).show() }
                                    } else {
                                        val query = Uri.encode("${item.name} ${item.address} phone number".trim())
                                        Toast.makeText(context, "No direct number listed — searching online.", Toast.LENGTH_SHORT).show()
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$query")))
                                        }
                                    }
                                },
                                onNavigate = {
                                    val coords = String.format(Locale.US, "%.6f,%.6f", item.lat, item.lon)
                                    val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$coords")
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // 4. Apple-clean Emergency contacts card (overlapping avatars + '+' button).
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            words("Emergency contacts"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = wfColors.cardSurface,
            shadowElevation = 1.dp,
        ) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                ContactStack(circle, saved, onContacts)
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = wfColors.cardSurface,
        shadowElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(38.dp).background(tint.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(19.dp), tint = tint)
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ServicePlaceRow(
    item: MapplsNearbyItem,
    accent: Color,
    eta: MatrixEtaResult? = null,
    onCall: () -> Unit,
    onNavigate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val icon = when (item.categoryLabel) {
        "Towing" -> Iconsax.Outline.TruckFast
        "Mechanic", "Repair" -> Iconsax.Outline.Setting2
        "Fuel" -> Iconsax.Outline.GasStation
        "Tyre shop", "Tyre & puncture" -> Iconsax.Outline.Car
        "Hospital" -> Iconsax.Outline.Hospital
        "Pharmacy" -> Iconsax.Outline.Health
        "Police" -> Iconsax.Outline.ShieldTick
        else -> Iconsax.Outline.Location
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onNavigate)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(40.dp).background(accent.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val distText = (eta?.distanceMeters ?: item.distanceMeters?.toDouble())?.let { formatRouteDistance(it) }
            val etaMin = eta?.let { (it.durationSec / 60.0).toInt().coerceAtLeast(1) }
            val meta = listOfNotNull(
                item.categoryLabel,
                distText,
                etaMin?.let { "$it min away" },
            ).joinToString(" · ")
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Real 1-tap Call button (green when Mappls provides a direct phone number).
        val hasPhone = item.phone != null
        Surface(
            onClick = onCall,
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = if (hasPhone) wfColors.statusLive.copy(alpha = 0.15f) else colors.surfaceContainerLow,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Iconsax.Outline.Call,
                    if (hasPhone) "Call ${item.name}" else "Find phone for ${item.name}",
                    Modifier.size(17.dp),
                    tint = if (hasPhone) wfColors.statusLive else colors.onSurfaceVariant,
                )
            }
        }
        Surface(
            onClick = onNavigate,
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = colors.surfaceContainerLow,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_solar_directions),
                    "Navigate to ${item.name}",
                    Modifier.size(18.dp),
                    tint = colors.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun ContactStack(circle: List<Person>, saved: List<TrustedContact>, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val people = circle + saved.filter { contact ->
        circle.none { it.phone?.let(::internationalNumber) == contact.phone }
    }.map { Person(it.phone, it.name) }
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Manage emergency contacts", onClick = open)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy((-11).dp), verticalAlignment = Alignment.CenterVertically) {
            people.take(4).forEachIndexed { i, person ->
                Avatar(person, listOf(Ink, Color(0xFF24675F), Color(0xFF91465C), Color(0xFF545380))[i], 50.dp)
            }
            if (people.size > 4) {
                Surface(shape = CircleShape, color = colors.surfaceVariant, border = BorderStroke(2.dp, colors.surface)) {
                    Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) { Text("+${people.size - 4}") }
                }
            }
            Box(
                Modifier.size(50.dp).background(colors.surface, CircleShape).padding(2.dp).background(Coral, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Iconsax.Outline.Add, "Add or manage contacts", Modifier.size(24.dp), tint = Ink)
            }
        }
        Text(
            if (people.isEmpty()) "Add a trusted contact" else "${circle.size} in your circle · ${saved.size} saved on this phone",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
