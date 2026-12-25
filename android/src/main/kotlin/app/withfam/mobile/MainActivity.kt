package app.withfam.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.WithFamTheme
import java.time.format.DateTimeFormatter
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WithFamTheme { HomeScreen() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val controller = remember { CheckInController() }
    var version by remember { mutableIntStateOf(0) }
    var language by remember { mutableStateOf("English") }
    fun refresh() { version++ }

    // Reference version so recomposition observes controller state changes.
    @Suppress("UNUSED_EXPRESSION") version

    val last = controller.lastAccepted
    val timeFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())

    Scaffold(
        topBar = { TopAppBar(title = { Text("WithFam", fontWeight = FontWeight.Bold) }) }
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(20.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Welcome: language first (strings are localized in R1; selection is recorded here).
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("English", "ಕನ್ನಡ", "हिन्दी").forEach { lang ->
                    FilterChip(
                        selected = language == lang,
                        onClick = { language = lang },
                        label = { Text(lang) },
                    )
                }
            }
            Text(
                "Only the people you choose can see your updates. " +
                    "Nothing is shared until you tap I'm OK.",
                style = MaterialTheme.typography.bodyLarge,
            )

            // Home: last confirmed update, source and age. Never an inferred "safe" state.
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Last confirmed update", style = MaterialTheme.typography.titleMedium)
                    if (last == null) {
                        Text("No confirmed update yet.", style = MaterialTheme.typography.bodyLarge)
                    } else {
                        Text(
                            "Confirmed ${timeFmt.format(last.observedAt)} · manually by you",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    Text(
                        when (controller.delivery) {
                            Delivery.QUEUED -> "Queued on this device — will send when you're back online."
                            Delivery.ACCEPTED -> "Sent and accepted."
                            else -> "Sharing audience: nobody yet. Add family to begin."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Primary action: coral with ink label and visible outline (brand rule).
            Button(
                onClick = {
                    if (!controller.paused) {
                        controller.tapImOk()
                        // Phase 1: no staging server yet, so the check-in stays
                        // honestly "queued" instead of pretending acceptance.
                    }
                    refresh()
                },
                enabled = !controller.paused,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                border = BorderStroke(2.dp, Ink),
                colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
            ) { Text("I'm OK", style = MaterialTheme.typography.titleMedium, color = Ink) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (controller.paused) controller.resume() else controller.pause()
                    refresh()
                }) { Text(if (controller.paused) "Resume sharing" else "Pause sharing") }
                FilledTonalButton(onClick = { /* Emergency contacts arrive with alerts in R1. */ }) {
                    Text("Emergency Contacts")
                }
            }
            if (controller.paused) {
                Text(
                    "Sharing is paused. Queued updates were removed from this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
