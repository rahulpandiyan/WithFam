package app.withfam.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.Crown
import io.github.rabehx.iconsax.outline.Edit2
import io.github.rabehx.iconsax.outline.Logout
import io.github.rabehx.iconsax.outline.ShieldTick
import io.github.rabehx.iconsax.outline.Trash
import io.github.rabehx.iconsax.outline.UserAdd
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CircleManagementScreen(
    m: FamilyModel,
    onInvite: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val f = m.family
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val myUid = m.currentUid
    val isAdmin = f?.isAdmin(myUid) == true
    val nowMs = remember(f?.myBubbleUntil, f?.people) { System.currentTimeMillis() }
    val savedCircles = remember(f?.id, f?.name, isAdmin) {
        if (f?.id != null) MultiCircleStore.upsert(context, f.id, f.name ?: "My circle", isAdmin)
        else MultiCircleStore.load(context)
    }

    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember(f?.name) { mutableStateOf(f?.name.orEmpty()) }
    var managingMember by remember { mutableStateOf<Person?>(null) }
    var confirmTransfer by remember { mutableStateOf<Person?>(null) }
    var confirmRemove by remember { mutableStateOf<Person?>(null) }
    var showLeaveDialog by remember { mutableStateOf(false) }

    LaunchedEffect(f?.id) {
        if (f != null && f.id == null) onClose()
    }

    if (f == null || f.id == null) {
        Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Coral)
        }
        return
    }

    val totalMembers = f.people.size + 1

    Box(Modifier.fillMaxSize().background(colors.surface)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Apple HIG top bar
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    onClick = onClose,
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
                        "Manage circle",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${f.name ?: "My circle"} · $totalMembers ${if (totalMembers == 1) "member" else "members"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                m.error?.let { err ->
                    AppleSnackbar(text = err, isError = true, onDismiss = m::clearError)
                }
                m.notice?.let { msg ->
                    LaunchedEffect(msg) {
                        kotlinx.coroutines.delay(3200L)
                        m.clearNotice()
                    }
                    AppleSnackbar(text = msg, isError = false, onDismiss = m::clearNotice)
                }

                // Circle identity card
                ModernCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    f.name ?: "My circle",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isAdmin) {
                                    RolePill("Admin", Coral)
                                }
                            }
                            Text(
                                if (isAdmin) "You can rename this circle and manage members."
                                else "Only the circle admin can rename this circle.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (isAdmin) {
                            ClayOutlineButton(
                                label = "Edit",
                                enabled = !m.busy,
                                height = 40.dp,
                                horizontalPadding = 14.dp,
                                fillWidth = false,
                                leadingIcon = { Icon(Iconsax.Outline.Edit2, null, Modifier.size(16.dp), tint = colors.onSurface) },
                                onClick = {
                                    renameDraft = f.name.orEmpty()
                                    showRenameDialog = true
                                },
                            )
                        }
                    }
                }

                // Add members card
                ModernCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .background(Coral.copy(alpha = 0.14f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Iconsax.Outline.UserAdd, null, Modifier.size(22.dp), tint = Coral)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Add members", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                if (f.invitesPaused) "New invites are paused by the admin"
                                else "Single-use invite code · Valid for 7 days",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        ClayButton(
                            label = "Invite",
                            enabled = !m.busy && m.stop == null && !f.invitesPaused,
                            height = 42.dp,
                            horizontalPadding = 18.dp,
                            fillWidth = false,
                            modifier = Modifier.widthIn(min = 84.dp),
                            onClick = onInvite,
                        )
                    }
                    if (isAdmin) {
                        HorizontalDivider(color = wfColors.glassBorder)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Pause new invites", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Blocks creating or redeeming invite codes until turned off",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = f.invitesPaused,
                                onCheckedChange = { m.setInvitesPaused(it) },
                                enabled = !m.busy,
                            )
                        }
                    }
                }

                // Bubble privacy card
                ModernCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .background(Coral.copy(alpha = 0.14f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Iconsax.Outline.ShieldTick, null, Modifier.size(20.dp), tint = Coral)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Bubble privacy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Shows an honest ~1 km area instead of your exact street.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }

                    if (isAdmin) {
                        HorizontalDivider(color = wfColors.glassBorder)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Allow Bubble mode", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Circle-wide switch for all members",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = f.bubbleEnabled,
                                onCheckedChange = { m.setCircleBubbleEnabled(it) },
                                enabled = !m.busy,
                            )
                        }
                    }

                    HorizontalDivider(color = wfColors.glassBorder)
                    when {
                        !f.bubbleEnabled -> {
                            Text(
                                "Bubble mode is currently turned off for this circle.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        !f.myBubbleAllowed -> {
                            Text(
                                "The circle admin has paused Bubble access for your account.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        f.isMyBubbleActive(nowMs) -> {
                            val remaining = formatRemainingBubble(f.myBubbleUntil, nowMs)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Bubble is active", style = MaterialTheme.typography.titleSmall, color = Coral, fontWeight = FontWeight.Bold)
                                    Text(
                                        "$remaining · Others see ~1 km",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                ClayOutlineButton(
                                    label = "End Bubble",
                                    enabled = !m.busy,
                                    height = 42.dp,
                                    fillWidth = false,
                                    borderColor = Coral.copy(alpha = 0.5f),
                                    lipColorOverride = Coral.copy(alpha = 0.35f),
                                    onClick = { m.setMyBubble(null) },
                                )
                            }
                        }
                        else -> {
                            Text("Start your Bubble", style = MaterialTheme.typography.titleSmall)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(60 to "1 h", 180 to "3 h", 360 to "6 h").forEach { (mins, label) ->
                                    ClayOutlineButton(
                                        label = label,
                                        enabled = !m.busy,
                                        height = 44.dp,
                                        modifier = Modifier.weight(1f),
                                        borderColor = Coral.copy(alpha = 0.45f),
                                        lipColorOverride = Coral.copy(alpha = 0.28f),
                                        onClick = { m.setMyBubble(mins) },
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        "Speed, heading, and exact address are hidden while Bubble is on. SOS always overrides Bubble.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    )

                    if (m.places.isNotEmpty()) {
                        HorizontalDivider(color = wfColors.glassBorder)
                        Text("Auto-Bubble zones", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Tap places where ~1 km Bubble should turn on automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            m.places.forEach { place ->
                                val selected = place.id in m.autoBubbleZoneIds
                                FilterChip(
                                    selected = selected,
                                    onClick = { m.toggleAutoBubbleZone(place.id) },
                                    label = { Text(place.label) },
                                )
                            }
                        }
                    }
                }

                // FR-36: Multi-circle directory (single active sharing scope enforced).
                if (savedCircles.isNotEmpty()) {
                    ModernCard {
                        Text("Your circles", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        savedCircles.forEach { rec ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(rec.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                if (rec.id == f.id) RolePill("Active", Coral)
                                else if (rec.isAdmin) RolePill("Admin", colors.onSurfaceVariant)
                            }
                        }
                        Text(
                            "One circle is active at a time so live sharing scope stays clear and explicit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                // Members list (no trailing arrows!)
                ModernCard {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Members", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (isAdmin && f.people.isNotEmpty()) {
                            Text(
                                "Tap a member to manage Bubble access, transfer admin, or remove them.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }

                    // Self row
                    val selfPerson = Person("self", m.name ?: "You", photo = f.photo, phone = f.myPhone)
                    MemberManageRow(
                        person = selfPerson,
                        displayName = "${m.name ?: "You"} (You)",
                        isOwner = isAdmin,
                        bubbleActive = f.isMyBubbleActive(nowMs),
                        bubbleBlocked = !f.myBubbleAllowed,
                        clickable = false,
                        onClick = {},
                    )

                    f.people.forEach { peer ->
                        HorizontalDivider(color = wfColors.glassBorder)
                        MemberManageRow(
                            person = peer,
                            displayName = peer.name,
                            isOwner = f.ownerUid == peer.id,
                            bubbleActive = peer.isBubbleActive(nowMs),
                            bubbleBlocked = !peer.bubbleAllowed,
                            clickable = isAdmin && !m.busy,
                            onClick = { managingMember = peer },
                        )
                    }
                }

                // Leave circle button
                ClayOutlineButton(
                    label = if (isAdmin && f.people.isEmpty()) "Close and leave circle" else "Leave circle",
                    enabled = !m.busy,
                    modifier = Modifier.fillMaxWidth(),
                    height = 50.dp,
                    contentColor = colors.error,
                    borderColor = colors.error.copy(alpha = 0.45f),
                    lipColorOverride = colors.error.copy(alpha = 0.25f),
                    leadingIcon = { Icon(Iconsax.Outline.Logout, null, Modifier.size(18.dp), tint = colors.error) },
                    onClick = { showLeaveDialog = true },
                )

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename circle") },
            text = {
                FamField(
                    value = renameDraft,
                    onValueChange = { if (it.length <= 48) renameDraft = it },
                    label = { Text("Circle name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = renameDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            m.renameCircle(trimmed)
                            showRenameDialog = false
                        }
                    },
                    enabled = renameDraft.trim().isNotEmpty() && !m.busy,
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    managingMember?.let { selected ->
        val latest = f.people.find { it.id == selected.id } ?: selected
        ModalBottomSheet(
            onDismissRequest = { managingMember = null },
            containerColor = colors.surface,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Avatar(latest, Coral, 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(latest.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        latest.phone?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
                HorizontalDivider(color = wfColors.glassBorder)

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow Bubble access", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Lets ${latest.name} share a ~1 km area instead of exact street",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = latest.bubbleAllowed,
                        onCheckedChange = { allowed ->
                            m.setMemberBubbleAllowed(latest.id, allowed)
                        },
                        enabled = !m.busy,
                    )
                }

                HorizontalDivider(color = wfColors.glassBorder)

                Surface(
                    onClick = {
                        managingMember = null
                        confirmTransfer = latest
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Iconsax.Outline.Crown, null, Modifier.size(20.dp), tint = Coral)
                        Column(Modifier.weight(1f)) {
                            Text("Make admin", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Hand over circle management to ${latest.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }

                Surface(
                    onClick = {
                        managingMember = null
                        confirmRemove = latest
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = colors.error.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Iconsax.Outline.Trash, null, Modifier.size(20.dp), tint = colors.error)
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Remove from circle",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.error,
                            )
                            Text(
                                "They will lose access to this circle immediately",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    confirmTransfer?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmTransfer = null },
            title = { Text("Transfer admin to ${target.name}?") },
            text = {
                Text("${target.name} will be able to rename the circle, manage Bubble access, remove members, or leave after transferring admin.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        m.transferAdmin(target.id)
                        confirmTransfer = null
                    },
                ) {
                    Text("Make admin", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmTransfer = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    confirmRemove?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${target.name}?") },
            text = {
                Text("${target.name} will be removed from ${f.name ?: "this circle"} and won’t see family locations anymore.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        m.removeMember(target.id)
                        confirmRemove = null
                    },
                ) {
                    Text("Remove", color = colors.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showLeaveDialog) {
        val mustTransfer = isAdmin && f.people.isNotEmpty()
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = {
                Text(
                    when {
                        mustTransfer -> "Transfer admin first"
                        isAdmin -> "Close and leave circle?"
                        else -> "Leave ${f.name ?: "circle"}?"
                    }
                )
            },
            text = {
                Text(
                    when {
                        mustTransfer -> "You’re the circle admin. Tap another member above and choose “Make admin” before leaving."
                        isAdmin -> "You’re the only member left. Leaving will close this circle."
                        else -> "You’ll stop sharing your location with this circle and return to Create or Join."
                    }
                )
            },
            confirmButton = {
                if (mustTransfer) {
                    TextButton(onClick = { showLeaveDialog = false }) {
                        Text("Got it", fontWeight = FontWeight.Bold)
                    }
                } else {
                    TextButton(
                        onClick = {
                            showLeaveDialog = false
                            m.leaveCircle(onLeft = onClose)
                        },
                    ) {
                        Text(
                            if (isAdmin) "Close & leave" else "Leave",
                            color = colors.error,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            },
            dismissButton = {
                if (!mustTransfer) {
                    TextButton(onClick = { showLeaveDialog = false }) {
                        Text("Cancel")
                    }
                }
            },
        )
    }
}

@Composable
private fun MemberManageRow(
    person: Person,
    displayName: String,
    isOwner: Boolean,
    bubbleActive: Boolean,
    bubbleBlocked: Boolean,
    clickable: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (clickable) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(person, if (person.id == "self") WithFamTheme.colors.selfAccent else Coral, 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isOwner) RolePill("Admin", Coral)
                if (bubbleActive) RolePill("Bubble on", Coral)
                else if (bubbleBlocked) RolePill("Bubble off", colors.onSurfaceVariant)
            }
            person.phone?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RolePill(label: String, tint: Color) {
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = if (WithFamTheme.isDark) 0.22f else 0.12f),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = tint,
            maxLines = 1,
        )
    }
}

private fun formatRemainingBubble(until: Instant?, nowMs: Long): String {
    if (until == null) return "Active"
    val mins = ((until.toEpochMilli() - nowMs) / 60_000L).coerceAtLeast(1L)
    return if (mins >= 60L) {
        val h = mins / 60L
        val m = mins % 60L
        if (m == 0L) "$h h left" else "${h} h ${m} min left"
    } else {
        "$mins min left"
    }
}
