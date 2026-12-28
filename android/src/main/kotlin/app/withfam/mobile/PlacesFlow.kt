package app.withfam.mobile

import androidx.compose.ui.input.pointer.pointerInput
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.Manrope
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.filled.*
import io.github.rabehx.iconsax.outline.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** Navigation state for the Life360-style multi-screen Saved Places flow. */
sealed class PlacesRoute {
    data object List : PlacesRoute()
    data object Add : PlacesRoute()
    data class PickOnMap(
        val initialLat: Double,
        val initialLon: Double,
        val presetName: String = "",
        val initialAddress: String? = null,
        val existing: CirclePlace? = null,
    ) : PlacesRoute()
}

internal data class PlaceCandidate(
    val title: String,
    val subtitle: String,
    val lat: Double,
    val lon: Double,
)

private fun bestUserCoords(context: Context): Pair<Double, Double>? {
    val now = System.currentTimeMillis()
    if (context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        return null
    }
    LiveLocationService.lastFix?.takeIf { now - it.time.toEpochMilli() in 0L..900000L }?.let { return it.lat to it.lon }
    val gps = context.getSystemService(LocationManager::class.java) ?: return null
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= 31 && gps.hasProvider("fused")) add("fused")
        add("gps")
        add("network")
    }
    return providers.mapNotNull { provider ->
        runCatching { gps.getLastKnownLocation(provider) }.getOrNull()
    }.filter { it.accuracy > 0 && now - it.time in 0L..900000L }.maxByOrNull { it.time }?.let { it.latitude to it.longitude }
}

private fun formatDist(meters: Double): String =
    if (meters < 1000.0) "${meters.roundToInt()} m away"
    else String.format(Locale.US, "%.1f km away", meters / 1000.0)

@Suppress("DEPRECATION")
private fun searchAddresses(
    context: Context,
    query: String,
    biasLat: Double?,
    biasLon: Double?,
): List<PlaceCandidate> {
    if (!Geocoder.isPresent()) return emptyList()
    val geocoder = Geocoder(context, Locale.getDefault())
    val raw = try {
        val biased = if (biasLat != null && biasLon != null) {
            geocoder.getFromLocationName(
                query,
                8,
                (biasLat - 0.5).coerceAtLeast(-90.0),
                (biasLon - 0.5).coerceAtLeast(-180.0),
                (biasLat + 0.5).coerceAtMost(90.0),
                (biasLon + 0.5).coerceAtMost(180.0),
            ).orEmpty()
        } else emptyList()
        biased.ifEmpty { geocoder.getFromLocationName(query, 8).orEmpty() }
    } catch (_: IOException) {
        emptyList()
    } catch (_: RuntimeException) {
        emptyList()
    }
    return raw.mapNotNull { addr ->
        if (!addr.hasLatitude() || !addr.hasLongitude()) return@mapNotNull null
        val title = listOfNotNull(addr.featureName, addr.thoroughfare, addr.subLocality, addr.locality)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.matches(Regex("^\\d+$")) }
            ?: addr.getAddressLine(0)?.substringBefore(",")?.trim()
            ?: return@mapNotNull null
        val full = addr.getAddressLine(0)?.trim().orEmpty()
        val subtitle = if (full.isNotBlank()) full else listOfNotNull(addr.subLocality, addr.locality, addr.adminArea).joinToString(", ")
        PlaceCandidate(title, subtitle, addr.latitude, addr.longitude)
    }.distinctBy { "${it.title.lowercase()}_${String.format(Locale.US, "%.3f,%.3f", it.lat, it.lon)}" }
}

@Suppress("DEPRECATION")
private fun loadNearbyPopularPlaces(
    context: Context,
    lat: Double,
    lon: Double,
): List<PlaceCandidate> {
    val local = providerSuggestions(context,lat,lon)
    if (local.isNotEmpty()) return local
    // Use named destinations, never arbitrary street addresses at offset coordinates.
    return listOf("park","school","hospital","shopping mall")
        .flatMap { searchAddresses(context,it,lat,lon).take(3) }
        .filter { ArrivalEngine.haversineMeters(lat,lon,it.lat,it.lon) <= 10000 }
        .distinctBy { it.title.lowercase() }
        .sortedBy { ArrivalEngine.haversineMeters(lat,lon,it.lat,it.lon) }
        .take(6)
}

