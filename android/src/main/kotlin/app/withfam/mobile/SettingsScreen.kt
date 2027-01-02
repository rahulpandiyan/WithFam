package app.withfam.mobile

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*

internal enum class PreferencePage(val title: String) {
    Home("Settings"), Account("Edit profile"),
    Rides("Crash detection"), Permissions("App permissions"), Contacts("Emergency contacts"),
    Legal("Legal & privacy")
}

private const val WITHFAM_WEB_BASE = "https://withfam-ec54d.web.app"

private fun openWithFamUrl(context: android.content.Context, path: String) {
    runCatching {
        val url = if (path.startsWith("http")) path else "$WITHFAM_WEB_BASE$path"
        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    }
}

@Composable
internal fun SettingsButton(open: () -> Unit, floating: Boolean = false) {
    Surface(onClick=open,shape=CircleShape,color=WithFamTheme.colors.glassSurface,
        shadowElevation=if(floating) 3.dp else 1.dp) {
        Icon(Iconsax.Outline.Setting2,"Settings",Modifier.padding(12.dp).size(24.dp))
    }
}

@Composable
internal fun FamSettingSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(checked, onCheckedChange, colors = SwitchDefaults.colors(
        checkedTrackColor = Coral, checkedThumbColor = Ink, checkedBorderColor = Coral,
        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
        uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    ))
}

@Composable
private fun PreferenceIcon(icon: ImageVector, tint: Color = WithFamTheme.colors.placeAccent) {
    FamMedallion(Modifier.size(36.dp)) { Icon(icon, null, Modifier.size(21.dp), tint = tint) }
}

@Composable
private fun PreferenceHeading(title: String) {
    Text(title, Modifier.padding(start = 4.dp, top = 22.dp, bottom = 9.dp),
        color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun PreferenceRow(icon: ImageVector, label: String, summary: String = "", enabled: Boolean = true, actionLabel: String? = null, action: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val signOut = icon == Iconsax.Outline.Logout
    val tint = if (signOut) c.error else WithFamTheme.colors.placeAccent
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = action).heightIn(min = 56.dp)
        .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PreferenceIcon(icon, tint)
        Column(Modifier.weight(1f)) {
            Text(words(label), style = MaterialTheme.typography.titleSmall, color = if (signOut) tint else c.onSurface)
            if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        if (actionLabel != null) Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = c.secondary)
    }
}

