package app.withfam.mobile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.Call
import io.github.rabehx.iconsax.outline.CallSlash
import io.github.rabehx.iconsax.outline.MicrophoneSlash
import io.github.rabehx.iconsax.outline.VolumeHigh
import kotlinx.coroutines.delay

/**
 * Local-only realistic incoming call screen (PRD FR-50, bSafe-inspired deterrent).
 * Zero network calls, zero recording, zero call logs — helps users step calmly out
 * of uncomfortable cabs, autos, or conversations.
 */
@Composable
internal fun FakeCallScreen(
    callerName: String,
    delaySeconds: Int = 0,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(view) {
        val window = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>()
            .firstOrNull()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }
    var waitingSeconds by remember { mutableIntStateOf(delaySeconds.coerceAtLeast(0)) }
    var answered by remember { mutableStateOf(false) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var muted by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(false) }

    val ringing = waitingSeconds == 0 && !answered

    // Delay countdown before ringing begins
    LaunchedEffect(waitingSeconds) {
        if (waitingSeconds > 0) {
            delay(1000L)
            waitingSeconds -= 1
        }
    }

    // Active call timer
    LaunchedEffect(answered) {
        if (answered) {
            while (true) {
                delay(1000L)
                callSeconds += 1
            }
        }
    }

    // Soft ringtone + vibration strictly while ringing (auto-cleaned on answer/close).
    DisposableEffect(ringing) {
        var ringtone: Ringtone? = null
        var vibrator: Vibrator? = null
        if (ringing) {
            ringtone = runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                RingtoneManager.getRingtone(context, uri)?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    play()
                }
            }.getOrNull()
            vibrator = runCatching {
                val v = if (Build.VERSION.SDK_INT >= 31) {
                    (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 900), 0))
                v
            }.getOrNull()
        }
        onDispose {
            runCatching { ringtone?.stop() }
            runCatching { vibrator?.cancel() }
        }
    }

    val bgBrush = Brush.verticalGradient(
        listOf(Color(0xFF1F2937), Color(0xFF111827), Color(0xFF0B0F17))
    )

    if (waitingSeconds > 0) {
        Box(
            Modifier.fillMaxSize().background(Color(0xFF150B14)).padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Call arrives in", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.72f))
                Text(
                    "$waitingSeconds s",
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    "From $callerName · Local only",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.65f),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ClayOutlineButton(
                        label = "Ring now",
                        fillWidth = false,
                        contentColor = Color.White,
                        borderColor = Color.White.copy(alpha = 0.3f),
                        onClick = { waitingSeconds = 0 },
                    )
                    ClayOutlineButton(
                        label = "Cancel",
                        fillWidth = false,
                        contentColor = Color(0xFFFF8595),
                        borderColor = Color(0xFFFF8595).copy(alpha = 0.4f),
                        onClick = onClose,
                    )
                }
            }
        }
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(bgBrush)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 40.dp),
    ) {
        Column(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(96.dp)
                    .background(Color.White.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    callerName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "C",
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            Text(
                callerName.trim().ifBlank { "Home" },
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                if (answered) formatCountdownMmSs(callSeconds * 1000L) else "Mobile · Incoming call",
                fontSize = 16.sp,
                color = Color.White.copy(alpha = 0.72f),
            )
        }

        if (answered) {
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(42.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    CallToggle(
                        label = if (muted) "Muted" else "Mute",
                        active = muted,
                        icon = { Icon(Iconsax.Outline.MicrophoneSlash, null, Modifier.size(24.dp), tint = if (muted) Color.Black else Color.White) },
                        onClick = { muted = !muted },
                    )
                    CallToggle(
                        label = if (speaker) "Speaker on" else "Speaker",
                        active = speaker,
                        icon = { Icon(Iconsax.Outline.VolumeHigh, null, Modifier.size(24.dp), tint = if (speaker) Color.Black else Color.White) },
                        onClick = { speaker = !speaker },
                    )
                }
                Box(
                    Modifier
                        .size(74.dp)
                        .background(Color(0xFFDC2626), CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Iconsax.Outline.CallSlash, "End call", Modifier.size(30.dp), tint = Color.White)
                }
            }
        } else {
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .size(72.dp)
                            .background(Color(0xFFDC2626), CircleShape)
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Iconsax.Outline.CallSlash, "Decline", Modifier.size(28.dp), tint = Color.White)
                    }
                    Text("Decline", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .size(72.dp)
                            .background(Color(0xFF16A34A), CircleShape)
                            .clickable { answered = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Iconsax.Outline.Call, "Answer", Modifier.size(28.dp), tint = Color.White)
                    }
                    Text("Answer", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun CallToggle(label: String, active: Boolean, icon: @Composable () -> Unit, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .size(60.dp)
                .background(if (active) Color.White else Color.White.copy(alpha = 0.16f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
    }
}