/** Root host for the 3-screen Saved Places flow (List → Add → Locate on map). */
@Composable
fun PlacesFlowHost(
    m: FamilyModel,
    initialRoute: PlacesRoute,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    var stack by remember { mutableStateOf(listOf(initialRoute)) }
    val current = stack.last()

    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1) else onExit()
    }
    BackHandler { pop() }

    val own = remember(current,LiveLocationService.lastFix != null) { bestUserCoords(context) }
    // A neutral camera starting point is never used as the user's location.
    val fallbackCoords = own ?: (12.9716 to 77.5946)
    val drafts = rememberSaveableStateHolder()
    when (val route = current) {
        is PlacesRoute.List -> PlacesListScreen(
            m = m,
            onBack = { pop() },
            onAddPlace = { stack = stack + PlacesRoute.Add },
            onOpenPlace = { place ->
                stack = stack + PlacesRoute.PickOnMap(
                    initialLat = place.lat,
                    initialLon = place.lon,
                    presetName = place.label,
                    initialAddress = null,
                    existing = place,
                )
            },
        )
        is PlacesRoute.Add -> drafts.SaveableStateProvider("search") { AddPlaceScreen(
            userLat = own?.first,
            userLon = own?.second,
            onBack = { pop() },
            onLocateOnMap = { presetName ->
                stack = stack + PlacesRoute.PickOnMap(
                    initialLat = fallbackCoords.first,
                    initialLon = fallbackCoords.second,
                    presetName = presetName,
                )
            },
            onSelectCandidate = { candidate ->
                stack = stack + PlacesRoute.PickOnMap(
                    initialLat = candidate.lat,
                    initialLon = candidate.lon,
                    presetName = candidate.title.take(32),
                    initialAddress = candidate.subtitle,
                )
            },
        ) }
        is PlacesRoute.PickOnMap -> PickPlaceOnMapScreen(
            m = m,
            initialLat = route.initialLat,
            initialLon = route.initialLon,
            initialName = route.presetName,
            initialAddress = route.initialAddress,
            existing = route.existing,
            onBack = { pop() },
            onSaved = {
                stack = listOf(PlacesRoute.List)
            },
        )
    }
}

