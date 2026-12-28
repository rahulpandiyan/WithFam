package app.withfam.mobile

import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import app.withfam.mobile.ui.*

@Composable
internal fun Signature(modifier: Modifier = Modifier, light: Boolean = false) {
    Image(painterResource(if (light) R.drawable.withfam_dark else R.drawable.withfam), "WithFam", modifier)
}

// A winding road connects the wordmark and the section illustration.
@Composable
internal fun PageIntro(title: String, caption: String, icon: Int) {
    val dark = WithFamTheme.isDark
    val surface = MaterialTheme.colorScheme.surface
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
        WithFamTheme.colors.heroStart, surface)))) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start=20.dp,end=20.dp,top=14.dp,bottom=6.dp)) {
            Signature(Modifier.width(124.dp),dark)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(title,style=MaterialTheme.typography.headlineMedium)
                    Text(caption,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Image(painterResource(icon),null,Modifier.size(64.dp))
            }
        }
    }
}

internal fun placeArt(label: String): Int {
    val k = label.trim().lowercase()
    return when {
        k in setOf("home", "house", "flat", "apartment") || k.contains("home") || k.contains("house") -> R.drawable.place_3d_home
        k in setOf("office", "work", "company", "hq") || k.contains("office") || k.contains("work") -> R.drawable.place_3d_office
        k in setOf("college", "school", "university", "campus", "tuition") ||
            k.contains("college") || k.contains("school") || k.contains("univ") -> R.drawable.place_3d_college
        k in setOf("gym", "fitness", "workout", "yoga", "studio") ||
            k.contains("gym") || k.contains("fitness") || k.contains("workout") -> R.drawable.place_3d_gym
        k in setOf("hospital", "clinic", "doctor", "pharmacy", "medical") ||
            k.contains("hospital") || k.contains("clinic") || k.contains("health") || k.contains("medical") -> R.drawable.place_3d_hospital
        k in setOf("cafe", "coffee", "tea", "bakery", "restaurant", "bistro") ||
            k.contains("cafe") || k.contains("coffee") || k.contains("bakery") || k.contains("restaurant") || k.contains("chai") -> R.drawable.place_3d_cafe
        k in setOf("park", "garden", "ground", "playground", "lake") ||
            k.contains("park") || k.contains("garden") || k.contains("ground") || k.contains("lake") -> R.drawable.place_3d_park
        else -> R.drawable.place_3d_pin
    }
}

/**
 * Apple HIG / iOS 26-style interactive segmented tab view (`People | Places | Nearby`).
 * Raised white glass thumb follows your finger continuously when dragged and springs smoothly on tap.
 */
