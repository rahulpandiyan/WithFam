package app.withfam.mobile

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*

internal enum class PreferencePage(val title: String) {
    Home("Settings"), Account("Personal details"), Sharing("Location sharing"),
    Rides("Ride settings"), Permissions("App permissions"), Device("Phone status"), Contacts("Emergency contacts")
}

@Composable
internal fun SettingsButton(open: () -> Unit, floating: Boolean = false) {
    Surface(onClick=open,shape=CircleShape,color=MaterialTheme.colorScheme.surface,
        shadowElevation=if(floating) 4.dp else 1.dp) {
        Icon(Iconsax.Outline.Setting2,"Settings",Modifier.padding(12.dp).size(24.dp))
    }
}

@Composable
private fun PreferenceRow(icon: ImageVector, label: String, summary: String, action: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick=action).padding(vertical=12.dp),
        horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).background(c.primaryContainer,CircleShape),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(22.dp),tint=c.onPrimaryContainer)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(label,style=MaterialTheme.typography.titleSmall)
            Text(summary,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
        }
        Icon(Iconsax.Outline.ArrowRight2,null,Modifier.size(17.dp),tint=c.onSurfaceVariant)
    }
}

@Composable
internal fun SettingsScreen(
    m: FamilyModel,
    initial: PreferencePage,
    onPlaces: () -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeChange: (ThemeMode) -> Unit = {},
    close: () -> Unit,
) {
    var page by rememberSaveable(initial) { mutableStateOf(initial) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var accountParent by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val family = m.family
    fun back() {
        if(accountParent) { accountParent=false; page=PreferencePage.Account }
        else if (page == initial) close() else page = initial
    }
    var reviewSharing by rememberSaveable { mutableStateOf(false) }
    if (reviewSharing || page==PreferencePage.Permissions) {
        PermissionSetup(sharing=reviewSharing) {
            if (reviewSharing) reviewSharing=false else back()
        }
        return
    }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize(), color = colors.surface, contentColor = colors.onSurface) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(Modifier.fillMaxWidth().background(if(WithFamTheme.isDark) colors.surfaceVariant else Color(0xFFFFE6DE))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal=8.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(::back) { Icon(Iconsax.Outline.ArrowLeft2,"Back",Modifier.size(24.dp),tint=colors.onSurface) }
                Text(page.title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=colors.onSurface)
                if(page==PreferencePage.Home) Signature(Modifier.width(110.dp),WithFamTheme.isDark)
            }
            Column(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .verticalScroll(key(page) { rememberScrollState() }).navigationBarsPadding().padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(if(page==PreferencePage.Home) 0.dp else 14.dp)) {
                m.error?.let { Text(it,color=colors.error) }
                m.notice?.let { Text(it,color=colors.onSurfaceVariant) }
                when (page) {
                    PreferencePage.Home -> {
                        Row(Modifier.fillMaxWidth().clickable { page=PreferencePage.Account }.padding(bottom=20.dp,top=4.dp),
                            horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Avatar(Person("self",m.name.orEmpty(),photo=family?.photo),Ink,62.dp)
                            Column(Modifier.weight(1f)) {
                                Text(m.name.orEmpty(),style=MaterialTheme.typography.titleMedium)
                                Text("Personal details",style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
                            }
                            Icon(Iconsax.Outline.ArrowRight2,null,Modifier.size(17.dp))
                        }
                        HorizontalDivider()
                        Text("Your circle",Modifier.padding(top=18.dp,bottom=4.dp),style=MaterialTheme.typography.titleMedium)
                        PreferenceRow(Iconsax.Outline.Location,"Location sharing","Choose who sees your location and battery") { page=PreferencePage.Sharing }
                        PreferenceRow(Iconsax.Outline.Map,"Saved places","Home, work and other places you share",onPlaces)
                        PreferenceRow(Iconsax.Outline.Car,"Ride settings","Automatic checks and travel labels") { page=PreferencePage.Rides }
                        PreferenceRow(Iconsax.Outline.Call,"Emergency contacts","Manage numbers for calls and WhatsApp") { page=PreferencePage.Contacts }
                        HorizontalDivider()
                        Text("This phone",Modifier.padding(top=18.dp,bottom=4.dp),style=MaterialTheme.typography.titleMedium,color=colors.onSurface)
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Appearance", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                            CircleTabs(
                                labels = ThemeMode.entries.map { it.label },
                                selected = ThemeMode.entries.indexOf(themeMode).coerceAtLeast(0),
                                select = { idx -> onThemeChange(ThemeMode.entries[idx]) },
                            )
                            Text(
                                when (themeMode) {
                                    ThemeMode.SYSTEM -> "Matches your phone’s light or dark setting."
                                    ThemeMode.LIGHT -> "Always use light mode."
                                    ThemeMode.DARK -> "Always use dark mode."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        PreferenceRow(Iconsax.Outline.Notification,"Notifications","Choose which alerts this phone receives") {
                            val intent=Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)
                            if(intent.resolveActivity(context.packageManager)!=null) context.startActivity(intent)
                            else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+context.packageName)))
                        }
                        PreferenceRow(Iconsax.Outline.Gps,"App permissions","Location, alerts, activity and battery") { page=PreferencePage.Permissions }
                        PreferenceRow(Iconsax.Outline.ShieldTick,"Phone status","Check what may be slowing updates") { page=PreferencePage.Device }
                        HorizontalDivider()
                        PreferenceRow(Iconsax.Outline.Logout,"Sign out","Review sharing before you leave") { page=PreferencePage.Account; confirm=true }
                        Text("WithFam " + BuildConfig.VERSION_NAME,Modifier.padding(vertical=20.dp),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    }
                    PreferencePage.Account -> {
                        Text(m.name.orEmpty(),style=MaterialTheme.typography.headlineMedium)
                        if (family != null) PhotoSettings(m,family)
                        HorizontalDivider()
                        Text("Sign-in email",style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                        CheckInApi.auth.currentUser?.email?.let { Text(it,style=MaterialTheme.typography.bodyMedium) }
                        if(family?.id!=null) {
                            Text("Family calls",style=MaterialTheme.typography.titleMedium)
                            Text("Your circle can call this number even when location sharing is off.",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            CircleNumber(m,family.myPhone.orEmpty())
                        }
                        HorizontalDivider()
                        Text("Sign out",style=MaterialTheme.typography.titleMedium)
                        val allowed=family!=null && family.grants.isEmpty() && LiveLocationService.active.isEmpty() && m.stop==null
                        if(!allowed) {
                            Text("To sign out, first stop sharing with everyone in your circle. You can turn sharing back on after you sign in.")
                            TextButton({confirm=false;accountParent=true;page=PreferencePage.Sharing}) { Text("Manage sharing",color=colors.secondary) }
                        }
                        if(allowed) OutlinedButton({confirm=true},enabled=!m.busy,modifier=Modifier.fillMaxWidth()) {
                            Icon(Iconsax.Outline.Logout,null,Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sign out",color=if(allowed) colors.error else colors.onSurfaceVariant)
                        }
                        if(confirm && allowed) AlertDialog(onDismissRequest={confirm=false},
                            title={ Text("Sign out on this phone?") },
                            text={ Text("You’ll stay in your circle. Sign in again to see your family map.") },
                            confirmButton={ TextButton({confirm=false;m.signOut()}) { Text("Sign out",color=colors.error) } },
                            dismissButton={ TextButton({confirm=false}) { Text("Cancel",color=colors.onSurface) } })
                    }
                    PreferencePage.Permissions -> Unit
                    PreferencePage.Sharing -> FamilyScreen(m,sharingOnly=true,onPermissions={reviewSharing=true})
                    PreferencePage.Device -> LocationHealthCard()
                    PreferencePage.Contacts -> EmergencyContacts(m.family?.people.orEmpty())
                    PreferencePage.Rides -> {
                        val prefs=remember(m.currentUid){ EncryptedCheckInQueueStore(context.applicationContext).preferences }
                        AutoRideSettings(family,prefs)
                    }
                }
            }
        }
    }
}

