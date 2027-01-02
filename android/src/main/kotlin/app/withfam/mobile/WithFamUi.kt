package app.withfam.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.rabehx.iconsax.outline.TickCircle
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.rotate
import io.github.rabehx.iconsax.outline.Add
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Color
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.ArrowLeft2
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.WithFamTheme

// A short route between two points, repeated on the map and member sheets.
@Composable
internal fun FamGrip(modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .48f)
    Canvas(modifier.size(44.dp, 6.dp)) {
        val r = size.height / 2
        drawLine(line, Offset(r, r), Offset(size.width - 4*r, r), 4.dp.toPx(), StrokeCap.Round)
        drawCircle(Coral, r, Offset(size.width - r, r))
    }
}

@Composable
internal fun FamTitle(text: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    Text(text, modifier.semantics { heading() },
        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun FamMedallion(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier, shape = CircleShape, color = Coral.copy(alpha = if (WithFamTheme.isDark) .17f else .10f)) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
internal fun FamPortraits(people: List<Person>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
        people.take(3).forEachIndexed { i, person ->
            Avatar(person, if (i % 2 == 0) WithFamTheme.colors.selfAccent else WithFamTheme.colors.placeAccent, 36.dp)
        }
    }
}

@Composable
internal fun FamDistanceChart(days: List<Pair<java.time.LocalDate, Double>>, modifier: Modifier = Modifier) {
    val peak = days.maxOfOrNull { it.second } ?: return
    if (peak <= 0) return
    val format = java.time.format.DateTimeFormatter.ofPattern("d MMM")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(58.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom) {
            days.forEach { (day, metres) ->
                val height = (metres / peak).toFloat().coerceIn(0f, 1f)
                val color = if (metres == peak) Coral else androidx.compose.ui.graphics.Color.White.copy(alpha = .58f)
                Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                    Surface(Modifier.widthIn(max = 22.dp).fillMaxWidth().height((height * 54 + 3).dp)
                        .semantics { contentDescription = day.format(format) + ", " + metres.toInt() + " metres" },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(5.dp),
                        color = if (metres > 0) color else color.copy(alpha = .22f)) {}
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(days.first().first.format(format), style = MaterialTheme.typography.labelSmall)
            Text(days.last().first.format(format), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun FamPageBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    close: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Surface(shape = CircleShape, color = WithFamTheme.colors.cardSurface) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    if (close) Icon(Iconsax.Outline.Add, "Close", Modifier.size(25.dp).rotate(45f))
                    else Icon(Iconsax.Outline.ArrowLeft2, "Back", Modifier.size(21.dp))
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
internal fun FamSheetHandle() {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = 36.dp, height = 4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (WithFamTheme.isDark) 0.42f else 0.28f)),
        )
    }
}

/**
 * Shared Coral Pop v2 + Apple-HIG ModalBottomSheet wrapper used across pickers,
 * forms, and configuration sheets instead of cramped DropdownMenus or center dialogs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FamModalSheet(
    title: String,
    onDismissRequest: () -> Unit,
    subtitle: String? = null,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        dragHandle = { FamSheetHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

@Composable
internal fun SheetOptionRow(
    title: String,
    selected: Boolean = false,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) Coral else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                Iconsax.Outline.TickCircle,
                contentDescription = "Selected",
                modifier = Modifier.size(20.dp),
                tint = Coral,
            )
        }
    }
}

@Composable
internal fun FamDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    text: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    containerColor: Color = WithFamTheme.colors.cardSurface,
) {
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Keep outside taps separate from fields, text selection and scrolling.
            Spacer(Modifier.matchParentSize().pointerInput(onDismissRequest) {
                detectTapGestures { onDismissRequest() }
            })
            Box(Modifier.safeDrawingPadding().imePadding().padding(18.dp)) {
                Surface(Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp), color = containerColor,
                    contentColor = MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        icon?.let { Box(Modifier.align(Alignment.CenterHorizontally)) { it() } }
                        Box(Modifier.semantics { heading() }) {
                            ProvideTextStyle(MaterialTheme.typography.titleLarge, title)
                        }
                        if (text != null) ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            dismissButton?.invoke()
                            Surface(shape = CircleShape, color = Coral.copy(alpha = .10f)) { confirmButton() }
                        }
                    }
                }
            }
        }
    }
}
