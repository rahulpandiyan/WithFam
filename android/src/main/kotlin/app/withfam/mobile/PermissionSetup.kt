package app.withfam.mobile

import android.Manifest.permission.*
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*

internal fun Context.sharingReady() = checkSelfPermission(ACCESS_FINE_LOCATION)==0 &&
    getSystemService(NotificationManager::class.java).areNotificationsEnabled()

internal fun missingAccessSteps(context: Context): List<AccessStep> {
    val sdk = Build.VERSION.SDK_INT
    val deviceOn = isDeviceLocationEnabled(context)
    val precise = context.checkSelfPermission(ACCESS_FINE_LOCATION) == 0
    val notifications = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    val motion = sdk < 29 || context.checkSelfPermission(ACTIVITY_RECOGNITION) == 0
    val battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    return setupSteps(sdk).filter { step ->
        when (step) {
            AccessStep.Location -> !deviceOn || !precise
            AccessStep.Background -> !precise || !backgroundAllowed(context)
            AccessStep.Alerts -> !notifications
            AccessStep.Motion -> !motion
            AccessStep.Battery -> !battery
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SequentialPermissionSheet(
    step: AccessStep,
    onDoneStep: () -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val sdk = Build.VERSION.SDK_INT
    val deviceOn = isDeviceLocationEnabled(context)
    val precise = context.checkSelfPermission(ACCESS_FINE_LOCATION) == 0
    val approximate = context.checkSelfPermission(ACCESS_COARSE_LOCATION) == 0
    val permission = when (step) {
        AccessStep.Location -> ACCESS_FINE_LOCATION
        AccessStep.Background -> ACCESS_BACKGROUND_LOCATION
        AccessStep.Alerts -> if (sdk >= 33) POST_NOTIFICATIONS else null
        AccessStep.Motion -> ACTIVITY_RECOGNITION
        AccessStep.Battery -> null
    }
    var triedPrompt by remember(step) { mutableStateOf(false) }
    val batteryExempt = context.getSystemService(PowerManager::class.java)
        .isIgnoringBatteryOptimizations(context.packageName)
    val requestable = permission != null && context.checkSelfPermission(permission) != 0 && !triedPrompt
    val route = destination(step, deviceOn, requestable, batteryExempt = batteryExempt)
    val (title, why) = when (step) {
        AccessStep.Location -> "Precise location" to when {
            !deviceOn -> "Location is off on your phone. Turn it on to see your pin."
            approximate && !precise -> "Choose precise location for sharing and arrival alerts."
            else -> "See yourself on the map and how far away your family is."
        }
        AccessStep.Background -> "Background location" to
            "Choose Allow all the time to keep sharing when the app is closed."
        AccessStep.Alerts -> "Notifications" to "Get SOS, arrival and low battery alerts from your circle."
        AccessStep.Motion -> "Physical activity" to "Recognize trips and save battery when you’re still."
        AccessStep.Battery -> "Battery settings" to "Allow background use so updates don’t pause or arrive late."
    }

    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            android.widget.Toast.makeText(context, "Unable to open this setting on your phone.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
    fun manageBattery() {
        val details = Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL",
            Uri.parse("package:" + context.packageName)).setPackage("com.android.settings")
        runCatching { context.startActivity(details) }.onFailure {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = permission != null && (result[permission] == true || context.checkSelfPermission(permission) == 0)
        if (granted) onDoneStep() else triedPrompt = true
    }
    val batteryResult = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onDoneStep()
    }

    ModalBottomSheet(
        dragHandle = { FamSheetHandle() },
        onDismissRequest = onSkip,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Image(
                painterResource(step.art()),
                null,
                Modifier
                    .fillMaxWidth()
                    .height(174.dp)
                    .background(androidx.compose.ui.graphics.Color(0xFFFFF2EC), MaterialTheme.shapes.large)
                    .padding(12.dp),
            )
            Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = colors.onSurface)
            Text(
                route.instructions(step, why),
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurfaceVariant,
            )
            Primary(
                if (triedPrompt && permission != null && context.checkSelfPermission(permission) != 0) "Open settings"
                else route.label(),
                true,
            ) {
                if (triedPrompt && permission != null && context.checkSelfPermission(permission) != 0) {
                    when (step) {
                        AccessStep.Background, AccessStep.Location -> open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        AccessStep.Alerts -> open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        else -> open(appDetails())
                    }
                    return@Primary
                }
                when (route) {
                    AccessDestination.DeviceLocation, AccessDestination.LocationAccess ->
                        open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    AccessDestination.Request -> {
                        val needed = requireNotNull(permission)
                        launcher.launch(
                            if (needed == ACCESS_FINE_LOCATION) arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
                            else arrayOf(needed)
                        )
                    }
                    AccessDestination.Notifications ->
                        open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    AccessDestination.BatteryRequest -> {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.fromParts("package", context.packageName, null))
                        try {
                            batteryResult.launch(intent)
                        } catch (_: android.content.ActivityNotFoundException) {
                            manageBattery()
                        } catch (_: SecurityException) {
                            manageBattery()
                        }
                    }
                    AccessDestination.Battery -> manageBattery()
                    AccessDestination.AppGuide -> open(appDetails())
                }
            }
            TextButton(onClick = onSkip, Modifier.fillMaxWidth()) {
                Text("Not now", color = colors.onSurface)
            }
        }
    }
}

