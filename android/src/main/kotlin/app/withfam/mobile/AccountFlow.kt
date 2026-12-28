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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Modifier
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
    fun go(next: Stage) {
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
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        if (welcomeDark) listOf(
                            androidx.compose.ui.graphics.Color(0xFF1E1422),
                            colors.surface,
                            colors.surface,
                        ) else listOf(
                            androidx.compose.ui.graphics.Color(0xFFFFF5F6),
                            androidx.compose.ui.graphics.Color(0xFFFFF9F4),
                            colors.surface,
                        )
                    )
                )
                .systemBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Sleek centered brand mark
                Image(
                    painterResource(if (welcomeDark) R.drawable.withfam_dark else R.drawable.withfam),
                    contentDescription = "WithFam",
                    modifier = Modifier.width(142.dp).padding(top = 6.dp),
                )

                Spacer(Modifier.weight(1f))

                // Custom 3D Coral Pop editorial hero illustration
                Surface(
                    shape = RoundedCornerShape(34.dp),
                    shadowElevation = if (welcomeDark) 16.dp else 10.dp,
                    color = androidx.compose.ui.graphics.Color(0xFFFFF5F6),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp)
                        .aspectRatio(1f),
                ) {
                    Image(
                        painterResource(R.drawable.wf_hero_welcome),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(Modifier.weight(1f))

                // Bold, modern, minimal headline + 1-line value prop
                Text(
                    "Your people,\none live map.",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                        fontSize = 36.sp,
                        lineHeight = 41.sp,
                        letterSpacing = (-0.8).sp,
                    ),
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Arrival alerts, silent SOS, and private sharing — built for family peace of mind.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )

                Spacer(Modifier.height(28.dp))

                // Flagship 3D claymorphism pill CTA
                ClayButton(
                    label = "Get started",
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { Icon(Iconsax.Outline.ArrowRight2, null, Modifier.size(19.dp), tint = app.withfam.mobile.ui.Ink) },
                    onClick = { go(Stage.Path) },
                )
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = {
                        if (signup) m.toggleAuth()
                        go(Stage.Account)
                    },
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text(
                        "Already have an account? ",
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Sign in",
                        color = colors.onSurface,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        return
    }
    Scaffold(containerColor = colors.surface) { pad ->
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            app.withfam.mobile.ui.WithFamTheme.colors.heroStart,colors.surface,colors.surface)))
            .padding(pad).imePadding()
            .verticalScroll(scroll).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                Image(painterResource(if(WithFamTheme.isDark) R.drawable.withfam_dark else R.drawable.withfam),
                    "WithFam",Modifier.width(148.dp))
                if(!setup && stage != Stage.Welcome) IconButton(::back,Modifier.align(Alignment.CenterStart),enabled = !m.busy) {
                    Icon(Iconsax.Outline.ArrowLeft2,"Back",Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            m.error?.let { Text(it,color=colors.error) }
            m.notice?.let { Surface(color=colors.primaryContainer,shape=MaterialTheme.shapes.medium) { Text(it,Modifier.padding(16.dp)) } }
            if (m.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (setup) {
                CircleSetup(m)
                return@Column
            }
            val reset = stage == Stage.Reset
            Text(when {
                stage == Stage.Path -> "How are you joining?"
                reset -> "Reset your password"
                signup -> "Create your account"
                else -> "Welcome back"
            },Modifier.fillMaxWidth(),style=MaterialTheme.typography.headlineMedium)
            if (stage == Stage.Path) {
                Text("Everyone in your circle shares location together automatically. Pause anytime.",color=colors.onSurfaceVariant)
                listOf(false,true).forEach { invited ->
                    Surface(onClick={
                        m.joinFirst = invited
                        if (!signup) m.toggleAuth()
                        go(Stage.Account)
                    },shape=MaterialTheme.shapes.large,color=colors.surface,shadowElevation=2.dp) {
                        Row(Modifier.fillMaxWidth().padding(20.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            Image(painterResource(if(invited) R.drawable.wf_invite else R.drawable.place_3d_home),null,Modifier.size(54.dp))
                            Column {
                                Text(if(invited) "I have an invitation" else "Start a circle",style=MaterialTheme.typography.titleMedium)
                                Text(if(invited) "Enter your code after sign-in" else "Invite your family after sign-in",style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                TextButton({ if(signup) m.toggleAuth(); go(Stage.Account) }) { Text("Sign in instead",color=colors.onSurface) }
                return@Column
            }
            if (reset) Text("Enter your account email to request a password reset link.")
            if (!reset) {
                GoogleAccess(m)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(Modifier.weight(1f))
                    Text("or use email",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    HorizontalDivider(Modifier.weight(1f))
                }
            }
            if (signup) FamField(alias,{alias=it.take(32)},label={Text("Your name")},singleLine=true)
            FamField(email,{email=it},Modifier.fillMaxWidth(),label={Text("Email address")},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email))
            val valid=android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
            if(reset) {
                Primary("Send reset link",valid && !m.busy) { m.resetPassword(email.trim()) }
                TextButton(::back,enabled=!m.busy) { Text("Back to sign in",color=colors.onSurface) }
                return@Column
            }
            FamField(password,{password=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Password")},
                visualTransformation=if(reveal) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                trailingIcon={ TextButton({reveal=!reveal}) { Text(if(reveal) "Hide" else "Show",color=colors.onSurface) } })
            if(signup) {
                Text("Use 6 or more characters. Check your email to verify your account.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(adult,{adult=it})
                    Text("I’m 18 or older. I understand that people I choose can see my shared location.",style=MaterialTheme.typography.bodyMedium)
                }
            } else TextButton({go(Stage.Reset)},enabled=!m.busy,modifier=Modifier.align(Alignment.End)) {
                Text("Forgot password?",color=colors.onSurface)
            }
            Primary(if(signup) "Create account" else "Sign in",!m.busy && valid && password.length>=6 && (!signup || adult && alias.isNotBlank())) {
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
    Text(if(join) "Join your circle" else "Name your circle",style=MaterialTheme.typography.headlineMedium)
    Text("You’ll appear as ${m.name}. Members can call your number even when you’re not sharing your location.",color=MaterialTheme.colorScheme.onSurfaceVariant)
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
        Primary("Join circle", ready && normalized != null) { normalized?.let { m.join(it, validNumber) } }
    } else {
        FamField(title,{title=it.take(48)},Modifier.fillMaxWidth(),label={Text("Circle name")},singleLine=true)
        Primary("Create circle",ready && title.isNotBlank()) { m.create(title.trim(), validNumber) }
    }
    TextButton({m.joinFirst=!join;m.clearError()},enabled=canNavigate) {
        Text(if(join) "Create a circle instead" else "I have an invitation",color=MaterialTheme.colorScheme.onSurface)
    }
    OutlinedButton(m::signOut,enabled=canNavigate) { Text("Sign out",color=MaterialTheme.colorScheme.onSurface) }
}