@Composable
private fun PreferenceGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    PreferenceHeading(title)
    Surface(shape = MaterialTheme.shapes.large, color = WithFamTheme.colors.cardSurface) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun PreferenceDivider() {
    HorizontalDivider(Modifier.padding(start = 62.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SettingsScreen(
    m: FamilyModel,
    initial: PreferencePage,
    onPlaces: () -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeChange: (ThemeMode) -> Unit = {},
    close: () -> Unit,
) {
    var page by rememberSaveable(initial) { mutableStateOf(initial) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var confirmSafetyReset by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteAccount by rememberSaveable { mutableStateOf(false) }
    var accountParent by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    var seniorMode by remember { mutableStateOf(DailyCheckInStore.load(context).seniorMode) }
    var remoteRingerOn by remember { mutableStateOf(RemoteRingerStore.isEnabled(context)) }
    val colors = MaterialTheme.colorScheme
    val family = m.family
    fun back() {
        if(accountParent) { accountParent=false; page=PreferencePage.Account }
        else if (page == initial) close() else page = initial
    }
    if (page == PreferencePage.Permissions) {
        PermissionSetup(done = ::back)
        return
    }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize(), color = if (WithFamTheme.isDark) colors.surface else Color(0xFFFFF7F4), contentColor = colors.onSurface) {
        Column(Modifier.fillMaxSize().imePadding()) {
            FamPageBar(words(page.title), ::back,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                close = page == PreferencePage.Home) {
                if (page == PreferencePage.Home) Signature(Modifier.width(96.dp), WithFamTheme.isDark)
            }
            Column(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .verticalScroll(key(page) { rememberScrollState() }).navigationBarsPadding().padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(if(page==PreferencePage.Home || page==PreferencePage.Legal) 0.dp else 14.dp)) {
                m.error?.let { AppleSnackbar(text = it, isError = true, onDismiss = m::clearError) }
                m.notice?.let { msg ->
                    LaunchedEffect(msg) {
                        kotlinx.coroutines.delay(3200L)
                        m.clearNotice()
                    }
                    AppleSnackbar(text = msg, isError = false, onDismiss = m::clearNotice)
                }
                when (page) {
                    PreferencePage.Home -> {
                        Surface(onClick = { page = PreferencePage.Account }, color = Coral,
                            contentColor = Ink, shape = RoundedCornerShape(26.dp)) {
                            Row(Modifier.fillMaxWidth()
                                .background(Brush.horizontalGradient(listOf(Coral, Color(0xFFFF9180))))
                                .drawBehind {
                                    val center = Offset(size.width, size.height * 1.15f)
                                    for (radius in listOf(58.dp, 84.dp, 110.dp)) {
                                        drawCircle(PeachAccent.copy(alpha = .52f), radius.toPx(), center,
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                                    }
                                }.padding(18.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(Person("self", m.name.orEmpty(), photo = family?.photo), Ink, 62.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(m.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
                                    Text(words("Edit personal details"), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        PreferenceGroup(words("Your circle")) {
                            PreferenceRow(Iconsax.Outline.Map, "Saved places", action = onPlaces)
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Car, "Crash detection") { page = PreferencePage.Rides }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Call, "Emergency contacts") { page = PreferencePage.Contacts }
                        }
                        PreferenceGroup(words("Privacy & safety")) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PreferenceIcon(Iconsax.Outline.LocationSlash)
                                Column(Modifier.weight(1f)) {
                                    Text(words("Places only (no live pin)"), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        words("Send saved-place arrivals only without live coordinates."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                FamSettingSwitch(
                                    checked = m.statusOnlyMode,
                                    onCheckedChange = { m.updateStatusOnlyMode(it) },
                                )
                            }
                            PreferenceDivider()
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PreferenceIcon(Iconsax.Outline.Sun1)
                                Column(Modifier.weight(1f)) {
                                    Text(words("Daily check-in"), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        words("Show the daily I’m OK check-in card on Safety."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                FamSettingSwitch(
                                    checked = seniorMode,
                                    onCheckedChange = {
                                        seniorMode = it
                                        DailyCheckInStore.setSeniorMode(context, it)
                                    },
                                )
                            }
                            PreferenceDivider()
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PreferenceIcon(Iconsax.Outline.VolumeHigh)
                                Column(Modifier.weight(1f)) {
                                    Text("Allow circle to ring my phone", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Lets family find a misplaced phone (auto-stops in 30 s).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                FamSettingSwitch(
                                    checked = remoteRingerOn,
                                    onCheckedChange = {
                                        remoteRingerOn = it
                                        RemoteRingerStore.setEnabled(context, it)
                                    },
                                )
                            }
                            PreferenceDivider()
                            PreferenceRow(
                                Iconsax.Outline.ShieldCross,
                                "Safety reset",
                                "Stop sharing, revoke access, turn on Places only",
                            ) { confirmSafetyReset = true }
                        }
                        PreferenceGroup(words("Preferences")) {
                            TravelPreferences()
                        }
                        PreferenceGroup(words("This phone")) {
                            PreferenceRow(Iconsax.Outline.Notification, "Notifications") {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
                                else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName)))
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Gps, "App permissions", "Location, activity and battery") {
                                page = PreferencePage.Permissions
                            }
                        }
                        PreferenceGroup("About & legal") {
                            PreferenceRow(
                                Iconsax.Outline.DocumentText,
                                "Legal & privacy",
                                "Privacy, terms, permissions & credits",
                            ) { page = PreferencePage.Legal }
                        }
                        PreferenceHeading(words("Appearance"))
                        CircleTabs(ThemeMode.entries.map { it.label }, ThemeMode.entries.indexOf(themeMode), branded = true) {
                            onThemeChange(ThemeMode.entries[it])
                        }
                        Spacer(Modifier.height(18.dp))
                        PreferenceRow(Iconsax.Outline.Logout, "Sign out") { confirm = true }
                        Text("WithFam " + BuildConfig.VERSION_NAME,Modifier.padding(vertical=20.dp),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    }
                    PreferencePage.Account -> {
                        ProfileIdentity(m, family)
                        Surface(shape = RoundedCornerShape(24.dp), color = WithFamTheme.colors.cardSurface) {
                            Column(Modifier.fillMaxWidth()) {
                                CheckInApi.auth.currentUser?.email?.takeIf { it.isNotBlank() }?.let { email ->
                                    Row(Modifier.fillMaxWidth().padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        PreferenceIcon(Iconsax.Outline.Sms)
                                        Column(Modifier.weight(1f)) {
                                            Text("Sign-in email", style = MaterialTheme.typography.labelMedium,
                                                color = colors.onSurfaceVariant)
                                            Text(email, style = MaterialTheme.typography.titleSmall)
                                        }
                                    }
                                    if (family?.id != null) PreferenceDivider()
                                }
                                if (family?.id != null) CircleNumber(m, family.myPhone.orEmpty())
                            }
                        }
                        if (family?.id != null) Text("Your circle can call your number even when location sharing is off.",
                            Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                        FamTitle("Account", Modifier.padding(top = 10.dp), compact = true)
                        Surface(shape = RoundedCornerShape(24.dp), color = WithFamTheme.colors.cardSurface) {
                            Column {
                                PreferenceRow(Iconsax.Outline.DocumentText, "Export my data",
                                    "Includes saved places and medical details", enabled = !m.busy) {
                                    val user = CheckInApi.auth.currentUser
                                    val med = MedicalIdStore.load(context)
                                    val veh = VehicleSafetyStore.load(context)
                                    val daily = DailyCheckInStore.load(context)
                                    val circles = MultiCircleStore.load(context)
                                    val json = org.json.JSONObject().apply {
                                        put("exportedAt", java.time.Instant.now().toString())
                                        put("appVersion", BuildConfig.VERSION_NAME)
                                        put("name", m.name.orEmpty())
                                        put("email", user?.email.orEmpty())
                                        put("phone", family?.myPhone.orEmpty())
                                        put("activeCircle", family?.name.orEmpty())
                                        put("statusOnlyMode", m.statusOnlyMode)
                                        put("autoBubbleZoneIds", org.json.JSONArray(m.autoBubbleZoneIds.toList()))
                                        put("savedPlaces", org.json.JSONArray(m.places.map {
                                            org.json.JSONObject().put("label", it.label).put("lat", it.lat).put("lon", it.lon)
                                        }))
                                        put("savedCircles", org.json.JSONArray(circles.map {
                                            org.json.JSONObject().put("name", it.name).put("isAdmin", it.isAdmin)
                                        }))
                                        put("dailyCheckInSeniorMode", daily.seniorMode)
                                        put("lastDailyCheckInDate", daily.lastDateIso.orEmpty())
                                        if (veh != null) put("vehicleCard", org.json.JSONObject().put("plate", veh.plate).put("note", veh.note))
                                        if (!med.isEmpty) put("medicalId", org.json.JSONObject()
                                            .put("bloodGroup", med.bloodGroup)
                                            .put("allergies", med.allergies)
                                            .put("medications", med.medications)
                                            .put("hospital", med.hospital)
                                            .put("note", med.note))
                                        put("note", "Sensitive secrets (PIN hashes, encryption keys, auth tokens) are intentionally excluded.")
                                    }.toString(2)
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "WithFam Data Export")
                                        putExtra(Intent.EXTRA_TEXT, json)
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(share, "Export my data")) }
                                }
                                PreferenceDivider()
                                PreferenceRow(Iconsax.Outline.Logout, "Sign out", enabled = !m.busy) { confirm = true }
                            }
                        }
                        TextButton(onClick = { confirmDeleteAccount = true }, enabled = !m.busy,
                            modifier = Modifier.fillMaxWidth()) {
                            Text("Delete account and data", color = colors.error)
                        }
                    }
                    PreferencePage.Permissions -> Unit
                    PreferencePage.Contacts -> EmergencyContacts(m.family?.people.orEmpty())
                    PreferencePage.Rides -> {
                        val prefs=remember(m.currentUid){ EncryptedCheckInQueueStore(context.applicationContext).preferences }
                        AutoRideSettings(family,prefs)
                    }
                    PreferencePage.Legal -> {
                        PreferenceGroup("Policies") {
                            PreferenceRow(Iconsax.Outline.DocumentText, "Privacy policy", "What we collect, use & protect") {
                                openWithFamUrl(context, "/privacy")
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.DocumentText, "Terms of use", "Eligibility, rules & limits") {
                                openWithFamUrl(context, "/terms")
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Gps, "App permissions", "Why each permission is needed") {
                                openWithFamUrl(context, "/permissions")
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.ShieldCross, "DPDP rights & grievances", "India privacy rights & contact") {
                                openWithFamUrl(context, "/grievance")
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Trash, "Delete account guide", "Export data or erase your account") {
                                openWithFamUrl(context, "/delete-account")
                            }
                        }
                        PreferenceGroup("Open source") {
                            PreferenceRow(Iconsax.Outline.Link, "Credits & licenses", "Maps, icons, fonts & libraries") {
                                openWithFamUrl(context, "/credits")
                            }
                        }
                        PreferenceGroup("Support") {
                            PreferenceRow(Iconsax.Outline.Danger, "Safety guide", "112, SOS & sharing controls") {
                                openWithFamUrl(context, "/safety")
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Message, "Contact us", "support@withfam.in") {
                                openWithFamUrl(context, "/contact")
                            }
                        }
                    }
                }
            }
        }
        if (confirmDeleteAccount) {
            FamDialog(
                onDismissRequest = { confirmDeleteAccount = false },
                title = { Text("Delete account permanently?") },
                text = {
                    Text(
                        "This stops all sharing, removes your profile & local encrypted data (Medical ID, Ride card, PINs, cache), and permanently deletes your sign-in account. This cannot be undone.\n\nIf you are the admin of a multi-member circle, transfer admin first in Manage circle.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmDeleteAccount = false
                            m.deleteAccount()
                        },
                        enabled = !m.busy,
                    ) { Text("Delete permanently", color = colors.error) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteAccount = false }) { Text("Cancel") }
                },
            )
        }
        if (confirmSafetyReset) {
            FamDialog(
                onDismissRequest = { confirmSafetyReset = false },
                title = { Text(words("Safety reset")) },
                text = {
                    Text(
                        "Stops live sharing from this phone, revokes all outgoing location access, clears your Ride card & check-in timer, and turns on Places only.\n\nYour circle and saved places remain intact.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmSafetyReset = false
                        m.safetyReset(alsoSignOut = true)
                    }) { Text("Reset & sign out", color = colors.error) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        confirmSafetyReset = false
                        m.safetyReset(alsoSignOut = false)
                    }) { Text("Pause & revoke") }
                },
            )
        }
        if(confirm) {
            FamDialog(
                onDismissRequest = { confirm = false },
                icon = { Signature(Modifier.width(112.dp).height(38.dp), WithFamTheme.isDark) },
                containerColor = WithFamTheme.colors.cardSurface,
                title = { FamTitle(words("Sign out?")) },
                text = { Text(words("Signing out stops location sharing from this phone. Your circle and saved places will stay in your account.")) },
                confirmButton = {
                    TextButton({ confirm = false; m.signOut() }, enabled = !m.busy) {
                        Text(words("Sign out"), color = colors.error)
                    }
                },
                dismissButton = {
                    TextButton({ confirm = false }) {
                        Text(words("Cancel"), color = colors.onSurface)
                    }
                },
            )
        }
    }
}

@Composable
private fun ProfileIdentity(m: FamilyModel, family: Family?) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(m::changePhoto) }
    var removing by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val hasPhoto = family?.photo != null
    val action = if (hasPhoto) "Change photo" else "Add photo"
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(104.dp).background(Brush.linearGradient(listOf(Coral, PeachAccent)), CircleShape),
                contentAlignment = Alignment.Center) {
                Avatar(Person("self", m.name.orEmpty(), photo = family?.photo), Ink, 96.dp)
            }
            if (family != null) IconButton(onClick = { picker.launch("image/*") }, enabled = !m.busy,
                modifier = Modifier.align(Alignment.BottomEnd).size(48.dp)) {
                Surface(shape = CircleShape, color = Coral, border = BorderStroke(2.dp, colors.surface)) {
                    Icon(Iconsax.Outline.Edit2, action, Modifier.padding(9.dp).size(18.dp), tint = Ink)
                }
            }
        }
        FamTitle(m.name.orEmpty())
        if (family != null) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { picker.launch("image/*") }, enabled = !m.busy) {
                    Text(action, color = colors.secondary)
                }
                if (hasPhoto) TextButton(onClick = { removing = true }, enabled = !m.busy) {
                    Text("Remove photo", color = colors.error)
                }
            }
        }
    }
    if (removing) FamDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove profile photo?") },
        text = { Text("Your circle will see your initial instead.") },
        confirmButton = { TextButton(onClick = { removing = false; m.changePhoto(null) }, enabled = !m.busy) {
            Text("Remove", color = colors.error)
        } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text(words("Cancel")) } },
    )
}

