package fr.ardoise.app.ui.screens

import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.ardoise.app.data.QcmQuestion
import fr.ardoise.app.ui.LoginUi

@Composable
fun LoginScreen(
    ui: LoginUi,
    qcm: QcmQuestion?,
    onLogin: (String, String, Boolean) -> Unit,
    onDemo: () -> Unit = {},
    onAnswer: (fr.ardoise.app.data.QcmOption) -> Unit,
    onCancelQcm: () -> Unit,
    otherProfiles: List<fr.ardoise.app.data.Profiles.Profile> = emptyList(),
    onSwitchProfile: (String) -> Unit = {},
    onPronote: (url: String, user: String, pass: String, remember: Boolean, pin: String?) -> Unit = { _, _, _, _, _ -> },
    onPronoteQr: (qr: String, code: String, remember: Boolean, pin: String?) -> Unit = { _, _, _, _ -> },
    onClearError: () -> Unit = {},
) {
    var pronote by rememberSaveable { mutableStateOf(false) }
    if (pronote) {
        PronoteLoginDialog(ui, onDismiss = { pronote = false; onClearError() }, onPassword = onPronote, onQr = onPronoteQr)
    }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var remember by rememberSaveable { mutableStateOf(true) }
    var showPass by rememberSaveable { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(cs.primaryContainer, cs.background, cs.background))
        )
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .systemBarsPadding().imePadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(56.dp))
            // Easter egg: tap the logo 5 times for a barrel roll.
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val spin = remember { androidx.compose.animation.core.Animatable(0f) }
            val scope = rememberCoroutineScope()
            var logoTaps by remember { mutableIntStateOf(0) }
            Box(
                Modifier.size(88.dp)
                    .graphicsLayer { rotationZ = spin.value; val k = 1f + 0.15f * kotlin.math.sin(Math.toRadians(spin.value / 2.0)).toFloat(); scaleX = k; scaleY = k }
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(cs.primary, cs.tertiary)))
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (++logoTaps >= 5 && !spin.isRunning) {
                            logoTaps = 0
                            fr.ardoise.app.data.EasterEggs.find(ctx, fr.ardoise.app.data.EasterEggs.Egg.LOGO, celebrate = false)
                            scope.launch {
                                spin.snapTo(0f)
                                spin.animateTo(720f, androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                                spin.snapTo(0f)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoStories, null, tint = Color.White, modifier = Modifier.size(44.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("Ardoise", style = MaterialTheme.typography.displaySmall)
            Text(
                "Votre vie scolaire, en plus simple.",
                style = MaterialTheme.typography.bodyLarge,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(36.dp))

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = cs.surfaceContainerLowest,
                tonalElevation = 1.dp,
                shadowElevation = if (fr.ardoise.app.ui.theme.LocalGlass.current) 0.dp else 2.dp,
                border = if (fr.ardoise.app.ui.theme.LocalGlass.current) fr.ardoise.app.ui.components.glassBorder() else null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Connexion", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Utilisez vos identifiants École Directe.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(18.dp))
                    OutlinedTextField(
                        value = user, onValueChange = { user = it },
                        label = { Text("Identifiant") },
                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !ui.loading,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it },
                        label = { Text("Mot de passe") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                        trailingIcon = {
                            IconButton(onClick = { showPass = !showPass }) {
                                Icon(
                                    if (showPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    if (showPass) "Masquer" else "Afficher",
                                )
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onLogin(user, pass, remember) }),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !ui.loading,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { remember = !remember }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Rester connecté", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Identifiants chiffrés sur cet appareil",
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            )
                        }
                        Switch(checked = remember, onCheckedChange = { remember = it })
                    }

                    AnimatedVisibility(ui.error != null) {
                        Surface(
                            color = cs.errorContainer, shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ErrorOutline, null, tint = cs.onErrorContainer)
                                Spacer(Modifier.width(10.dp))
                                Text(ui.error.orEmpty(), color = cs.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { onLogin(user, pass, remember) },
                        enabled = !ui.loading,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                    ) {
                        if (ui.loading) {
                            CircularProgressIndicator(
                                Modifier.size(22.dp), strokeWidth = 2.5.dp, color = cs.onPrimary,
                            )
                        } else {
                            Text("Se connecter", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onDemo,
                        enabled = !ui.loading,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(Icons.Rounded.Explore, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Découvrir sans compte", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        "Mode démo avec un élève et des données fictifs : aucune connexion à École Directe.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = cs.outlineVariant)
                    TextButton(
                        onClick = { onClearError(); pronote = true },
                        enabled = !ui.loading,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ton établissement utilise Pronote ?", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }

            if (otherProfiles.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text("Comptes enregistrés", style = MaterialTheme.typography.titleSmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
                otherProfiles.forEach { p ->
                    Surface(
                        onClick = { onSwitchProfile(p.id) }, shape = RoundedCornerShape(18.dp),
                        color = cs.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProfileBadge(p, 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.title, style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.Login, null, tint = cs.primary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Rounded.Shield, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Application indépendante et non officielle. Vos identifiants sont envoyés uniquement " +
                        "aux serveurs d'École Directe et ne sont jamais partagés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (qcm != null) QcmDialog(qcm, ui.loading, onAnswer, onCancelQcm)
}

@Composable
private fun QcmDialog(
    q: QcmQuestion,
    loading: Boolean,
    onAnswer: (fr.ardoise.app.data.QcmOption) -> Unit,
    onCancel: () -> Unit,
) {
    var selected by remember(q) { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = { if (!loading) onCancel() },
        icon = { Icon(Icons.Rounded.VerifiedUser, null) },
        title = { Text("Vérification de sécurité", textAlign = TextAlign.Center) },
        text = {
            Column {
                Text(
                    "Nouvel appareil détecté. Répondez à la question pour confirmer votre identité.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(q.question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    q.options.forEachIndexed { i, opt ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .selectable(selected == i, role = Role.RadioButton) { selected = i }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == i, onClick = { selected = i })
                            Text(opt.label.trim(), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { selected?.let { onAnswer(q.options[it]) } },
                enabled = selected != null && !loading,
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("Valider")
            }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !loading) { Text("Annuler") } },
    )
}
