package app.withfam.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray

internal fun internationalNumber(input: String): String? {
    val compact = input.trim().filterNot { it in " ()-" }
    return compact.takeIf { Regex("[+][1-9][0-9]{6,14}").matches(it) }
}

internal fun openWhatsApp(context: Context, number: String? = null,
                          draft: String = "I need help. Please call me as soon as possible.") {
    val uri = Uri.Builder().scheme("https").authority("wa.me")
        .appendPath(number?.removePrefix("+").orEmpty()).appendQueryParameter("text",draft).build()
    for (app in listOf("com.whatsapp","com.whatsapp.w4b")) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(app))
            return
        } catch (_: android.content.ActivityNotFoundException) {
        } catch (_: SecurityException) {}
    }
    Toast.makeText(context,"WhatsApp unavailable. No message sent. Try calling instead.",Toast.LENGTH_LONG).show()
}

private data class TrustedContact(val name: String, val phone: String)

@Composable
fun EmergencyContacts() {
    val context = LocalContext.current
    val uid = CheckInApi.auth.currentUser?.uid ?: return
    val prefs = remember(uid) { EncryptedCheckInQueueStore(context.applicationContext).preferences }
    val key = "contacts.$uid"
    var contacts by remember(uid) { mutableStateOf(prefs.getStringSet(key, emptySet()).orEmpty().map {
        val pair=JSONArray(it)
        TrustedContact(pair.getString(0),pair.getString(1))
    }.sortedBy { it.name }) }
    fun save(list: List<TrustedContact>) {
        prefs.edit().putStringSet(key,list.map { JSONArray().put(it.name).put(it.phone).toString() }.toSet()).apply()
        contacts=list.sortedBy { it.name }
    }
    var editor by remember(uid) { mutableStateOf<TrustedContact?>(null) }
    var removing by remember(uid) { mutableStateOf<TrustedContact?>(null) }
    editor?.let { old ->
        var name by remember(old) { mutableStateOf(old.name) }
        var phone by remember(old) { mutableStateOf(old.phone) }
        val valid = internationalNumber(phone)
        val duplicate = contacts.any { it != old && it.phone==valid }
        AlertDialog(onDismissRequest={editor=null}, title={Text("Emergency contact")},
            text={ Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name,{name=it.take(48)},label={Text("Name")},singleLine=true)
                OutlinedTextField(phone,{phone=it.take(26)},label={Text("WhatsApp number")},
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),singleLine=true,
                    isError=duplicate || (phone.isNotEmpty() && valid==null),
                    supportingText={Text(if(duplicate) "Number already saved" else "Include the country code, for example +91")})
            } },confirmButton={ TextButton(enabled=name.isNotBlank() && valid!=null && !duplicate,onClick={
                save(contacts-old+TrustedContact(name.trim(),valid ?: return@TextButton))
                editor=null
            }) { Text("Save") } },dismissButton={ TextButton({editor=null}) { Text("Cancel") } })
    }
    removing?.let { contact ->
        AlertDialog(onDismissRequest={removing=null},title={Text("Remove ${contact.name}?")},
            confirmButton={TextButton({ save(contacts-contact); removing=null }) {Text("Remove")}},
            dismissButton={TextButton({removing=null}) {Text("Cancel")}})
    }
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Emergency contacts",style=MaterialTheme.typography.titleMedium)
            Text("Encrypted on this phone until sign-out. SOS alerts go to your circle. Send WhatsApp messages separately.",style=MaterialTheme.typography.bodySmall)
            contacts.forEach { person ->
                HorizontalDivider()
                Text(person.name,style=MaterialTheme.typography.titleSmall)
                Text(person.phone)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button({openWhatsApp(context,person.phone)}) {Text("WhatsApp")}
                    OutlinedButton({
                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",person.phone,null))) }
                            .onFailure { Toast.makeText(context,"Dialer unavailable",Toast.LENGTH_SHORT).show() }
                    }) {Text("Call")}
                }
                Row {
                    TextButton({editor=person}) {Text("Edit")}
                    TextButton({removing=person}) {Text("Remove")}
                }
            }
            OutlinedButton({editor=TrustedContact("","+")},Modifier.fillMaxWidth()) {Text("Add contact")}
        }
    }
}