@Composable
private fun CircleNumber(m: FamilyModel, current:String) {
    var editing by rememberSaveable(current) { mutableStateOf(false) }
    var value by rememberSaveable(current) { mutableStateOf(current) }
    if (!editing) {
        PreferenceRow(Iconsax.Outline.Call,"Mobile number",current.ifBlank { "Add a number for family calls" },
            actionLabel = if (current.isBlank()) "Add" else "Edit") {
            value=current
            editing=true
        }
        return
    }
    val valid = profilePhone(value)
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FamField(value,{value=it.take(20)},label={Text(words("Mobile number"))},
            keyboardOptions=KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Phone),
            supportingText={Text("Include the country code, such as +91. Clear the field to remove your number.")},
            isError=value.isNotBlank() && valid==null)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            ClayOutlineButton(
                label = words("Cancel"),
                enabled = !m.busy,
                modifier = Modifier.weight(1f),
                height = 46.dp,
                onClick = { editing = false },
            )
            ClayButton(
                label = if (value.isBlank()) "Remove" else "Save",
                modifier = Modifier.weight(1f),
                height = 46.dp,
                enabled = !m.busy && (valid ?: "") != current && (valid != null || value.isBlank()),
                onClick = { m.changeNumber(value) },
            )
        }
    }
}