@Composable
private fun PlacesListScreen(
    m: FamilyModel,
    onBack: () -> Unit,
    onAddPlace: () -> Unit,
    onOpenPlace: (CirclePlace) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val places = m.places
    val myUid = m.currentUid
    val hasCircle = m.family?.id != null
    val myCoords = remember(places) { bestUserCoords(context) }
    var pendingRemoval by remember { mutableStateOf<CirclePlace?>(null) }

    pendingRemoval?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Remove ${target.label}?") },
            text = { Text("This removes the saved place for everyone in your circle.") },
            confirmButton = {
                TextButton(onClick = { pendingRemoval = null; m.deletePlace(target.id) }) {
                    Text("Remove", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) {
                    Text("Cancel", color = colors.onSurface)
                }
            },
        )
    }

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Iconsax.Outline.ArrowLeft2, "Back", tint = colors.onSurface, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Saved places", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        if (hasCircle) "${m.family?.name ?: "Circle"} · ${places.size} / 20 saved"
                        else "Join a circle to share places",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        bottomBar = {
            if (hasCircle && places.size < 20) {
                Surface(
                    color = colors.surface,
                    shadowElevation = 8.dp,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Button(
                            onClick = onAddPlace,
                            elevation = actionDepth(),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                        ) {
                            Text("Add a place", fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
            }
        },
    ) { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (m.placesRuleBlocked) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (WithFamTheme.isDark) Color(0xFF3A280A) else Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, Color(0xFFD97706)),
                ) {
                    Text(
                        "Places couldn’t sync. Check your circle access and try again.",
                        Modifier.padding(14.dp),
                        fontSize = 13.sp,
                        color = if (WithFamTheme.isDark) Color(0xFFFDE68A) else Color(0xFF92400E),
                    )
                }
            }

            if (places.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = colors.surfaceVariant.copy(alpha = 0.5f),
                ) {
                    Column(
                        Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(painterResource(R.drawable.place_3d_home), null, Modifier.size(84.dp))
                        Text("No saved places yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Add Home, Office, or College so everyone in your circle gets automatic check-in and departure alerts.",
                            color = colors.onSurfaceVariant,
                            fontSize = 13.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            } else {
                places.forEach { place ->
                    val dist = myCoords?.let { (lat, lon) ->
                        ArrivalEngine.haversineMeters(lat, lon, place.lat, place.lon)
                    }
                    val canRemove = myUid != null && place.createdBy == myUid
                    Surface(
                        onClick = { onOpenPlace(place) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f)),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Image(painterResource(placeArt(place.label)), null, Modifier.size(52.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(place.label, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(
                                    buildString {
                                        dist?.let { append(formatDist(it)).append(" · ") }
                                        append("${place.radiusMeters.toInt()} m zone · By ${if (canRemove) "you" else place.createdByName}")
                                    },
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            if (canRemove) {
                                IconButton(onClick = { pendingRemoval = place }) {
                                    Icon(Iconsax.Outline.Trash, "Remove", tint = colors.error, modifier = Modifier.size(20.dp))
                                }
                            } else {
                                Icon(Iconsax.Outline.ArrowRight2, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AddPlaceScreen(
    userLat: Double?,
    userLon: Double?,
    onBack: () -> Unit,
    onLocateOnMap: (presetName: String) -> Unit,
    onSelectCandidate: (PlaceCandidate) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val dark = WithFamTheme.isDark
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<PlaceCandidate>>(emptyList()) }
    var nearbyPlaces by remember { mutableStateOf<List<PlaceCandidate>>(emptyList()) }
    var loadingNearby by remember { mutableStateOf(true) }

    LaunchedEffect(userLat, userLon) {
        loadingNearby = true
        nearbyPlaces = withContext(Dispatchers.IO) {
            if(userLat!=null && userLon!=null) loadNearbyPopularPlaces(context.applicationContext, userLat, userLon) else emptyList()
        }
        loadingNearby = false
    }

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            searchResults = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(350)
        searchResults = withContext(Dispatchers.IO) {
            searchAddresses(context.applicationContext, trimmed, userLat, userLon)
        }
        searching = false
    }

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Iconsax.Outline.ArrowLeft2, "Back", tint = colors.onSurface, modifier = Modifier.size(22.dp))
                }
                Text("Add a place", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        },
    ) { inset ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inset)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Address search field
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceVariant.copy(alpha = if (dark) 0.55f else 0.7f),
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Iconsax.Outline.Location, null, tint = Coral, modifier = Modifier.size(20.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text("Enter address, street or landmark", color = colors.onSurfaceVariant, fontSize = 15.sp)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = colors.onSurface, fontSize = 15.sp, fontFamily = Manrope),
                            cursorBrush = SolidColor(Coral),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Surface(
                            onClick = { query = "" },
                            shape = CircleShape,
                            color = colors.onSurfaceVariant.copy(alpha = 0.16f),
                            modifier = Modifier.size(26.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("×", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Prominent Life360-style "Locate on map" action card
            Surface(
                onClick = { onLocateOnMap(query.trim().take(32)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Coral.copy(alpha = if (dark) 0.18f else 0.12f),
                border = BorderStroke(1.dp, Coral.copy(alpha = 0.45f)),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(shape = CircleShape, color = Coral, modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Iconsax.Outline.Gps, "Locate on map", tint = Ink, modifier = Modifier.size(20.dp))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Locate on map", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = colors.onSurface)
                        Text("Move the pin to the exact spot and save", fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                    Icon(Iconsax.Outline.ArrowRight2, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }

            if (query.trim().length >= 2) {
                Text("Search results", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.onSurfaceVariant)
                if (searching) {
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Coral)
                        Text("Searching addresses…", color = colors.onSurfaceVariant, fontSize = 13.sp)
                    }
                } else if (searchResults.isEmpty()) {
                    Text(
                        "No exact matches found. Try tapping “Locate on map” above to place the pin manually.",
                        color = colors.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                } else {
                    searchResults.forEach { candidate ->
                        CandidateRow(candidate, userLat, userLon) { onSelectCandidate(candidate) }
                    }
                }
            } else {
                // Quick place type presets
                Text("Quick add", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("Home", "Office", "College", "Gym", "Hospital", "Cafe", "Park").forEach { preset ->
                        Surface(
                            onClick = { onLocateOnMap(preset) },
                            shape = RoundedCornerShape(50),
                            color = colors.surfaceVariant.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f)),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Image(painterResource(placeArt(preset)), null, Modifier.size(24.dp))
                                Text(preset, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                            }
                        }
                    }
                }

                // Popular nearby places based on user's current location
                Text("Nearby places", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.onSurfaceVariant)
                if (loadingNearby) {
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Coral)
                        Text("Finding nearby places…", color = colors.onSurfaceVariant, fontSize = 13.sp)
                    }
                } else if (nearbyPlaces.isEmpty()) {
                    Text(
                        if(userLat==null) "No recent location. Search for an address or choose a spot on the map." else "No nearby results. Try a street name or choose a spot on the map.",
                        color = colors.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                } else {
                    nearbyPlaces.forEach { candidate ->
                        CandidateRow(candidate, userLat, userLon) { onSelectCandidate(candidate) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CandidateRow(
    candidate: PlaceCandidate,
    userLat: Double?,
    userLon: Double?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dist = remember(candidate, userLat, userLon) {
        if (userLat==null || userLon==null) "" else formatDist(ArrivalEngine.haversineMeters(userLat, userLon, candidate.lat, candidate.lon))
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painterResource(placeArt(candidate.title)),
                contentDescription = null,
                modifier = Modifier.size(40.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(candidate.title, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(dist, candidate.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Iconsax.Outline.ArrowRight2, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PickPlaceOnMapScreen(
    m: FamilyModel,
    initialLat: Double,
    initialLon: Double,
    initialName: String,
    initialAddress: String?,
    existing: CirclePlace?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val dark = WithFamTheme.isDark
    val glass = if (dark) Color(0xE8231926) else Color(0xF5FFFFFF)
    val border = if (dark) Color(0x2EFFFFFF) else Color(0x18231725)

    var centerLat by remember { mutableDoubleStateOf(initialLat) }
    var centerLon by remember { mutableDoubleStateOf(initialLon) }
    var dragging by remember { mutableStateOf(false) }
    var radiusMeters by remember { mutableDoubleStateOf(existing?.radiusMeters ?: 100.0) }
    var placeName by rememberSaveable { mutableStateOf(initialName) }
    var address by remember { mutableStateOf(initialAddress) }
    var lookingUp by remember { mutableStateOf(initialAddress == null) }
    var saving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var recenterTrigger by remember { mutableIntStateOf(0) }
    var recenterLat by remember { mutableDoubleStateOf(initialLat) }
    var recenterLon by remember { mutableDoubleStateOf(initialLon) }

    LaunchedEffect(centerLat, centerLon, dragging) {
        if (dragging) return@LaunchedEffect
        address = null
        lookingUp = true
        delay(250)
        address = withContext(Dispatchers.IO) {
            lookupAddress(context.applicationContext, centerLat, centerLon)
        }
        lookingUp = false
    }

    val pinLift by animateDpAsState(
        targetValue = if (dragging) 12.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "pinLift",
    )

    val density = LocalDensity.current
    var panelHeight by remember { mutableStateOf(300.dp) }
    var mapFailed by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val panelMax = maxHeight * .55f
        val mapInset = minOf(panelMax,panelHeight)
        // Full-screen interactive map with live geofence radius circle
        PlacePickerMap(
            initialLat = initialLat,
            initialLon = initialLon,
            radiusMeters = radiusMeters,
            recenterTrigger = recenterTrigger,
            recenterLat = recenterLat,
            recenterLon = recenterLon,
            onAvailable = { ready = it; mapFailed = !it },
            onCenterChanged = { lat, lon, isDragging ->
                centerLat = lat
                centerLon = lon
                dragging = isDragging
            },
            modifier = Modifier.fillMaxSize().padding(bottom = mapInset),
        )

        // Fixed center teardrop pin floating cleanly over the exact target coordinate
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = mapInset)
                .then(if (existing == null) Modifier else Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(width = 16.dp, height = 6.dp)
                    .background(Color.Black.copy(alpha = if (dragging) 0.16f else 0.28f), CircleShape)
            )
            Column(
                modifier = Modifier.offset(y = (-29).dp - pinLift),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Coral,
                    border = BorderStroke(3.dp, Color.White),
                    shadowElevation = 8.dp,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Iconsax.Filled.Location, null, tint = Ink, modifier = Modifier.size(22.dp))
                    }
                }
                Box(
                    Modifier
                        .size(width = 4.dp, height = 10.dp)
                        .background(Coral, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                )
            }
        }

        // Top floating header
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, start = 14.dp, end = 14.dp),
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
                IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                    Icon(Iconsax.Outline.ArrowLeft2, "Back", tint = colors.onSurface, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(existing?.label ?: "Locate on map", maxLines=1,overflow=TextOverflow.Ellipsis,style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        if (mapFailed) "Map unavailable. Go back and retry." else if(existing!=null) "Saved place · ${existing.radiusMeters.toInt()} m" else if (dragging) "Release to place pin…" else "Move the map under the pin",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant,
                    )
                }
                if(existing==null) Surface(
                    onClick = {
                        if(bestUserCoords(context)==null) errorMsg="Your location isn’t available yet. Move the map to choose a spot."
                        bestUserCoords(context)?.let { (lat, lon) ->
                            recenterLat = lat
                            recenterLon = lon
                            recenterTrigger++
                        }
                    },
                    shape = CircleShape,
                    color = Coral.copy(alpha = 0.14f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Iconsax.Outline.Gps, "My location", tint = Coral, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // Bottom confirmation panel
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max=panelMax)
                .onSizeChanged { panelHeight = with(density) { it.height.toDp() } }
                .shadow(16.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, border),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        when {
                            existing != null -> address ?: if (lookingUp) "Finding address…" else existing.label
                            dragging -> "Moving pin…"
                            address != null -> address!!
                            lookingUp -> "Finding address…"
                            else -> "Selected location"
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (existing!=null) "Saved by ${existing.createdByName} · ${existing.radiusMeters.toInt()} m area" else "Your circle will see this place.",
                        fontSize = 11.5.sp,
                        color = colors.onSurfaceVariant,
                    )
                }

                if(existing!=null) {
                    OutlinedButton(onBack,Modifier.fillMaxWidth()) { Text("Back to places",color=colors.onSurface) }
                    return@Column
                }
                // Quick name chips
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("Home", "Office", "College", "Gym").forEach { preset ->
                        val active = placeName.trim().equals(preset, ignoreCase = true)
                        Surface(
                            onClick = { placeName = preset },
                            shape = RoundedCornerShape(50),
                            color = if (active) Coral else colors.surfaceVariant.copy(alpha = 0.65f),
                            contentColor = if (active) Ink else colors.onSurface,
                        ) {
                            Text(
                                preset,
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // Place name field + radius selector
                FamField(
                    value = placeName,
                    onValueChange = { placeName = it.take(32) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Place name") },
                )

                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Radius", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
                    listOf(100.0, 150.0, 250.0, 500.0).forEach { r ->
                        val active = radiusMeters == r
                        Surface(
                            onClick = { radiusMeters = r },
                            shape = RoundedCornerShape(50),
                            color = if (active) Ink else colors.surfaceVariant.copy(alpha = 0.65f),
                            contentColor = if (active) Color.White else colors.onSurface,
                        ) {
                            Text(
                                "${r.toInt()} m",
                                Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                errorMsg?.let { Text(it, color = colors.error, fontSize = 12.sp) }

                Button(
                    onClick = {
                        val trimmed = placeName.trim()
                        if (trimmed.isEmpty()) {
                            errorMsg = "Enter a name for this place."
                            return@Button
                        }
                        saving = true
                        errorMsg = null
                        m.addPlace(trimmed, centerLat, centerLon, radiusMeters) { ok, err ->
                            saving = false
                            if (ok) onSaved() else errorMsg = err ?: "Couldn’t save place."
                        }
                    },
                    enabled = ready && !saving && !dragging && placeName.isNotBlank() && m.places.size < 20,
                    elevation = actionDepth(),
                    modifier = Modifier.fillMaxWidth().heightIn(min=52.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                ) {
                    Text(
                        if (saving) "Saving…" else "Save place · ${radiusMeters.toInt()} m",
                        fontFamily = Manrope,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }
            }
        }
    }
}
