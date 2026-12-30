package app.withfam.mobile

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun TravelOption(title: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = change)
    }
}

@Composable
internal fun AutoRideSettings(f: Family?, prefs: SharedPreferences) {
    val uid = CheckInApi.auth.currentUser?.uid ?: return
    var enabled by remember(uid) { mutableStateOf(prefs.getBoolean("autoRide.$uid", true)) }
    var notifyCircle by remember(uid) { mutableStateOf(prefs.getBoolean("autoNotify.$uid", true)) }
    var learn by remember(uid) { mutableStateOf(prefs.getBoolean("learn.$uid", true)) }

    ModernCard {
        TravelOption(
            title = "Automatic crash detection",
            detail = if (enabled) "Turns on automatically when you start travelling."
            else "Turn on to detect possible crashes automatically.",
            checked = enabled,
        ) { value ->
            enabled = value
            prefs.edit().putBoolean("autoRide.$uid", value).apply()
            LiveLocationService.running?.automaticChanged(value)
        }

        if (enabled && f?.people.orEmpty().isNotEmpty()) {
            HorizontalDivider(color = app.withfam.mobile.ui.WithFamTheme.colors.glassBorder)
            TravelOption(
                title = "Alert circle if unresponsive",
                detail = if (notifyCircle) "Notify your circle after 60 seconds without a response."
                else "Only alert on this phone.",
                checked = notifyCircle,
            ) { value ->
                notifyCircle = value
                prefs.edit().putBoolean("autoNotify.$uid", value).apply()
            }
        }

        HorizontalDivider(color = app.withfam.mobile.ui.WithFamTheme.colors.glassBorder)
        TravelOption(
            title = "Learn my ride types",
            detail = "Improves estimates using ride types you pick. Stays on this phone.",
            checked = learn,
        ) { value ->
            learn = value
            val edit = prefs.edit().putBoolean("learn.$uid", value)
            if (!value) edit.remove("centers.$uid").remove("corrected.$uid")
            edit.apply()
            LiveLocationService.running?.ride?.forgetTraining()
        }

        if (learn) {
            TextButton(
                onClick = {
                    prefs.edit().remove("centers.$uid").remove("corrected.$uid").apply()
                    LiveLocationService.running?.ride?.forgetTraining()
                },
            ) {
                Text("Forget learned ride types", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