@Composable
internal fun FamField(
    value:String, onValueChange:(String)->Unit, modifier:Modifier=Modifier.fillMaxWidth(),
    label:@Composable ()->Unit, singleLine:Boolean=true, isError:Boolean=false, maxLines:Int=Int.MAX_VALUE,
    keyboardOptions:KeyboardOptions=KeyboardOptions.Default,
    keyboardActions:androidx.compose.foundation.text.KeyboardActions=androidx.compose.foundation.text.KeyboardActions.Default,
    visualTransformation:VisualTransformation=VisualTransformation.None,
    trailingIcon:(@Composable ()->Unit)?=null, supportingText:(@Composable ()->Unit)?=null
) {
    val c=MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        ProvideTextStyle(MaterialTheme.typography.titleSmall, label)
        TextField(value,onValueChange,Modifier.fillMaxWidth().border(
            if (focused) 1.5.dp else 1.dp,
            when { isError -> c.error; focused -> WithFamTheme.colors.placeAccent; else -> c.outline.copy(alpha=.52f) }, shape),
            interactionSource=interaction,singleLine=singleLine,maxLines=if(singleLine) 1 else maxLines,isError=isError,
            shape=shape,textStyle=MaterialTheme.typography.bodyLarge,
            keyboardOptions=keyboardOptions,keyboardActions=keyboardActions,visualTransformation=visualTransformation,trailingIcon=trailingIcon,
            colors=TextFieldDefaults.colors(
                focusedContainerColor=WithFamTheme.colors.cardSurface,unfocusedContainerColor=c.surfaceContainerLow,
                focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,
                errorIndicatorColor=Color.Transparent,errorContainerColor=c.errorContainer,cursorColor=c.secondary))
        if(supportingText!=null) CompositionLocalProvider(LocalContentColor provides if(isError) c.error else c.onSurfaceVariant) {
            ProvideTextStyle(MaterialTheme.typography.bodySmall,supportingText)
        }
    }
}

@Composable
internal fun actionDepth() = ButtonDefaults.buttonElevation(defaultElevation=3.dp,pressedElevation=0.dp,
    focusedElevation=3.dp,hoveredElevation=4.dp,disabledElevation=0.dp)
