package app.withfam.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.content.SharedPreferences

@Composable
private fun TravelOption(title: String, detail: String, checked: Boolean, change: (Boolean)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.titleSmall)
            Text(detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked,onCheckedChange=change)
    }
}

@Composable
internal fun AutoRideSettings(f: Family?,prefs: SharedPreferences) {
    val uid=CheckInApi.auth.currentUser?.uid ?: return
    var enabled by remember(uid) { mutableStateOf(prefs.getBoolean("autoRide.$uid",false)) }
    var share by remember(uid) { mutableStateOf(prefs.getBoolean("shareMode.$uid",false)) }
    var learn by remember(uid) { mutableStateOf(prefs.getBoolean("learn.$uid",false)) }
    var configure by remember { mutableStateOf(false) }
    var notify by remember { mutableStateOf(false) }
    var approved by remember(uid) { mutableStateOf(prefs.getStringSet("autoCircle.$uid",emptySet()).orEmpty()) }
    val peers=f?.people.orEmpty()
    val same=approved.isNotEmpty() && approved==peers.map { it.id }.toSet() && f?.id==prefs.getString("autoGroup.$uid",null)
    TravelOption("Automatic ride checks",when {
        !enabled -> "Trip detection already runs while sharing. Turn this on once to start impact checks on future rides."
        same -> "Next ride · Unanswered checks notify your approved circle."
        approved.isNotEmpty() -> "Circle changed. Local checks only. Turn off and on to approve again."
        else -> "Local checks on future rides. No automatic messages."
    },enabled) { value ->
        if (value) {notify=false;configure=true}
        else {
            enabled=false
            approved=emptySet()
            prefs.edit().remove("autoRide.$uid").remove("autoGroup.$uid").remove("autoCircle.$uid").apply()
            LiveLocationService.running?.automaticChanged(false)
        }
    }
    if(configure) {
        AlertDialog(onDismissRequest={configure=false},title={Text("Check future rides automatically?")},
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("While location sharing is active, sustained travel starts motion monitoring. It uses extra battery and can mistake a passenger or cyclist for a driver. Checks can miss impacts or trigger by mistake.")
                if (peers.isNotEmpty()) {
                    Row {
                        Checkbox(notify,{notify=it})
                        Text("Send a real alert after 60 seconds without a response to a possible impact.")
                    }
                    if(notify) Text("All members of this circle will be notified, including "+peers.joinToString { it.name }+". This is independent of practice SOS.")
                }
            }},
            confirmButton={ TextButton(enabled=f?.id!=null && (!notify || peers.isNotEmpty()),onClick={
                approved=if (notify) peers.map { it.id }.toSet() else emptySet()
                prefs.edit().putBoolean("autoRide.$uid",true).putStringSet("autoCircle.$uid",approved)
                    .putString("autoGroup.$uid",f?.id).apply()
                enabled=true
                configure=false
                LiveLocationService.running?.automaticChanged(true)
            }) {Text(if(notify) "Enable circle alerts" else "Enable local checks")} },
            dismissButton={ TextButton({configure=false}) {Text("Cancel")} })
    }
    TravelOption("Share travel labels","Include detailed travel estimates or your chosen ride type with future live pins. Without this, viewers can still estimate movement from shared speed.",share) {
        share=it
        prefs.edit().putBoolean("shareMode.$uid",it).apply()
    }
    TravelOption("Learn my ride types","Use motion patterns only after I select a ride type. Encrypted on this phone. No route or raw sensor history. Turning this off erases the learned model.",learn) {
        learn=it
        val edit=prefs.edit().putBoolean("learn.$uid",it)
        if(!it) edit.remove("centers.$uid")
        edit.apply()
        LiveLocationService.running?.ride?.forgetTraining()
    }
    if (learn) {
        Text("Choose the correct vehicle during a ride check. Personal estimates need examples of at least two types. They never trigger an alert.",style=MaterialTheme.typography.bodySmall)
        TextButton(onClick={
            prefs.edit().remove("centers.$uid").apply()
            LiveLocationService.running?.ride?.forgetTraining()
        }) {Text("Delete learned model")}
    }
}