@Composable
private fun CircleNumber(m: FamilyModel, current:String) {
    var editing by rememberSaveable(current) { mutableStateOf(false) }
    var value by rememberSaveable(current) { mutableStateOf(current) }
    if (!editing) {
        PreferenceRow(Iconsax.Outline.Call,"Mobile number",current.ifBlank { "Add a number for family calls" }) {
            value=current
            editing=true
        }
        return
    }
    val valid = profilePhone(value)
    FamField(value,{value=it.take(20)},label={Text("Mobile number")},
        keyboardOptions=KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Phone),
        supportingText={Text("Include your country code. Your circle can call this number. Clear it to remove it.")},
        isError=value.isNotBlank() && valid==null)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        OutlinedButton({editing=false},Modifier.weight(1f),enabled=!m.busy) { Text("Cancel",color=MaterialTheme.colorScheme.onSurface) }
        Button({m.changeNumber(value)},Modifier.weight(1f),enabled=!m.busy && (valid ?: "")!=current && (valid!=null || value.isBlank()),
            elevation=actionDepth()) { Text(if(value.isBlank()) "Remove" else "Save") }
    }
}

@Composable
internal fun FamField(
    value:String, onValueChange:(String)->Unit, modifier:Modifier=Modifier.fillMaxWidth(),
    label:@Composable ()->Unit, singleLine:Boolean=true, isError:Boolean=false,
    keyboardOptions:KeyboardOptions=KeyboardOptions.Default,
    visualTransformation:VisualTransformation=VisualTransformation.None,
    trailingIcon:(@Composable ()->Unit)?=null, supportingText:(@Composable ()->Unit)?=null
) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(16.dp)
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        ProvideTextStyle(MaterialTheme.typography.titleSmall, label)
        TextField(value,onValueChange,Modifier.fillMaxWidth(),singleLine=singleLine,isError=isError,
            shape=shape,textStyle=MaterialTheme.typography.bodyMedium,
            keyboardOptions=keyboardOptions,visualTransformation=visualTransformation,trailingIcon=trailingIcon,
            colors=TextFieldDefaults.colors(
                focusedContainerColor=c.primaryContainer.copy(alpha=.55f),unfocusedContainerColor=c.surfaceVariant,
                focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,
                errorIndicatorColor=Color.Transparent,errorContainerColor=c.errorContainer,cursorColor=c.secondary))
        if(supportingText!=null) CompositionLocalProvider(LocalContentColor provides if(isError) c.error else c.onSurfaceVariant) {
            ProvideTextStyle(MaterialTheme.typography.bodySmall,supportingText)
        }
    }
}

@Composable
internal fun actionDepth() = ButtonDefaults.buttonElevation(defaultElevation=3.dp,pressedElevation=0.dp,
    focusedElevation=3.dp,hoveredElevation=4.dp,disabledElevation=0.dp)
