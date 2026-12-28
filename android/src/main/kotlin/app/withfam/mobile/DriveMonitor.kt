package app.withfam.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

data class DriveReading(val speed: Int, val peak: Int, val at: Long, val sustained: Boolean)

/** Local session only. Two measured samples >=20 km/h within 45s suggest vehicle travel.
 * No driver identification, coordinates, phone handling or inferred crash state. */
class DriveMonitor {
    private var last: DriveReading? = null
    fun observe(speedMps: Double?, time: Long, accuracy: Float): DriveReading? {
        if (speedMps == null || speedMps !in 0.0..75.0 || accuracy !in 0.1f..30f) {
            last=null
            return null
        }
        val previous=last
        if (previous!=null && time<=previous.at) return previous
        val speed = cleanSpeedKmh(speedMps, accuracy)
        val consecutive = previous!=null && time-previous.at in 1000L..45000L &&
            previous.speed>=20 && speed>=20
        val peak=if (consecutive) maxOf(previous!!.peak,speed) else speed
        return DriveReading(speed,peak,time,consecutive).also {last=it}
    }
}

@Composable
fun DriveCard() {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while(true) { delay(5000); now=System.currentTimeMillis() } }
    val sharing=LiveLocationService.active.isNotEmpty()
    val reading=LiveLocationService.drive?.takeIf { sharing && now-it.at in -5000..45000 }
    Surface(Modifier.fillMaxWidth(), shape=RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Driving monitor",style=MaterialTheme.typography.titleMedium)
            when {
                !sharing -> Text("Available while you share live location.")
                reading==null -> Text("Waiting for a recent, accurate speed reading.")
                else -> {
                    Text("${reading.speed} km/h",style=MaterialTheme.typography.headlineMedium)
                    if (reading.sustained) Text("Possible vehicle travel · Recent peak ${reading.peak} km/h")
                    Text("GPS speed on this phone. WithFam cannot tell who is driving.",style=MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            Text("Use manual SOS if you need help. Ride checks can miss impacts.",style=MaterialTheme.typography.bodySmall)
        }
    }
}
