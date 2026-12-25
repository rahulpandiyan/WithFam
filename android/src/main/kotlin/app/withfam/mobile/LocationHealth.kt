package app.withfam.mobile

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/**
 * Owner-only location & delivery health diagnostics card (PRD FR-11, FR-23).
 * Refreshes live on ACTION_BATTERY_CHANGED, Power Save changes, and ON_RESUME
 * (e.g., returning from Android app settings). Never broadcasts private settings
 * and never infers safety from silence.
 */
@Composable
fun LocationHealthCard() {
    val context = LocalContext.current
    val motionPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) LiveLocationService.running?.refreshHints() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = MaterialTheme.colorScheme

    var refreshTick by remember { mutableIntStateOf(0) }
    var battery by remember { mutableStateOf(BatteryHealth.fromAndroid(context)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Refresh permissions, GPS toggle, network, and battery whenever user returns to the app.
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                battery = BatteryHealth.fromAndroid(context)
                refreshTick++
            }
        }
        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                battery = BatteryHealth.fromAndroid(context)
                refreshTick++
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(batteryReceiver, filter)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(batteryReceiver) }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            now = System.currentTimeMillis()
        }
    }

    val _tick = refreshTick
    val fineGranted = remember(_tick) {
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
    val coarseGranted = remember(_tick) {
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
    val bgGranted = remember(_tick) { backgroundAllowed(context) }
    val gpsEnabled = remember(_tick) { isDeviceLocationEnabled(context) }
    val networkOnline = remember(_tick) { hasValidatedInternet(context) }
    val notificationsEnabled = remember(_tick) {
        context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true
    }
    val batteryOptimized = remember(_tick) {
        val pm = context.getSystemService(PowerManager::class.java)
        pm != null && !pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    val lastFix = LiveLocationService.lastFix

    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Location health", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = {
                        battery = BatteryHealth.fromAndroid(context)
                        refreshTick++
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("Check now", fontSize = 13.sp, color = colors.onSurface)
                }
            }
            Text("Visible only to you.", color = colors.onSurfaceVariant, fontSize = 12.sp)

            HealthRow(
                label = "Device location (GPS)",
                value = if (gpsEnabled) "On" else "Turned off",
                ok = gpsEnabled,
            )
            HealthRow(
                label = "Location permission",
                value = when {
                    fineGranted -> "Precise"
                    coarseGranted -> "Approximate only"
                    else -> "Off"
                },
                ok = fineGranted,
            )
            HealthRow(
                label = "Background access",
                value = if (bgGranted) "Allow all the time" else "While using app",
                ok = bgGranted,
            )
            HealthRow(
                label = "Internet",
                value = if (networkOnline) "Connected" else "Offline",
                ok = networkOnline,
            )
            HealthRow(
                label = "Notifications",
                value = if (notificationsEnabled) "Enabled" else "Disabled",
                ok = notificationsEnabled,
            )
            HealthRow(
                label = "Battery",
                value = buildString {
                    append(BatteryHealth.coarseLabel(battery.band))
                    battery.percent?.let { append(" · $it%") }
                },
                ok = !battery.isConstrained,
            )
            HealthRow(
                label = "Battery optimization",
                value = if (batteryOptimized) "Restricted (OS may delay)" else "Unrestricted",
                ok = !batteryOptimized,
            )
            if (lastFix != null) {
                val ageSec = ((now - lastFix.time.toEpochMilli()) / 1000).coerceAtLeast(0)
                HealthRow(
                    label = "Last live fix",
                    value = "${if (ageSec < 60) "$ageSec s" else "${ageSec / 60} min"} ago · ±${lastFix.accuracy.toInt()} m",
                    ok = ageSec <= 120,
                )
            } else {
                HealthRow(
                    label = "Last live fix",
                    value = if (LiveLocationService.active.isEmpty()) "Sharing off" else "Waiting…",
                    ok = LiveLocationService.active.isEmpty(),
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!gpsEnabled) {
                    OutlinedButton(
                        onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Turn on GPS", color = colors.onSurface, fontSize = 13.sp)
                    }
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            )
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("App settings", color = colors.onSurface, fontSize = 13.sp)
                }
            }

            if (Build.VERSION.SDK_INT >= 29 &&
                context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != 0) {
                Text("Optional physical activity access helps detect trips while sharing. WithFam uses motion hints on this phone to reduce GPS checks while still.")
                OutlinedButton(onClick = { motionPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION) }) {
                    Text("Allow motion detection")
                }
            }
            Text(
                "Battery saver, poor signal, or OS force-stop can pause updates. An old pin or silence never proves someone is safe or in danger.",
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
    }
}

private fun isDeviceLocationEnabled(context: Context): Boolean {
    val lm = context.getSystemService(LocationManager::class.java) ?: return false
    return if (Build.VERSION.SDK_INT >= 28) {
        lm.isLocationEnabled
    } else {
        runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }
}

private fun hasValidatedInternet(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

@Composable
private fun HealthRow(label: String, value: String, ok: Boolean) {
    val statusColor = if (ok) Color(0xFF1F9D55) else Color(0xFFB45309)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.5.sp)
        Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = statusColor)
    }
}