@Composable
internal fun CircleTabs(labels: List<String>, selected: Int, select: (Int) -> Unit) {
    val dark = WithFamTheme.isDark
    val colors = MaterialTheme.colorScheme
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val trackFill = if (dark) Color(0x26FFFFFF) else Color(0x12150B14)
    val thumbFill = if (dark) Color(0x3DFFFFFF) else Color.White
    val thumbBorder = if (dark) Color(0x40FFFFFF) else Color(0x1A150B14)

    val thumbIndex = remember { androidx.compose.animation.core.Animatable(selected.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var hoverIndex by remember { mutableIntStateOf(selected) }
    val latestSelect by rememberUpdatedState(select)
    val latestSelected by rememberUpdatedState(selected)

    LaunchedEffect(selected, dragging) {
        if (!dragging) {
            hoverIndex = selected
            thumbIndex.animateTo(
                selected.toFloat(),
                androidx.compose.animation.core.spring(dampingRatio = 0.78f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
            )
        }
    }

    val activeIdx = if (dragging) hoverIndex else selected

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .background(trackFill, CircleShape)
            .border(0.7.dp, if (dark) Color(0x26FFFFFF) else Color(0x18150B14), CircleShape)
            .padding(3.5.dp)
            .pointerInput(labels.size) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val slotW = (size.width.toFloat().coerceAtLeast(1f)) / labels.size
                    fun idxAt(x: Float): Float = ((x - slotW / 2f) / slotW).coerceIn(0f, (labels.size - 1).toFloat())

                    val startX = down.position.x
                    val startIdx = (startX / slotW).toInt().coerceIn(0, labels.size - 1)
                    var movedFar = false
                    dragging = true
                    hoverIndex = startIdx
                    scope.launch { thumbIndex.snapTo(idxAt(startX)) }

                    var released = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) {
                            released = change != null
                            break
                        }
                        change.consume()
                        val curX = change.position.x
                        if (kotlin.math.abs(curX - startX) > viewConfiguration.touchSlop * 0.5f) {
                            movedFar = true
                        }
                        val cont = idxAt(curX)
                        val nearest = kotlin.math.round(cont).toInt().coerceIn(0, labels.size - 1)
                        if (nearest != hoverIndex) {
                            hoverIndex = nearest
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        }
                        scope.launch { thumbIndex.snapTo(cont) }
                    }

                    val finalIdx = if (movedFar) hoverIndex else startIdx
                    dragging = false
                    if (released && finalIdx != latestSelected) {
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        latestSelect(finalIdx)
                    } else if (released && finalIdx == latestSelected) {
                        // Still allow tapping an action tab like "Places" if already active
                        latestSelect(finalIdx)
                    }
                    scope.launch {
                        thumbIndex.animateTo(
                            finalIdx.toFloat(),
                            androidx.compose.animation.core.spring(dampingRatio = 0.78f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                        )
                    }
                }
            },
    ) {
        val segWidth = maxWidth / labels.size
        // Same crisp 3D white clay pill at rest AND while swiping (no color flash, no zoom).
        val thumbBrush = Brush.verticalGradient(
            if (dark) listOf(Color(0x47FFFFFF), Color(0x32FFFFFF))
            else listOf(Color.White, Color(0xFFF6F1F4))
        )
        Box(
            modifier = Modifier
                .offset(x = segWidth * thumbIndex.value)
                .width(segWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    shadowElevation = if (dark) 0f else 3.dp.toPx()
                    shape = CircleShape
                    clip = false
                }
                .background(thumbBrush, CircleShape)
                .border(
                    width = 0.7.dp,
                    brush = Brush.verticalGradient(
                        if (dark) listOf(Color(0x66FFFFFF), Color(0x18FFFFFF))
                        else listOf(Color.White, Color(0x1E150B14))
                    ),
                    shape = CircleShape,
                ),
        )

        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { i, label ->
                val active = i == activeIdx
                val tint = if (active) colors.onSurface else colors.onSurfaceVariant
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 13.sp,
                        ),
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Shared elevated card container giving every WithFam screen crisp modern depth instead of flat dividers. */
@Composable
internal fun ModernCard(
    modifier: Modifier = Modifier,
    containerColor: Color = WithFamTheme.colors.cardSurface,
    border: BorderStroke? = BorderStroke(1.dp, WithFamTheme.colors.glassBorder),
    contentPadding: PaddingValues = PaddingValues(18.dp),
    shadowElevation: androidx.compose.ui.unit.Dp = 1.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = border,
            shadowElevation = shadowElevation,
        ) {
            Column(Modifier.padding(contentPadding), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = border,
            shadowElevation = shadowElevation,
        ) {
            Column(Modifier.padding(contentPadding), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

/**
 * Shows ONLY actionable late-arrival alerts (never clutters the UI with
 * "learning" badges, visit counts, or routine tables when everyone is on time).
 */
@Composable
internal fun LateArrivalsCard(alerts: List<LateArrivalAlert>, members: List<Person> = emptyList()) {
    if (alerts.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    ModernCard(
        containerColor = wfColors.cardSurface,
        border = BorderStroke(1.5.dp, wfColors.statusWarning),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(38.dp).background(wfColors.statusWarning.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Iconsax.Outline.Clock, null, Modifier.size(19.dp), tint = wfColors.statusWarning)
            }
            Text("Arrival check", style = MaterialTheme.typography.titleMedium, color = wfColors.statusWarning)
        }
        alerts.forEachIndexed { idx, alert ->
            if (idx > 0) HorizontalDivider(color = wfColors.glassBorder)
            val phone = members.firstOrNull { it.id == alert.pattern.subject }?.phone?.takeIf { it.isNotBlank() }
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(alert.title, style = MaterialTheme.typography.titleSmall)
                    Text(alert.body, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Surface(
                    onClick = {
                        val intent = if (phone != null) {
                            android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", phone, null))
                        } else {
                            android.content.Intent(android.content.Intent.ACTION_DIAL)
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    shape = CircleShape,
                    color = Coral,
                    contentColor = Ink,
                    shadowElevation = 3.dp,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Iconsax.Outline.Call, "Call ${alert.pattern.subjectName}", Modifier.size(24.dp), tint = Ink)
                    }
                }
            }
        }
    }
}


internal fun nearbyDistance(pin: Pin?, now: Long, target: CirclePlace?): Double? {
    if (pin == null || target == null || now - pin.time.toEpochMilli() !in -5000L..120000L) return null
    return ArrivalEngine.haversineMeters(pin.lat, pin.lon, target.lat, target.lon)
}

internal data class MeetingChoice(val place:CirclePlace,val farthest:Double,val count:Int)

internal fun meetingChoice(places:List<CirclePlace>,pins:List<Pin>,now:Long):MeetingChoice? {
    if(places.size<2) return null
    val recent=pins.filter { now-it.time.toEpochMilli() in -5000L..120000L }
        .distinctBy { it.subject }
    if(recent.size<2) return null
    return places.map { place ->
        MeetingChoice(place,recent.maxOf { pin ->
            ArrivalEngine.haversineMeters(pin.lat,pin.lon,place.lat,place.lon)
        },recent.size)
    }.minByOrNull { it.farthest }
}

@Composable
internal fun FamilyNearby(state: FamilyMapState, onPlaces: () -> Unit, onMember: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val target = state.places.find { it.id == selected }
        ?: state.places.find { it.label.equals("Home", true) } ?: state.places.firstOrNull()
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Who’s closest?", style=MaterialTheme.typography.titleLarge)
        if (target == null) {
            Text("Save a place to see who’s already there and who’s nearby.",color=colors.onSurfaceVariant)
            Button(onClick=onPlaces) { Text("Add a place") }
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            state.places.forEach { place ->
                FilterChip(selected=place.id==target.id,onClick={selected=place.id},label={ Text(place.label) })
            }
        }
        val now = System.currentTimeMillis()
        val rows = state.members.map { member ->
            val pin=state.pins.find { it.subject==member.id }
            Triple(member,pin,nearbyDistance(pin,now,target))
        }.sortedBy { it.third ?: Double.MAX_VALUE }
        val choice = meetingChoice(state.places,rows.mapNotNull { it.second },now)
        if (choice!=null) {
            val km = java.lang.String.format(java.util.Locale.getDefault(),"%.1f",choice.farthest/1000)
            Surface(onClick={ selected=choice.place.id },color=colors.surfaceContainerLow,shape=MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Image(painterResource(placeArt(choice.place.label)),null,Modifier.size(42.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Meet at ${choice.place.label}",style=MaterialTheme.typography.titleMedium)
                        Text("Closest fit for ${choice.count} people. The farthest is $km km away in a straight line.",
                            style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    }
                    Icon(Iconsax.Outline.ArrowRight2,"Compare distances",Modifier.size(18.dp))
                }
            }
        }
        Text("Straight-line distance to ${target.label}",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        rows.forEachIndexed { index,(member,pin,meters) ->
            if (meters==null && (index==0 || rows[index-1].third!=null)) {
                HorizontalDivider(color=colors.outlineVariant)
                Text("No recent location",style=MaterialTheme.typography.titleSmall)
            }
            val here = meters!=null && meters<=target.radiusMeters
            val age=pin?.let { (now-it.time.toEpochMilli())/1000L } ?: 0L
            val status = when {
                pin==null && member.id!="self" && !member.sharesLocation -> "Not sharing with you"
                pin==null -> "Waiting for location"
                meters==null -> if(age<0) "Waiting for a fresh location" else formatLastUpdated(age, verbose=true)
                here -> "At " + target.label
                else -> matchCirclePlace(state.places,pin.lat,pin.lon)?.let { "At " + it.label }
                    ?: pin.sheetMovement(age,null) ?: formatLastUpdated(age)
            }
            Row(Modifier.fillMaxWidth().clickable(enabled=pin!=null,onClickLabel="View on map") {
                onMember(member.id)
            }.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Avatar(member,if(member.id=="self") WithFamTheme.colors.selfAccent else Ink,44.dp)
                Column(Modifier.weight(1f)) {
                    Text(member.name,style=MaterialTheme.typography.titleMedium)
                    Text(status,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                }
                if(meters!=null) Text(when {
                    here -> "Here"
                    meters<1000 -> "${meters.toInt()} m"
                    else -> java.lang.String.format(java.util.Locale.getDefault(),"%.1f km",meters/1000)
                },style=MaterialTheme.typography.titleMedium,color=if(here) WithFamTheme.colors.statusLive else colors.onSurface)
            }
        }
    }
}
