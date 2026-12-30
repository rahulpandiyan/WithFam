package app.withfam.mobile

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.ui.Coral
import app.withfam.mobile.ui.Ink
import app.withfam.mobile.ui.WithFamTheme
import io.github.rabehx.iconsax.Iconsax
import io.github.rabehx.iconsax.outline.ArrowLeft2
import io.github.rabehx.iconsax.outline.Copy
import io.github.rabehx.iconsax.outline.Share
import kotlinx.coroutines.delay

private enum class InviteStep {
    Who,
    Code,
}

private val INVITE_RELATIONS = listOf(
    "Mom",
    "Dad",
    "Son / Daughter",
    "Grandparent",
    "Wife / Husband",
    "Brother / Sister",
    "Other",
)

@Composable
internal fun InviteScreen(
    m: FamilyModel,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    val isDark = WithFamTheme.isDark
    val context = LocalContext.current
    val family = m.family
    val circleName = family?.name.orEmpty().ifBlank { "Family" }

    var step by rememberSaveable { mutableStateOf(if (m.invite != null) InviteStep.Code else InviteStep.Who) }
    var selectedRole by rememberSaveable { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }

    fun closeScreen() {
        m.invite = null
        m.clearError()
        onClose()
    }

    fun goBack() {
        if (step == InviteStep.Code && m.invite != null) {
            m.invite = null
            m.clearError()
            step = InviteStep.Who
        } else {
            closeScreen()
        }
    }

    fun createFor(role: String?) {
        selectedRole = role
        m.clearError()
        m.invite = null
        step = InviteStep.Code
        m.generate()
    }

    BackHandler { goBack() }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.surface,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
        ) {
            // Clean header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = ::goBack) {
                    Icon(Iconsax.Outline.ArrowLeft2, "Back", Modifier.size(24.dp), tint = colors.onSurface)
                }
                Text(
                    if (step == InviteStep.Who) "Invite family" else "Share invitation",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                )
            }

            AnimatedContent(
                targetState = step,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "inviteStep",
            ) { currentStep ->
                when (currentStep) {
                    InviteStep.Who -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 22.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Coral.copy(alpha = if (isDark) 0.16f else 0.10f),
                                        modifier = Modifier.size(84.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Image(
                                                painter = painterResource(R.drawable.wf_invite),
                                                contentDescription = null,
                                                modifier = Modifier.size(54.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        "Who are you inviting?",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = colors.onSurface,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        "Choose their relation to personalize the invite for $circleName.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }

                                // Clean 2-column selection cards + full-width final option
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    val pairs = INVITE_RELATIONS.dropLast(1).chunked(2)
                                    pairs.forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            rowItems.forEach { role ->
                                                RelationCard(
                                                    label = role,
                                                    enabled = !m.busy,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { createFor(role) },
                                                )
                                            }
                                        }
                                    }
                                    RelationCard(
                                        label = INVITE_RELATIONS.last(),
                                        enabled = !m.busy,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { createFor(INVITE_RELATIONS.last()) },
                                    )
                                }
                            }

                            // Bottom pinned skip action
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 22.dp, vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { createFor(null) },
                                    enabled = !m.busy,
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                ) {
                                    Text(
                                        "Skip, I just need the code",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.onSurface,
                                    )
                                }
                                Text(
                                    "One person per code · Valid for 7 days",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    InviteStep.Code -> {
                        val rawCode = m.invite
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 22.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            when {
                                rawCode == null && m.busy -> {
                                    Spacer(Modifier.height(80.dp))
                                    CircularProgressIndicator(color = Coral)
                                    Text(
                                        "Creating invite code…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                    )
                                }

                                rawCode == null -> {
                                    Spacer(Modifier.height(60.dp))
                                    Text(
                                        m.error ?: "Couldn’t create an invite code right now.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.error,
                                        textAlign = TextAlign.Center,
                                    )
                                    Primary("Try again", !m.busy) { createFor(selectedRole) }
                                    TextButton(onClick = { step = InviteStep.Who }) {
                                        Text("Choose another relation", color = colors.onSurfaceVariant)
                                    }
                                }

                                else -> {
                                    val displayCode = InviteCodes.formatDisplayCode(rawCode)
                                    val qrPayload = InviteCodes.qrPayload(rawCode)
                                    val qrBitmap = remember(qrPayload) {
                                        InviteCodes.generateQrBitmap(qrPayload, sizePx = 640)?.asImageBitmap()
                                    }

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (!selectedRole.isNullOrBlank()) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Coral.copy(alpha = if (isDark) 0.22f else 0.14f),
                                            ) {
                                                Text(
                                                    "Invite for $selectedRole",
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (isDark) Color(0xFFFFB0B8) else Color(0xFFB3263E),
                                                )
                                            }
                                        }
                                        Text(
                                            "Join $circleName",
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = colors.onSurface,
                                            textAlign = TextAlign.Center,
                                        )
                                        Text(
                                            "Ask them to scan this QR code or enter the code below.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                        )
                                    }

                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(28.dp),
                                        color = colors.surfaceContainerLow,
                                        border = BorderStroke(1.dp, wfColors.glassBorder),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 26.dp, horizontal = 20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(18.dp),
                                        ) {
                                            if (qrBitmap != null) {
                                                Surface(
                                                    shape = RoundedCornerShape(24.dp),
                                                    color = Color.White,
                                                    shadowElevation = 3.dp,
                                                ) {
                                                    Image(
                                                        bitmap = qrBitmap,
                                                        contentDescription = "Invitation QR code",
                                                        modifier = Modifier.size(216.dp).padding(12.dp),
                                                    )
                                                }
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(18.dp),
                                                color = colors.surface,
                                                border = BorderStroke(1.dp, wfColors.glassBorder),
                                            ) {
                                                SelectionContainer {
                                                    Text(
                                                        displayCode,
                                                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                                        style = MaterialTheme.typography.headlineMedium.copy(
                                                            fontWeight = FontWeight.ExtraBold,
                                                            letterSpacing = 4.sp,
                                                        ),
                                                        color = colors.onSurface,
                                                    )
                                                }
                                            }
                                            Text(
                                                "Single-use code · Valid for 7 days",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant,
                                            )
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        ClayButton(
                                            label = "Share invite",
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                            trailingIcon = {
                                                Icon(Iconsax.Outline.Share, null, Modifier.size(19.dp), tint = Ink)
                                            },
                                            onClick = {
                                                val greeting = when (selectedRole) {
                                                    "Mom" -> "Hi Mom! Join my WithFam circle ($circleName)."
                                                    "Dad" -> "Hi Dad! Join my WithFam circle ($circleName)."
                                                    null, "", "Other" -> "Join my WithFam circle ($circleName)!"
                                                    else -> "Join my WithFam circle ($circleName) — invited as $selectedRole."
                                                }
                                                val share = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, "$greeting\nUse invite code: $displayCode")
                                                }
                                                runCatching {
                                                    context.startActivity(Intent.createChooser(share, "Share invite code"))
                                                }
                                            },
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                cm?.setPrimaryClip(android.content.ClipData.newPlainText("WithFam invite", displayCode))
                                                copied = true
                                            },
                                            shape = CircleShape,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                        ) {
                                            Icon(Iconsax.Outline.Copy, null, Modifier.size(18.dp), tint = colors.onSurface)
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                if (copied) "Copied!" else "Copy code",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = colors.onSurface,
                                            )
                                        }
                                        TextButton(
                                            onClick = ::closeScreen,
                                            modifier = Modifier.align(Alignment.CenterHorizontally),
                                        ) {
                                            Text("Done", color = colors.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RelationCard(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val wfColors = WithFamTheme.colors
    Surface(
        modifier = modifier
            .heightIn(min = 60.dp)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, wfColors.glassBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
        }
    }
}
