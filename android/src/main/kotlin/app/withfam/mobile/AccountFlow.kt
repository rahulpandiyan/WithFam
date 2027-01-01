package app.withfam.mobile

import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.*
import io.github.rabehx.iconsax.filled.*

import androidx.activity.compose.BackHandler
import app.withfam.mobile.ui.WithFamTheme
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID

private enum class Stage { Welcome, Path, Account, Reset }

@Composable
internal fun AccountFlow(m: FamilyModel) {
    var stage by rememberSaveable { mutableStateOf(Stage.Welcome) }
    var email by rememberSaveable { mutableStateOf("") }
    var alias by rememberSaveable { mutableStateOf("") }
    var adult by rememberSaveable { mutableStateOf(false) }
    var password by remember(stage,m.creating) { mutableStateOf("") }
    var reveal by remember(stage,m.creating) { mutableStateOf(false) }
    val signup = m.creating
    val setup = m.name != null
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    fun go(next: Stage) {
        focus.clearFocus()
        m.clearError()
        m.clearNotice()
        stage = next
    }
    fun back() {
        if (!m.busy) go(when {
            stage == Stage.Reset -> Stage.Account
            stage == Stage.Account && signup -> Stage.Path
            else -> Stage.Welcome
        })
    }
    BackHandler(!setup && stage != Stage.Welcome) { back() }
    val welcome = !setup && stage == Stage.Welcome
    val scroll = key(stage,setup,signup) { rememberScrollState() }
    LaunchedEffect(m.error,m.notice,signup) {
        if (m.error!=null || m.notice!=null) scroll.animateScrollTo(0)
    }
    val welcomeDark = WithFamTheme.isDark
    if (welcome) {
        val bg = colors.surface
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Crisp WithFam logo in clean open space above the illustration (zero overlap on any screen).
            Image(
                painterResource(if (welcomeDark) R.drawable.withfam_dark else R.drawable.withfam),
                contentDescription = "WithFam",
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(148.dp),
            )

            // Full-bleed edge-to-edge hero illustration filling the upper screen cleanly.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
            ) {
                Image(
                    painterResource(R.drawable.hero_almost_home),
                    contentDescription = "Coming home safely to family",
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (welcomeDark) {
                                Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                    .clip(RoundedCornerShape(28.dp))
                            } else Modifier
                        ),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                )
                // Soft blend at the bottom edge into the crisp white surface.
                if (!welcomeDark) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(36.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, bg),
                                ),
                            ),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(top = 8.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Your family,\none live map.",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                        fontSize = 34.sp,
                        lineHeight = 39.sp,
                        letterSpacing = (-0.8).sp,
                    ),
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "See who’s home, get arrival alerts and reach your family with SOS.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Spacer(Modifier.height(22.dp))
                ClayButton(
                    label = "Get started",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { go(Stage.Path) },
                )
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        if (signup) m.toggleAuth()
                        go(Stage.Account)
                    },
                    modifier = Modifier.heightIn(min = 46.dp),
                ) {
                    Text(
                        "Sign in to an existing account",
                        color = WithFamTheme.colors.placeAccent,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        return
    }
    Scaffold(containerColor = colors.surface) { pad ->
        Column(Modifier.fillMaxSize()
            .padding(pad).imePadding()
            .verticalScroll(scroll).padding(horizontal=22.dp,vertical=14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.CenterEnd) {
                Image(painterResource(if(WithFamTheme.isDark) R.drawable.withfam_dark else R.drawable.withfam),
                    "WithFam",Modifier.width(110.dp))
                if(!setup && stage != Stage.Welcome) IconButton(::back,Modifier.align(Alignment.CenterStart),enabled = !m.busy) {
                    Icon(Iconsax.Outline.ArrowLeft2,"Back",Modifier.size(24.dp))
                }
            }
            if (stage == Stage.Path && !setup) {
                Image(
                    painterResource(R.drawable.hero_almost_home),
                    null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(24.dp)),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                )
            }
            m.error?.let { Text(it,color=colors.error) }
            m.notice?.let { Surface(color=colors.primaryContainer,shape=MaterialTheme.shapes.medium) { Text(it,Modifier.padding(16.dp)) } }
            if (m.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (setup) {
                CircleSetup(m)
                return@Column
            }
            val reset = stage == Stage.Reset
            Text(when {
                stage == Stage.Path -> "Set up your circle"
                reset -> "Reset your password"
                signup -> "Create your account"
                else -> "Welcome back"
            },Modifier.fillMaxWidth(),style=MaterialTheme.typography.headlineMedium)
            if (stage == Stage.Path) {
                Text("Start a private family map or join one with an invitation code.",color=colors.onSurfaceVariant)
                listOf(false,true).forEach { invited ->
                    Surface(onClick={
                        m.joinFirst = invited
                        if (!signup) m.toggleAuth()
                        go(Stage.Account)
                    },shape=MaterialTheme.shapes.large,color=WithFamTheme.colors.cardSurface) {
                        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            Image(painterResource(if(invited) R.drawable.header_3d_invite else R.drawable.wf_home),null,Modifier.size(54.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if(invited) "I have an invitation" else "Start a circle",style=MaterialTheme.typography.titleMedium)
                                Text(if(invited) "Enter your code after sign-in" else "Invite your family after sign-in",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                TextButton({ if(signup) m.toggleAuth(); go(Stage.Account) }) { Text("Sign in instead",color=colors.onSurface) }
                return@Column
            }
            if (reset && m.notice == null) Text("We’ll email you a link to choose a new password.", Modifier.fillMaxWidth(),color=colors.onSurfaceVariant)
            if (!reset) {
                GoogleAccess(m)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(Modifier.weight(1f))
                    Text("or use email",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    HorizontalDivider(Modifier.weight(1f))
                }
            }
            if (signup && !reset) FamField(alias,{alias=it.take(32)},label={Text("Your name")},singleLine=true,
                keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Words, imeAction=ImeAction.Next))
            FamField(email,{email=it},Modifier.fillMaxWidth(),label={Text("Email address")},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email, imeAction=if(reset) ImeAction.Done else ImeAction.Next))
            val valid=android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
            if(reset) {
                Primary("Send reset link",valid && !m.busy) { m.resetPassword(email.trim()) }
                TextButton(::back,enabled=!m.busy) { Text("Back to sign in",color=colors.onSurface) }
                return@Column
            }
            var editingPassword by remember(signup) { mutableStateOf(false) }
            val imeHeight = WindowInsets.ime.getBottom(LocalDensity.current)
            LaunchedEffect(editingPassword, imeHeight) {
                if (editingPassword && imeHeight > 0) {
                    // Let the keyboard finish resizing the form before revealing the action.
                    kotlinx.coroutines.delay(100)
                    if (scroll.viewportSize > 0 && scroll.maxValue != Int.MAX_VALUE) {
                        scroll.animateScrollTo(minOf(scroll.maxValue, scroll.value + scroll.viewportSize / 2))
                    }
                }
            }
            FamField(password,{password=it},Modifier.fillMaxWidth().onFocusChanged { editingPassword = it.hasFocus },
                singleLine=true,label={Text("Password")},
                visualTransformation=if(reveal) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                trailingIcon={ TextButton({reveal=!reveal}) { Text(if(reveal) "Hide" else "Show",color=colors.onSurface) } })
            if(signup) {
                Text("Use at least 6 characters. We’ll email you a verification link.",style=MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(adult, enabled=!m.busy, role=Role.Checkbox) { adult=it }, verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Checkbox(adult,null)
                    Text("I’m 18 or older and understand that people I choose can see my shared location.",style=MaterialTheme.typography.bodyMedium)
                }
            } else TextButton({go(Stage.Reset)},enabled=!m.busy,modifier=Modifier.align(Alignment.End)) {
                Text("Forgot password?",color=colors.onSurface)
            }
            val actionLabel = when {
                m.busy && signup -> "Creating account…"
                m.busy -> "Signing in…"
                signup -> "Create account"
                else -> "Sign in"
            }
            Primary(actionLabel,!m.busy && valid && password.length>=6 && (!signup || adult && alias.isNotBlank())) {
                focus.clearFocus()
                m.authenticate(email.trim(),password,if(signup) alias.trim() else null)
                if (signup) password=""
            }
            TextButton({ if(signup) {m.toggleAuth();go(Stage.Account)} else go(Stage.Path) },enabled=!m.busy) {
                Text(if(signup) "I already have an account" else "Create an account",color=colors.onSurface)
            }
        }
    }
}

@Composable
internal fun CircleSetup(m: FamilyModel) {
    var title by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf(m.savedPhone() ?: "+91") }
    val join = m.joinFirst
    val validNumber = profilePhone(phone)
    val canNavigate = !m.busy && m.stop == null
    val ready = canNavigate && validNumber != null
    Image(painterResource(if(join) R.drawable.header_3d_invite else R.drawable.wf_home), null, Modifier.size(76.dp))
    Text(if(join) "Join your circle" else "Name your circle",Modifier.fillMaxWidth(),style=MaterialTheme.typography.headlineMedium)
    Text("Your circle will see your name, ${m.name}, and can call you even when sharing is paused.",color=MaterialTheme.colorScheme.onSurfaceVariant)
    FamField(
        phone,
        { phone = it.take(20) },
        Modifier.fillMaxWidth(),
        label = { Text("Your mobile number") },
        isError=phone.length>4 && validNumber==null,
        supportingText = { Text("Enter 10 digits for India or include your country code.") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
    )
    if (join) {
        val scanQr = rememberQrScanner(
            onCodeScanned = { scanned ->
                m.clearError()
                code = InviteCodes.formatDisplayCode(scanned)
            },
            onError = { msg -> m.googleError(msg) },
        )
        OutlinedButton(
            onClick = scanQr,
            enabled = canNavigate,
            shape = androidx.compose.foundation.shape.CircleShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Iconsax.Outline.ScanBarcode, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
                Text("Scan QR code", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        FamField(
            value = code,
            onValueChange = { input ->
                val cleaned = input.uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(36)
                code = if (cleaned.replace("-", "").length == 6) InviteCodes.formatDisplayCode(cleaned) else cleaned
                if (m.invitePreview != null) m.clearInvitePreview()
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("6-character invite code") },
            supportingText = { Text("Example: A7K-9M2 (or scan the QR on their phone)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        )
        val normalized = InviteCodes.normalizeInput(code)
        if (code.isNotBlank() && normalized == null) {
            Text("Enter a valid 6-character code (like A7K-9M2).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        val preview = m.invitePreview?.takeIf { normalized != null && it.code == normalized }
        if (preview != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "Joining ${preview.circleName}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        preview.createdByName?.let { "Invited by $it · Valid single-use code" }
                            ?: "Valid single-use invite code",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Primary("Join ${preview.circleName}", ready) { m.join(preview.code, validNumber) }
        } else {
            ClayOutlineButton(
                label = "Preview circle",
                enabled = canNavigate && normalized != null,
                modifier = Modifier.fillMaxWidth(),
                height = 48.dp,
                onClick = { normalized?.let { m.previewInvite(it) } },
            )
            Primary("Join circle", ready && normalized != null) { normalized?.let { m.join(it, validNumber) } }
        }
    } else {
        FamField(title,{title=it.take(48)},Modifier.fillMaxWidth(),label={Text("Circle name")},singleLine=true)
        Primary("Create circle",ready && title.isNotBlank()) { m.create(title.trim(), validNumber) }
    }
    TextButton({m.joinFirst=!join;m.clearError()},enabled=canNavigate) {
        Text(if(join) "Create a circle instead" else "I have an invitation",color=MaterialTheme.colorScheme.onSurface)
    }
    OutlinedButton(m::signOut,enabled=canNavigate) { Text("Sign out",color=MaterialTheme.colorScheme.onSurface) }
}
