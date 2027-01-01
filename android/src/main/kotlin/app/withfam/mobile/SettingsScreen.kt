package app.withfam.mobile

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*

internal enum class PreferencePage(val title: String) {
    Home("Settings"), Account("Personal details"),
    Rides("Crash detection"), Background("Background sharing"), Permissions("App permissions"), Contacts("Emergency contacts")
}

@Composable
internal fun SettingsButton(open: () -> Unit, floating: Boolean = false) {
    Surface(onClick=open,shape=CircleShape,color=WithFamTheme.colors.glassSurface,
        shadowElevation=if(floating) 3.dp else 1.dp) {
        Icon(Iconsax.Outline.Setting2,"Settings",Modifier.padding(12.dp).size(24.dp))
    }
}

@Composable
private fun PreferenceRow(icon: ImageVector, label: String, summary: String = "", action: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val signOut = icon == Iconsax.Outline.Logout
    val tint = if (signOut) c.error else WithFamTheme.colors.placeAccent
    Row(Modifier.fillMaxWidth().clickable(onClick = action).heightIn(min = 56.dp)
        .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(23.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(words(label), style = MaterialTheme.typography.titleSmall, color = if (signOut) tint else c.onSurface)
            if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun PreferenceGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 4.dp, top = 22.dp, bottom = 9.dp),
        style = MaterialTheme.typography.titleMedium)
    Surface(shape = MaterialTheme.shapes.large, color = WithFamTheme.colors.cardSurface) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun PreferenceDivider() {
    HorizontalDivider(Modifier.padding(start = 49.dp), color = MaterialTheme.colorScheme.outlineVariant)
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
    var reviewSharing by rememberSaveable { mutableStateOf(false) }
    if (reviewSharing || page==PreferencePage.Permissions) {
        PermissionSetup(sharing=reviewSharing) {
            if (reviewSharing) reviewSharing=false else back()
        }
        return
    }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize(), color = colors.surface, contentColor = colors.onSurface) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(::back) { Icon(Iconsax.Outline.Add,"Back",Modifier.size(30.dp).rotate(45f),tint=colors.onSurface) }
                Text(words(page.title),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,color=colors.onSurface)
                if(page==PreferencePage.Home) Signature(Modifier.width(96.dp),WithFamTheme.isDark)
            }
            Column(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .verticalScroll(key(page) { rememberScrollState() }).navigationBarsPadding().padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(if(page==PreferencePage.Home) 0.dp else 14.dp)) {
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
                        Row(Modifier.fillMaxWidth().clickable { page=PreferencePage.Account }.padding(bottom=0.dp,top=4.dp),
                            horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Avatar(Person("self",m.name.orEmpty(),photo=family?.photo),Ink,62.dp)
                            Column(Modifier.weight(1f)) {
                                Text(m.name.orEmpty(),style=MaterialTheme.typography.titleMedium)
                                Text(words("Edit personal details"),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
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
                                Icon(Iconsax.Outline.LocationSlash, null, Modifier.size(23.dp), tint = WithFamTheme.colors.placeAccent)
                                Column(Modifier.weight(1f)) {
                                    Text(words("Places only (no live pin)"), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        words("Send saved-place arrivals only without live coordinates."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                Switch(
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
                                Icon(Iconsax.Outline.Sun1, null, Modifier.size(23.dp), tint = WithFamTheme.colors.placeAccent)
                                Column(Modifier.weight(1f)) {
                                    Text(words("Senior daily check-in"), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        words("Show a larger daily I’m OK button on Safety."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                Switch(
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
                                Icon(Iconsax.Outline.VolumeHigh, null, Modifier.size(23.dp), tint = WithFamTheme.colors.placeAccent)
                                Column(Modifier.weight(1f)) {
                                    Text("Allow circle to ring my phone", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Lets family find a misplaced phone (auto-stops in 30 s).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                Switch(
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
                            PreferenceDivider()
                            PreferenceRow(
                                Iconsax.Outline.DocumentText,
                                "Privacy policy",
                                "AES-256-GCM · No backups · Zero ads",
                            ) {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://withfam-ec54d.web.app/privacy/"))
                                    )
                                }
                            }
                        }
                        TravelPreferences()
                        PreferenceGroup(words("This phone")) {
                            PreferenceRow(Iconsax.Outline.Notification, "Notifications") {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
                                else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName)))
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.ShieldTick, "Background sharing", "Keep updates working when the screen is off") {
                                page = PreferencePage.Background
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Gps, "App permissions", "Location, activity and battery") {
                                page = PreferencePage.Permissions
                            }
                        }
                        Text(words("Appearance"), Modifier.padding(start = 4.dp, top = 22.dp, bottom = 9.dp),
                            style = MaterialTheme.typography.titleMedium)
                        CircleTabs(ThemeMode.entries.map { it.label }, ThemeMode.entries.indexOf(themeMode)) {
                            onThemeChange(ThemeMode.entries[it])
                        }
                        Spacer(Modifier.height(18.dp))
                        PreferenceRow(Iconsax.Outline.Logout, "Sign out") { confirm = true }
                        Text("WithFam " + BuildConfig.VERSION_NAME,Modifier.padding(vertical=20.dp),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    }
                    PreferencePage.Account -> {
                        Text(m.name.orEmpty(),style=MaterialTheme.typography.headlineMedium)
                        if (family != null) PhotoSettings(m,family)
                        HorizontalDivider()
                        Text("Sign-in email",style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                        CheckInApi.auth.currentUser?.email?.let { Text(it,style=MaterialTheme.typography.bodyMedium) }
                        if(family?.id!=null) {
                            Text("Family calls",style=MaterialTheme.typography.titleMedium)
                            Text("Your circle can call this number even when location sharing is off.",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            CircleNumber(m,family.myPhone.orEmpty())
                        }
                        HorizontalDivider()
                        Text(words("Sign out"),style=MaterialTheme.typography.titleMedium)
                        ClayOutlineButton(
                            label = if (m.busy) "Signing out…" else "Sign out",
                            enabled = !m.busy,
                            modifier = Modifier.fillMaxWidth(),
                            height = 48.dp,
                            contentColor = colors.error,
                            borderColor = colors.error.copy(alpha = 0.45f),
                            lipColorOverride = colors.error.copy(alpha = 0.25f),
                            leadingIcon = { Icon(Iconsax.Outline.Logout, null, Modifier.size(20.dp), tint = colors.error) },
                            onClick = { confirm = true },
                        )
                        Spacer(Modifier.height(6.dp))
                        ClayOutlineButton(
                            label = "Export my data (JSON)",
                            enabled = !m.busy,
                            modifier = Modifier.fillMaxWidth(),
                            height = 46.dp,
                            onClick = {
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
                            },
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = { confirmDeleteAccount = true },
                            enabled = !m.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Delete account & data", color = colors.error)
                        }
                    }
                    PreferencePage.Background -> BackgroundSharing { page = PreferencePage.Permissions }
                    PreferencePage.Permissions -> Unit
                    PreferencePage.Contacts -> EmergencyContacts(m.family?.people.orEmpty())
                    PreferencePage.Rides -> {
                        val prefs=remember(m.currentUid){ EncryptedCheckInQueueStore(context.applicationContext).preferences }
                        AutoRideSettings(family,prefs)
                    }
                }
            }
        }
        if (confirmDeleteAccount) {
            AlertDialog(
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
            AlertDialog(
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
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(words("Sign out?")) },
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
private fun CircleNumber(m: FamilyModel, current:String) {
    var editing by rememberSaveable(current) { mutableStateOf(false) }
    var value by rememberSaveable(current) { mutableStateOf(current) }
    if (!editing) {
        PreferenceRow(Iconsax.Outline.Call,"Mobile number",current.ifBlank { "Add a number for family calls" }) {
            value=current
            editing=true
        }
        return
    }
    val valid = profilePhone(value)
    FamField(value,{value=it.take(20)},label={Text(words("Mobile number"))},
        keyboardOptions=KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Phone),
        supportingText={Text("Include your country code. Your circle can call this number. Clear it to remove it.")},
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
    val shape = MaterialTheme.shapes.medium
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        ProvideTextStyle(MaterialTheme.typography.titleSmall, label)
        TextField(value,onValueChange,Modifier.fillMaxWidth().border(
            if (focused) 1.5.dp else 1.dp,
            when { isError -> c.error; focused -> WithFamTheme.colors.placeAccent; else -> c.outlineVariant }, shape),
            interactionSource=interaction,singleLine=singleLine,maxLines=if(singleLine) 1 else maxLines,isError=isError,
            shape=shape,textStyle=MaterialTheme.typography.bodyMedium,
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

@Composable
private fun BackgroundSharing(review: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var missing by remember { mutableStateOf(missingAccessSteps(context)) }
    fun restricted() = android.os.Build.VERSION.SDK_INT >= 28 &&
        context.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
    var limited by remember { mutableStateOf(restricted()) }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                missing = missingAccessSteps(context)
                limited = restricted()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val brand = android.os.Build.BRAND.lowercase()
    val vendor = android.os.Build.MANUFACTURER.lowercase()
    val redmi = vendor == "xiaomi" || brand in setOf("xiaomi", "redmi", "poco")
    val vivo = vendor == "vivo" || brand in setOf("vivo", "iqoo")
    fun open(vararg intents: Intent) {
        for (intent in intents.toList() + Intent(Settings.ACTION_SETTINGS)) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        android.widget.Toast.makeText(context, "Open Settings on your phone", android.widget.Toast.LENGTH_SHORT).show()
    }
    Text(if (LiveLocationService.active.isEmpty()) "Live sharing is off" else "Live sharing is on",
        style = MaterialTheme.typography.titleLarge)
    Text("WithFam needs location access even when your screen is off. Allow physical activity so it can notice when you start a drive.")
    if (missing.isNotEmpty()) {
        Text(missing.joinToString("\n") { step -> when (step) {
            AccessStep.Location -> "Turn on precise location."
            AccessStep.Background -> "Allow location all the time."
            AccessStep.Motion -> "Allow physical activity for automatic drive detection."
            AccessStep.Alerts -> "Allow notifications for family alerts."
            AccessStep.Battery -> "Allow background battery use. This can use more power."
        } })
        Button(onClick = review) { Text("Review permissions") }
    }
    if (limited) Text("Android is restricting WithFam in the background.", color = MaterialTheme.colorScheme.error)
    Text("On this phone", style = MaterialTheme.typography.titleMedium)
    Text(when {
        redmi -> "In Apps, open Permissions, then Background autostart. Allow WithFam. In WithFam app info, choose Battery saver and select No restrictions."
        vivo -> "In iManager or Settings, find Autostart and allow WithFam. In Battery, open Background power consumption management and allow WithFam to run in the background."
        else -> "In WithFam app info, open Battery and allow background use. If your phone has a Sleeping apps list, remove WithFam from it."
    })
    if (redmi || vivo) {
        OutlinedButton(onClick = {
            if (redmi) open(Intent().setClassName("com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            else open(Intent().setClassName("com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                Intent().setClassName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"))
        }) { Text("Find autostart settings") }
    }
    OutlinedButton(onClick = {
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName)))
    }) { Text("Open WithFam app info") }
    Text("If you force stop WithFam, open it again to resume sharing. Menu names vary by phone.",
        style = MaterialTheme.typography.bodySmall)
}
