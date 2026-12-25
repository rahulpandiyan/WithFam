package app.withfam.mobile

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun RideCard(m: FamilyModel) {
    val state=RideGuard.ui
    val family=m.family
    val peers=family?.people.orEmpty()
    val ready=LiveLocationService.active.isNotEmpty() && LiveLocationService.running!=null
    val ride=if (ready) LiveLocationService.running?.ride else null
    var dialog by remember { mutableStateOf(false) }
    val context=androidx.compose.ui.platform.LocalContext.current
    val uid=CheckInApi.auth.currentUser?.uid
    val prefs=remember(uid){ EncryptedCheckInQueueStore(context.applicationContext).preferences }
    var summary by remember(uid,state.active) { mutableStateOf(prefs.getString("ride.summary.$uid",null)) }
    var saveSummary by remember { mutableStateOf(false) }
    var automatic by remember { mutableStateOf(false) }
    var picking by remember(state.started) { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.active,state.deadline) {
        while(state.active) { now=SystemClock.elapsedRealtime(); delay(1000) }
    }
    val colors=MaterialTheme.colorScheme
    if(dialog && family!=null && ride!=null) {
        AlertDialog(onDismissRequest={dialog=false},title={Text("Start this ride check?")},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("For up to two hours, WithFam uses motion sensors and GPS while sharing. It can miss crashes or mistake a phone drop for an impact. Monitoring uses extra battery.")
                Text("Motion readings stay on this phone. Stop anytime. Your regular location sharing settings stay the same.")
                Row {
                    Checkbox(saveSummary,{saveSummary=it})
                    Text("Keep the last ride summary encrypted on this phone. Includes your chosen ride type, peak speed and signal gaps, without a route.")
                }
                if (peers.isNotEmpty()) {
                    Row {
                        Checkbox(automatic,{automatic=it})
                        Text("Ask my whole circle to call if I don’t answer in 60 seconds",fontWeight=FontWeight.Bold)
                    }
                    if(automatic) Text("Real alert to "+peers.joinToString { it.name }+". This works separately from SOS practice. No coordinates are attached. No emergency services are called.")
                }
            }},
            confirmButton={TextButton(onClick={dialog=false;ride.start(family,automatic,saveSummary)},enabled=!automatic || peers.isNotEmpty()){
                Text(if(automatic) "Start with circle alerts" else "Start local only")
            }},dismissButton={TextButton({dialog=false}){Text("Cancel")}})
    }
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),
        color=if(state.deadline>0) colors.errorContainer else colors.surface) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Ride check · Experimental",style=MaterialTheme.typography.titleMedium)
            when {
                state.deadline>0 -> {
                    val left=((state.deadline-now+999)/1000).coerceAtLeast(0)
                    Text(if(state.practice) "Practice · $left s" else "Possible impact · $left s",style=MaterialTheme.typography.headlineSmall)
                    Text(state.message)
                    Button({ride?.dismiss()},Modifier.fillMaxWidth()) { Text("Cancel check") }
                }
                state.active -> {
                    if(state.detected) Text("Ride detected automatically",style=MaterialTheme.typography.labelLarge)
                    Text(if(state.automatic) "Circle alerts on" else "Local checks only",fontWeight=FontWeight.Bold)
                    Text("${((state.ends-now+59999)/60000).coerceIn(0,120)} min left · ${state.samples} speed readings · Peak ${state.peak} km/h")
                    Text(state.chosenMode?.let { "Selected for this ride · $it" } ?: state.mode?.let { "Motion estimate · $it" } ?: "Travel mode uncertain")
                    Box {
                        TextButton({picking=true}) {Text("Choose ride type")}
                        DropdownMenu(expanded=picking,onDismissRequest={picking=false}) {
                            for(option in listOf("Use estimate","Walk","Bicycle","Scooter or motorcycle","Auto-rickshaw","Car","Bus","Train or metro","Other")) {
                                DropdownMenuItem(text={Text(option)},onClick={
                                    ride?.choose(option.takeUnless { it=="Use estimate" })
                                    picking=false
                                })
                            }
                        }
                    }
                    Text("Your choice can be shared or learned only with the settings below. It never changes alerts.",style=MaterialTheme.typography.bodySmall)
                    if(state.repliedTo!=null) Button({ ride?.respond() }){ Text("Tell my circle I’ve responded") }
                    OutlinedButton({LiveLocationService.running?.endRide()},Modifier.fillMaxWidth()){ Text("End ride check") }
                }
                else -> {
                    Text("After a possible impact and a stop, your phone asks you to respond. You choose whether an unanswered check alerts your circle.")
                    if(!ready) Text("Start location sharing in Family to use ride checks.",color=colors.onSurfaceVariant)
                    Button({ automatic=false;saveSummary=false;dialog=true },Modifier.fillMaxWidth(),enabled=ready && family?.id!=null){Text("Start a check manually")}
                    OutlinedButton({ride?.practice()},Modifier.fillMaxWidth(),enabled=ready){Text("Practice countdown · 15 s")}
                }
            }
            if (state.deadline==0L && !state.practice) {
                HorizontalDivider()
                AutoRideSettings(family,prefs)
            }
            if(state.message.isNotEmpty() && state.deadline==0L) Text(state.message)
            Text("An unanswered check doesn’t confirm a crash. Phone shutdown, lost signal or a muted alert can interrupt this feature.",style=MaterialTheme.typography.bodySmall)
            if (!state.active) summary?.let { saved ->
                HorizontalDivider()
                Text("Last saved ride · Only on this phone",fontWeight=FontWeight.Bold)
                Text(saved)
                Text("Gaps may reflect GPS quality or power saving. They don’t tell you whether someone was moving.",style=MaterialTheme.typography.bodySmall)
                TextButton({prefs.edit().remove("ride.summary.$uid").apply(); summary=null}) {Text("Delete summary")}
            }
            m.events.firstOrNull { it.type in setOf("RIDE_CHECK","RIDE_REPLY") && it.subject!=CheckInApi.auth.currentUser?.uid }?.let {
                HorizontalDivider()
                Text(WithFamNotifications.formatTitle(it.type,it.subjectName,""),fontWeight=FontWeight.Bold)
                Text(WithFamNotifications.formatBody(it.type,""))
                Text(it.observedAt.atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd MMM, HH:mm")),style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}
