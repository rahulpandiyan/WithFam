package app.withfam.mobile

import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import org.json.JSONArray

internal fun internationalNumber(input: String): String? {
    val compact = input.trim().filterNot { it in " ()-" }
    return compact.takeIf { Regex("[+][1-9][0-9]{6,14}").matches(it) }
}

private fun normalizePickedNumber(raw: String): String {
    val stripped = raw.trim().filterNot { it in " ()-" }
    return when {
        stripped.startsWith("+") -> stripped
        stripped.length == 10 && stripped.all { it.isDigit() } -> "+91$stripped"
        stripped.startsWith("0") && stripped.length == 11 -> "+91${stripped.drop(1)}"
        else -> "+$stripped"
    }
}

internal fun openWhatsApp(
    context: Context,
    number: String? = null,
    draft: String = "I need help. Please call me as soon as possible.",
) {
    val uri = Uri.Builder().scheme("https").authority("wa.me")
        .appendPath(number?.removePrefix("+").orEmpty()).appendQueryParameter("text", draft).build()
    for (app in listOf("com.whatsapp", "com.whatsapp.w4b")) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(app))
            return
        } catch (_: android.content.ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    Toast.makeText(context, "WhatsApp unavailable. No message sent. Try calling instead.", Toast.LENGTH_LONG).show()
}

internal data class TrustedContact(val name: String, val phone: String)

internal fun loadTrustedContacts(context: Context): List<TrustedContact> {
    val uid = CheckInApi.auth.currentUser?.uid ?: return emptyList()
    val prefs = EncryptedCheckInQueueStore(context.applicationContext).preferences
    return prefs.getStringSet("contacts.$uid", emptySet()).orEmpty().mapNotNull {
        runCatching {
            val pair = JSONArray(it)
            TrustedContact(pair.getString(0), pair.getString(1))
        }.getOrNull()
    }.sortedBy { it.name }
}