internal enum class AccessStep { Location, Background, Alerts, Motion, Battery }

internal fun setupSteps(api:Int) = buildList {
    add(AccessStep.Location)
    if(api>=29) add(AccessStep.Background)
    add(AccessStep.Alerts)
    if(api>=29) add(AccessStep.Motion)
    add(AccessStep.Battery)
}

internal enum class AccessDestination { DeviceLocation, LocationAccess, Request, Notifications, BatteryRequest, Battery, AppGuide }

internal fun destination(step:AccessStep, deviceOn:Boolean, requestable:Boolean, batteryExempt:Boolean=false):AccessDestination = when {
    step==AccessStep.Battery -> if (batteryExempt) AccessDestination.Battery else AccessDestination.BatteryRequest
    step in listOf(AccessStep.Location,AccessStep.Background) && !deviceOn -> AccessDestination.DeviceLocation
    requestable -> AccessDestination.Request
    step==AccessStep.Location || step==AccessStep.Background -> AccessDestination.LocationAccess
    step==AccessStep.Alerts -> AccessDestination.Notifications
    else -> AccessDestination.AppGuide
}

private fun AccessStep.art() = when(this) {
    AccessStep.Location -> R.drawable.wf_access_location
    AccessStep.Background -> R.drawable.wf_access_background
    AccessStep.Alerts -> R.drawable.wf_access_alerts
    AccessStep.Motion -> R.drawable.wf_access_motion
    AccessStep.Battery -> R.drawable.wf_access_battery
}

private fun AccessDestination.label()=when(this) {
    AccessDestination.DeviceLocation -> "Open phone location"
    AccessDestination.LocationAccess -> "Open location settings"
    AccessDestination.Notifications -> "Open notification settings"
    AccessDestination.BatteryRequest -> "Continue"
    AccessDestination.Battery -> "Open battery settings"
    AccessDestination.Request -> "Continue"
    AccessDestination.AppGuide -> "Open WithFam app info"
}

