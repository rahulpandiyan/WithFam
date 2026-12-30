package app.withfam.mobile

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.*
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*

internal enum class PreferencePage(val title: String) {
    Home("Settings"), Account("Personal details"),
    Rides("Crash detection"), Permissions("App permissions"), Contacts("Emergency contacts")
}

@Composable
internal fun SettingsButton(open: () -> Unit, floating: Boolean = false) {
    Surface(onClick=open,shape=CircleShape,color=WithFamTheme.colors.glassSurface,
        shadowElevation=if(floating) 3.dp else 1.dp) {
        Icon(Iconsax.Outline.Setting2,"Settings",Modifier.padding(12.dp).size(24.dp))
    }
}

@Composable
private fun PreferenceRow(icon: ImageVector, label: String, summary: String = "", action: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val signOut = icon == Iconsax.Outline.Logout
    val tint = if (signOut) c.error else WithFamTheme.colors.placeAccent
    Row(Modifier.fillMaxWidth().clickable(onClick = action).heightIn(min = 56.dp)
        .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(23.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(words(label), style = MaterialTheme.typography.titleSmall, color = if (signOut) tint else c.onSurface)
            if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun PreferenceGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 4.dp, top = 22.dp, bottom = 9.dp),
        style = MaterialTheme.typography.titleMedium)
    Surface(shape = MaterialTheme.shapes.large, color = WithFamTheme.colors.cardSurface) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun PreferenceDivider() {
    HorizontalDivider(Modifier.padding(start = 49.dp), color = MaterialTheme.colorScheme.outlineVariant)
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
            Row(Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(::back) { Icon(Iconsax.Outline.Add,"Back",Modifier.size(30.dp).rotate(45f),tint=colors.onSurface) }
                Text(words(page.title),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,color=colors.onSurface)
                if(page==PreferencePage.Home) Signature(Modifier.width(96.dp),WithFamTheme.isDark)
            }
            Column(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .verticalScroll(key(page) { rememberScrollState() }).navigationBarsPadding().padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(if(page==PreferencePage.Home) 0.dp else 14.dp)) {
                m.error?.let { Text(it,color=colors.error) }
                m.notice?.let { Text(it,color=colors.onSurfaceVariant) }
                when (page) {
                    PreferencePage.Home -> {
                        Row(Modifier.fillMaxWidth().clickable { page=PreferencePage.Account }.padding(bottom=0.dp,top=4.dp),
                            horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Avatar(Person("self",m.name.orEmpty(),photo=family?.photo),Ink,62.dp)
                            Column(Modifier.weight(1f)) {
                                Text(m.name.orEmpty(),style=MaterialTheme.typography.titleMedium)
                                Text(words("Edit personal details"),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            }
                        }
                        PreferenceGroup(words("Your circle")) {
                            PreferenceRow(Iconsax.Outline.Map, "Saved places", action = onPlaces)
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Car, "Crash detection") { page = PreferencePage.Rides }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Call, "Emergency contacts") { page = PreferencePage.Contacts }
                        }
                        TravelPreferences()
                        PreferenceGroup(words("This phone")) {
                            PreferenceRow(Iconsax.Outline.Notification, "Notifications") {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
                                else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName)))
                            }
                            PreferenceDivider()
                            PreferenceRow(Iconsax.Outline.Gps, "App permissions", "Location, activity and battery") {
                                page = PreferencePage.Permissions
                            }
                        }
                        Text(words("Appearance"), Modifier.padding(start = 4.dp, top = 22.dp, bottom = 9.dp),
                            style = MaterialTheme.typography.titleMedium)
                        CircleTabs(ThemeMode.entries.map { it.label }, ThemeMode.entries.indexOf(themeMode)) {
                            onThemeChange(ThemeMode.entries[it])
                        }
                        Spacer(Modifier.height(18.dp))
                        PreferenceRow(Iconsax.Outline.Logout, "Sign out") { confirm = true }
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
                        Text(words("Sign out"),style=MaterialTheme.typography.titleMedium)
                        OutlinedButton({confirm=true},enabled=!m.busy,modifier=Modifier.fillMaxWidth()) {
                            Icon(Iconsax.Outline.Logout,null,Modifier.size(20.dp),tint=colors.error)
                            Spacer(Modifier.width(8.dp))
                            Text(if(m.busy) "Signing out…" else "Sign out",color=colors.error)
                        }
                    }
                    PreferencePage.Permissions -> Unit
                    PreferencePage.Contacts -> EmergencyContacts(m.family?.people.orEmpty())
                    PreferencePage.Rides -> {
                        val prefs=remember(m.currentUid){ EncryptedCheckInQueueStore(context.applicationContext).preferences }
                        AutoRideSettings(family,prefs)
                    }
                }
            }
        }
        if(confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(words("Sign out?")) },
                text = { Text(words("Signing out stops location sharing from this phone. Your circle and saved places will stay in your account.")) },
                confirmButton = {
                    TextButton({ confirm = false; m.signOut() }, enabled = !m.busy) {
                        Text(words("Sign out"), color = colors.error)
                    }
                },
                dismissButton = {
                    TextButton({ confirm = false }) {
                        Text(words("Cancel"), color = colors.onSurface)
                    }
                },
            )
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
    FamField(value,{value=it.take(20)},label={Text(words("Mobile number"))},
        keyboardOptions=KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Phone),
        supportingText={Text("Include your country code. Your circle can call this number. Clear it to remove it.")},
        isError=value.isNotBlank() && valid==null)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        OutlinedButton({editing=false},Modifier.weight(1f),enabled=!m.busy) { Text(words("Cancel"),color=MaterialTheme.colorScheme.onSurface) }
        Button({m.changeNumber(value)},Modifier.weight(1f),enabled=!m.busy && (valid ?: "")!=current && (valid!=null || value.isBlank()),
            elevation=actionDepth()) { Text(if(value.isBlank()) "Remove" else "Save") }
    }
}

@Composable
internal fun FamField(
    value:String, onValueChange:(String)->Unit, modifier:Modifier=Modifier.fillMaxWidth(),
    label:@Composable ()->Unit, singleLine:Boolean=true, isError:Boolean=false, maxLines:Int=Int.MAX_VALUE,
    keyboardOptions:KeyboardOptions=KeyboardOptions.Default,
    keyboardActions:androidx.compose.foundation.text.KeyboardActions=androidx.compose.foundation.text.KeyboardActions.Default,
    visualTransformation:VisualTransformation=VisualTransformation.None,
    trailingIcon:(@Composable ()->Unit)?=null, supportingText:(@Composable ()->Unit)?=null
) {
    val c=MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        ProvideTextStyle(MaterialTheme.typography.titleSmall, label)
        TextField(value,onValueChange,Modifier.fillMaxWidth().border(
            if (focused) 1.5.dp else 1.dp,
            when { isError -> c.error; focused -> WithFamTheme.colors.placeAccent; else -> c.outlineVariant }, shape),
            interactionSource=interaction,singleLine=singleLine,maxLines=if(singleLine) 1 else maxLines,isError=isError,
            shape=shape,textStyle=MaterialTheme.typography.bodyMedium,
            keyboardOptions=keyboardOptions,keyboardActions=keyboardActions,visualTransformation=visualTransformation,trailingIcon=trailingIcon,
            colors=TextFieldDefaults.colors(
                focusedContainerColor=WithFamTheme.colors.cardSurface,unfocusedContainerColor=c.surfaceContainerLow,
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