@Composable
fun EmergencyContacts(circle:List<Person>) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val uid = CheckInApi.auth.currentUser?.uid ?: return
    val prefs = remember(uid) { EncryptedCheckInQueueStore(context.applicationContext).preferences }
    val key = "contacts.$uid"
    var contacts by remember(uid) { mutableStateOf(loadTrustedContacts(context)) }
    fun save(list: List<TrustedContact>) {
        prefs.edit().putStringSet(key, list.map { JSONArray().put(it.name).put(it.phone).toString() }.toSet()).apply()
        contacts = list.sortedBy { it.name }
    }

    var editor by remember(uid) { mutableStateOf<TrustedContact?>(null) }
    var removing by remember(uid) { mutableStateOf<TrustedContact?>(null) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }

    val contactPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val pickedName = cursor.getString(0).orEmpty().trim().take(48)
                    val pickedRaw = cursor.getString(1).orEmpty()
                    val normalized = normalizePickedNumber(pickedRaw)
                    val valid = internationalNumber(normalized)
                    if (valid != null && contacts.none { it.phone == valid }) {
                        save(contacts + TrustedContact(pickedName.ifBlank { "Emergency contact" }, valid))
                        permissionNotice = "Added \"$pickedName\"."
                    } else if (valid != null) {
                        permissionNotice = "That number is already saved."
                    } else {
                        editor = TrustedContact(pickedName, normalized)
                    }
                }
            }
        }.onFailure {
            permissionNotice = "Couldn’t read that contact. Try adding it manually."
        }
    }

    val requestContactsPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionNotice = null
            runCatching {
                contactPicker.launch(
                    Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                )
            }.onFailure {
                permissionNotice = "Contacts app unavailable. Add the number manually."
            }
        } else {
            permissionNotice = "Contacts permission declined. You can still add numbers manually below."
        }
    }

    fun pickFromContacts() {
        val granted = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            permissionNotice = null
            runCatching {
                contactPicker.launch(
                    Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                )
            }.onFailure {
                permissionNotice = "Contacts app unavailable. Add the number manually."
            }
        } else {
            requestContactsPermission.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    editor?.let { old ->
        var name by remember(old) { mutableStateOf(old.name) }
        var phone by remember(old) { mutableStateOf(old.phone) }
        val valid = internationalNumber(phone)
        val duplicate = contacts.any { it != old && it.phone == valid }
        AlertDialog(
            onDismissRequest = { editor = null },
            title = { Text("Emergency contact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FamField(name, { name = it.take(48) }, label = { Text("Name") }, singleLine = true)
                    FamField(
                        phone,
                        { phone = it.take(26) },
                        label = { Text("Phone / WhatsApp number") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        isError = duplicate || (phone != old.phone && phone.length > 5 && valid == null),
                        supportingText = {
                            Text(if (duplicate) "Number already saved" else "Include the country code, such as +91")
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && valid != null && !duplicate,
                    onClick = {
                        save(contacts - old + TrustedContact(name.trim(), valid ?: return@TextButton))
                        editor = null
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton({ editor = null }) { Text("Cancel") } },
        )
    }

    removing?.let { contact ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${contact.name}?") },
            confirmButton = {
                TextButton({ save(contacts - contact); removing = null }) {
                    Text("Remove", color = colors.error)
                }
            },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } },
        )
    }

    Text("Saved on this phone",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
    Text("Save up to five people for calls or WhatsApp. Saving a number doesn’t send SOS alerts or share your location.",
        style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
    if(contacts.size<5) {
        Button(onClick=::pickFromContacts,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),
            shape=RoundedCornerShape(16.dp),elevation=actionDepth(),
            colors=ButtonDefaults.buttonColors(containerColor=Coral,contentColor=Ink)) {
            Icon(Iconsax.Outline.UserAdd,null,Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Choose from contacts")
        }
        OutlinedButton(onClick={permissionNotice=null;editor=TrustedContact("", "+91")},
            modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(16.dp)) {
            Text("Enter a number",color=colors.onSurface)
        }
    }
    permissionNotice?.let { Text(it,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant) }
    contacts.forEach { person ->
        Column {
            ContactLine(Person(person.phone,person.name,phone=person.phone))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                TextButton({permissionNotice=null;editor=person}) { Text("Edit",color=colors.onSurface) }
                TextButton({permissionNotice=null;removing=person}) { Text("Remove",color=colors.error) }
            }
            HorizontalDivider(color=colors.outlineVariant)
        }
    }
    if(circle.isNotEmpty()) {
        Text("Your circle",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        Text("WithFam sends SOS alerts to these members over the internet.",style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
        circle.forEach { ContactLine(it) }
    }
}

@Composable
private fun ContactLine(person:Person) {
    val context=LocalContext.current
    val colors=MaterialTheme.colorScheme
    val phone=person.phone?.let(::internationalNumber)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Avatar(person,Ink,44.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(person.name,style=MaterialTheme.typography.titleMedium)
            Text(phone ?: "No number shared",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        }
        if(phone!=null) {
            IconButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",phone,null))) }
                    .onFailure { Toast.makeText(context,"Dialer unavailable",Toast.LENGTH_SHORT).show() }
            }) { Icon(Iconsax.Outline.Call,"Call ${person.name}",Modifier.size(22.dp)) }
            IconButton({openWhatsApp(context,phone)}) {
                Icon(Iconsax.Outline.Message,"WhatsApp ${person.name}",Modifier.size(22.dp))
            }
        }
    }
}


internal fun profilePhone(raw:String):String? {
    val compact = raw.trim().filterNot { it in " ()-" }
    val number = if (compact.length==10 && compact.all { it in '0'..'9' }) "+91$compact" else compact
    return internationalNumber(number)?.takeUnless { it.startsWith("+91") && it.length!=13 }
}

@Composable
internal fun FamilyCall(person: Person) {
    if (person.id=="self") return
    val number=person.phone?.let(::profilePhone) ?: return
    val context=LocalContext.current
    FilledTonalIconButton(onClick={
        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null))) }
            .onFailure { Toast.makeText(context,"Couldn’t open the phone app.",Toast.LENGTH_SHORT).show() }
    },modifier=Modifier.size(48.dp)) {
        Icon(Iconsax.Outline.Call,"Call ${person.name}",Modifier.size(21.dp))
    }
}
