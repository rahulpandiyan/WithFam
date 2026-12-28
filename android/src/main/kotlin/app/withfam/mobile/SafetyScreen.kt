package app.withfam.mobile

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*

@Composable
fun SafetyScreen(m: FamilyModel, onOpenSos: (Boolean) -> Unit, onContacts: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val circle = m.family?.people.orEmpty()
    val saved = remember(m.currentUid) { loadTrustedContacts(context) }
    if (RideGuard.ui.deadline > 0L) RideCard(m)

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = if (WithFamTheme.isDark) Color(0xFF391C27) else Color(0xFFFFE9E5),
        contentColor = colors.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Circle SOS",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                TextButton({ onOpenSos(true) }, contentPadding=PaddingValues(horizontal=6.dp)) {
                    Text("Practice",color=colors.onSurface, fontWeight=FontWeight.Bold)
                }
            }
            Text(if (circle.isEmpty()) "Add someone to your circle to receive SOS alerts. You can practice now."
                else "Alert your circle if you feel unsafe. Practice without sending an alert.",
                style=MaterialTheme.typography.bodyMedium)
            Button({ onOpenSos(false) },Modifier.fillMaxWidth().heightIn(min=54.dp),
                shape=RoundedCornerShape(18.dp),elevation=actionDepth(),
                colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFB91F37),contentColor=Color.White)) {
                Icon(Iconsax.Outline.Danger,null,Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("Open SOS",style=MaterialTheme.typography.titleMedium)
            }
        }
    }

    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Emergency help",style=MaterialTheme.typography.titleMedium)
        Text("For emergency services, call 112. SOS only alerts your circle.",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:112"))) }
                    .onFailure { Toast.makeText(context,"Couldn’t open the dialer. Call 112 directly.",Toast.LENGTH_LONG).show() }
            },Modifier.weight(1f).heightIn(min=52.dp),contentPadding=PaddingValues(8.dp)) {
                Icon(Iconsax.Outline.Call,null,Modifier.size(19.dp),tint=colors.error)
                Spacer(Modifier.width(8.dp))
                Text("Call 112",color=colors.onSurface)
            }
            OutlinedButton({openWhatsApp(context)},Modifier.weight(1f).heightIn(min=52.dp),contentPadding=PaddingValues(8.dp)) {
                Icon(Iconsax.Outline.Message,null,Modifier.size(19.dp),tint=WithFamTheme.colors.statusLive)
                Spacer(Modifier.width(8.dp))
                Text("WhatsApp",color=colors.onSurface)
            }
        }
    }
    HorizontalDivider(color=colors.outlineVariant)
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Emergency contacts",style=MaterialTheme.typography.titleMedium)
        ContactStack(circle,saved,onContacts)
    }
}

@Composable
internal fun ContactStack(circle: List<Person>, saved: List<TrustedContact>, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val people = circle + saved.filter { contact ->
        circle.none { it.phone?.let(::internationalNumber) == contact.phone }
    }.map { Person(it.phone,it.name) }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel="Manage emergency contacts",onClick=open)
        .padding(vertical=6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy((-11).dp),verticalAlignment=Alignment.CenterVertically) {
            people.take(4).forEachIndexed { i,person ->
                Avatar(person,listOf(Ink,Color(0xFF24675F),Color(0xFF91465C),Color(0xFF545380))[i],52.dp)
            }
            if (people.size>4) Surface(shape=CircleShape,color=colors.surfaceVariant,border=BorderStroke(2.dp,colors.surface)) {
                Box(Modifier.size(52.dp),contentAlignment=Alignment.Center) { Text("+${people.size-4}") }
            }
            Box(Modifier.size(52.dp).background(colors.surface,CircleShape).padding(2.dp).background(Coral,CircleShape),contentAlignment=Alignment.Center) {
                Icon(Iconsax.Outline.Add,"Add or manage contacts",Modifier.size(26.dp),tint=Ink)
            }
        }
        Text(if (people.isEmpty()) "Add an emergency contact" else "${circle.size} in your circle  ·  ${saved.size} saved on this phone",
            color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
    }
}