private fun AccessDestination.instructions(step:AccessStep,why:String):String = when(this) {
    AccessDestination.DeviceLocation -> "Turn on Use location, then return to WithFam to review location access."
    AccessDestination.LocationAccess -> {
        val setting=if(step==AccessStep.Background) "Allow all the time" else "Use precise location"
        "Select WithFam under Recent access or App location permissions. Then choose $setting."
    }
    AccessDestination.Notifications -> "Choose which WithFam alerts can reach you, including SOS and place updates."
    AccessDestination.BatteryRequest -> "Android can pause location updates while your phone is idle. Allow WithFam to run in the background to help your circle see updates on time. This may use more battery."
    AccessDestination.Battery -> "Battery optimization is already off for WithFam. You can change this in your phone’s battery settings."
    AccessDestination.AppGuide -> "In WithFam app info, tap Permissions, then Physical activity. You can allow or turn off trip detection there."
    AccessDestination.Request -> when(step) {
        AccessStep.Location -> "Choose Precise and While using the app to see your pin and get accurate arrival alerts. Sharing stays under your control."
        AccessStep.Background -> "Choose Allow all the time so people you select can see updates even when WithFam is closed."
        else -> why
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PermissionSetup(firstRun:Boolean = false, sharing:Boolean = false, done:()->Unit) {
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val colors=MaterialTheme.colorScheme
    val sdk=Build.VERSION.SDK_INT
    val steps=remember { setupSteps(sdk) }
    var pending by rememberSaveable { mutableStateOf<AccessStep?>(null) }
    var unavailable by rememberSaveable { mutableStateOf<AccessStep?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var guide by rememberSaveable { mutableStateOf<AccessStep?>(null) }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[ACTIVITY_RECOGNITION]==true) LiveLocationService.running?.refreshHints()
        val step=pending
        pending=null
        val needed=when(step) {
            AccessStep.Location -> ACCESS_FINE_LOCATION
            AccessStep.Background -> ACCESS_BACKGROUND_LOCATION
            AccessStep.Motion -> ACTIVITY_RECOGNITION
            AccessStep.Alerts -> POST_NOTIFICATIONS
            else -> null
        }
        // Android can report the same result for dismissal and a suppressed prompt.
        // Keep retry available and expose a separate, user-initiated settings path.
        unavailable = step?.takeIf { needed!=null && result[needed]!=true && context.checkSelfPermission(needed)!=0 }
        refresh++
    }
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun granted(permission:String)=context.checkSelfPermission(permission)==0
    val deviceOn=remember(refresh) { isDeviceLocationEnabled(context) }
    val precise=remember(refresh) { granted(ACCESS_FINE_LOCATION) }
    val approximate=remember(refresh) { granted(ACCESS_COARSE_LOCATION) }
    val restricted = remember(refresh) {
        sdk >= 28 && context.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
    }
    val states=remember(refresh) {
        mapOf(AccessStep.Location to precise,
            AccessStep.Background to (precise && backgroundAllowed(context)),
            AccessStep.Alerts to context.getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
            AccessStep.Motion to (sdk<29 || granted(ACTIVITY_RECOGNITION)),
            AccessStep.Battery to context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName))
    }
    fun appDetails()=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.packageName))
    fun open(intent:Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            android.widget.Toast.makeText(context,"Unable to open this setting on your phone.",android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val batteryResult=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // OEMs return different result codes. Always re-read the actual allowlist.
        refresh++
    }
    fun manageBattery() {
        val details=Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL",
            Uri.parse("package:"+context.packageName)).setPackage("com.android.settings")
        runCatching { context.startActivity(details) }.onFailure {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
    fun request(step:AccessStep, permission:String) {
        pending=step
        launcher.launch(if (permission==ACCESS_FINE_LOCATION) arrayOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION) else arrayOf(permission))
    }
    BackHandler(guide==null) { done() }
    Scaffold(containerColor=colors.surface,bottomBar={
        Surface(shadowElevation=3.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=20.dp,vertical=12.dp)) {
                Primary(if(firstRun) "Continue" else "Done",true,done)
            }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(WithFamTheme.colors.heroStart,colors.surface),endY=with(androidx.compose.ui.platform.LocalDensity.current) { 184.dp.toPx() }))
            .padding(pad).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=6.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(!firstRun) IconButton(done) { Icon(Iconsax.Outline.ArrowLeft2,"Back") }
                Signature(Modifier.width(112.dp),WithFamTheme.isDark)
                Spacer(Modifier.weight(1f))
                if(firstRun) TextButton(done) { Text("Set up later",color=colors.onSurface) }
                else TextButton({open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))}) {
                    Text(if(deviceOn) "Phone location · On" else "Phone location · Off",
                        style=MaterialTheme.typography.labelMedium,color=colors.onSurface)
                }
            }
            Spacer(Modifier.height(6.dp))
            FamTitle(if(firstRun) "Choose what to allow" else "App permissions")
            Spacer(Modifier.height(6.dp))
            if(firstRun || sharing) Text(when {
                sharing -> "Precise location and notifications are required for sharing with your circle."
                firstRun -> "You can change these choices later in Settings."
                else -> "Tap an option to change it. You can review these settings at any time."
            },style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            steps.forEach { step ->
                val enabled=states[step]==true && (deviceOn || (step!=AccessStep.Location && step!=AccessStep.Background))
                val permission=when(step) {
                    AccessStep.Location -> ACCESS_FINE_LOCATION
                    AccessStep.Background -> ACCESS_BACKGROUND_LOCATION
                    AccessStep.Alerts -> if(sdk>=33) POST_NOTIFICATIONS else null
                    AccessStep.Motion -> ACTIVITY_RECOGNITION
                    AccessStep.Battery -> null
                }
                val requestable=!enabled && permission!=null && !granted(permission)
                val route=destination(step,deviceOn,requestable,batteryExempt=states[AccessStep.Battery]==true)
                val blocked=step==AccessStep.Background && !precise
                val (title,why)=when(step) {
                    AccessStep.Location -> "Precise location" to when {
                        !deviceOn -> "Location is off on your phone. Turn it on to see your pin."
                        approximate && !precise -> "Choose precise location for sharing and arrival alerts."
                        else -> "See yourself on the map and how far away your family is."
                    }
                    AccessStep.Background -> "Background location" to when {
                        blocked -> "Allow precise location first to share when the app is closed."
                        enabled -> "Keep sharing with people you chose when WithFam is closed."
                        else -> "Choose Allow all the time to keep sharing when the app is closed."
                    }
                    AccessStep.Alerts -> "Notifications" to "Get SOS, arrival and low battery alerts from your circle."
                    AccessStep.Motion -> "Physical activity" to "Recognize trips and save battery when you’re still."
                    AccessStep.Battery -> "Battery settings" to when {
                        restricted -> "Android is limiting updates when the screen is off. Allow background use in Battery settings."
                        enabled -> "WithFam can run in the background without battery optimization."
                        else -> "Optional. If updates arrive late, allow background use. This may use more battery."
                    }
                }
                if (step == AccessStep.Battery && restricted) {
                    AccessRow(step.art(), title, why, "Manage", false, false) { manageBattery() }
                } else AccessRow(step.art(),title,why,when {
                    blocked -> "Later"
                    route==AccessDestination.DeviceLocation -> "Turn on"
                    enabled -> if(step==AccessStep.Battery) "Unrestricted" else "On"
                    route==AccessDestination.Request || route==AccessDestination.BatteryRequest -> "Allow"
                    else -> "Manage"
                },enabled,blocked) {
                    guide=step
                }
                if(guide==step) {
                    ModalBottomSheet(
                        dragHandle = { FamSheetHandle() },
                        onDismissRequest={guide=null},
                        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
                        containerColor=colors.surface,
                        shape=androidx.compose.foundation.shape.RoundedCornerShape(topStart=32.dp,topEnd=32.dp)
                    ) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(horizontal=24.dp).padding(bottom=16.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(14.dp)) {
                            Image(painterResource(step.art()),null,Modifier.fillMaxWidth().height(174.dp)
                                .background(androidx.compose.ui.graphics.Color(0xFFFFF2EC),MaterialTheme.shapes.large)
                                .padding(12.dp))
                            FamTitle(title, Modifier.fillMaxWidth())
                            Text(route.instructions(step,why),Modifier.fillMaxWidth(),
                                style=MaterialTheme.typography.bodyLarge,color=colors.onSurfaceVariant)
                            Primary(route.label(),true) {
                                guide=null
                                when(route) {
                                    AccessDestination.DeviceLocation,AccessDestination.LocationAccess ->
                                        open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                    AccessDestination.Request -> request(step,requireNotNull(permission))
                                    AccessDestination.Notifications -> open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
                                    AccessDestination.BatteryRequest -> {
                                        val intent=Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                            Uri.fromParts("package",context.packageName,null))
                                        try {
                                            batteryResult.launch(intent)
                                        } catch (_:android.content.ActivityNotFoundException) {
                                            manageBattery()
                                        } catch (_:SecurityException) {
                                            manageBattery()
                                        }
                                    }
                                    AccessDestination.Battery -> manageBattery()
                                    AccessDestination.AppGuide -> open(appDetails())
                                }
                            }
                            if (unavailable==step && route==AccessDestination.Request) {
                                TextButton({
                                    guide=null
                                    when (step) {
                                        AccessStep.Background, AccessStep.Location -> open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                        AccessStep.Alerts -> open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
                                        else -> open(appDetails())
                                    }
                                }) {
                                    Text(when(step) {
                                        AccessStep.Background,AccessStep.Location -> "Open location settings instead"
                                        AccessStep.Alerts -> "Open notification settings instead"
                                        else -> "App info → Permissions → Physical activity"
                                    },color=colors.onSurface)
                                }
                            }
                            TextButton({guide=null},Modifier.fillMaxWidth()) {
                                Text("Not now",color=colors.onSurface)
                            }
                        }
                    }
                }
                if(step!=steps.last()) HorizontalDivider(color=colors.outlineVariant.copy(alpha=.55f))
            }
            if (!firstRun && !sharing) AutoStartHelp()
            if(firstRun) Text("Change these later in Settings → App permissions.",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun AccessRow(art:Int,title:String,why:String,action:String,enabled:Boolean,blocked:Boolean,onClick:()->Unit) {
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(enabled=!blocked,onClick=onClick).padding(vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(15.dp)) {
        Image(painterResource(art),null,Modifier.width(72.dp).height(76.dp)
            .background(if(WithFamTheme.isDark) androidx.compose.ui.graphics.Color(0xFFFFF4F0) else androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.shapes.medium)
            .padding(3.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text(title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            Text(why,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            Surface(shape=CircleShape,color=when {
                enabled -> WithFamTheme.colors.statusLive.copy(alpha=.14f)
                blocked -> colors.surfaceVariant
                else -> Coral
            }) {
                Text(action,Modifier.padding(horizontal=16.dp,vertical=7.dp),style=MaterialTheme.typography.labelMedium,
                    color=if(enabled || blocked) colors.onSurface else Ink)
            }
        }
    }
}


@Composable
private fun AutoStartHelp() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val brand = android.os.Build.BRAND.lowercase()
    val vendor = android.os.Build.MANUFACTURER.lowercase()
    val redmi = vendor == "xiaomi" || brand in setOf("xiaomi", "redmi", "poco")
    val vivo = vendor == "vivo" || brand in setOf("vivo", "iqoo")
    fun open(vararg intents: Intent) {
        for (intent in intents.toList() + Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        android.widget.Toast.makeText(context, "Open Settings on your phone", android.widget.Toast.LENGTH_SHORT).show()
    }
    if (redmi || vivo) {
        FamTitle("Allow automatic startup", compact = true)
        Text(if (redmi) "In Background autostart, allow WithFam. Under Battery saver, choose No restrictions."
            else "In iManager, allow WithFam to start automatically and run in the background.",
            style = MaterialTheme.typography.bodyMedium)
        ClayOutlineButton(label = "Find autostart settings", modifier = Modifier.fillMaxWidth(), onClick = {
            if (redmi) open(Intent().setClassName("com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            else open(Intent().setClassName("com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                Intent().setClassName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"))
        })
    }
}
