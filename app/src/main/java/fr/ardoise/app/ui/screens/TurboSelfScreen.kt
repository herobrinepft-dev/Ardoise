package fr.ardoise.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.CanteenCards
import fr.ardoise.app.data.TurboSelf
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val TsRed = Color(0xFFE11D48)
private val TsDeep = Color(0xFF9F1239)
private val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
private val histFmt = DateTimeFormatter.ofPattern("EEE d MMM · HH:mm", Locale.FRENCH)

@Composable
fun TurboSelfScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by TurboSelf.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        TurboSelf.attach(ctx)
        if (TurboSelf.state.value !is TurboSelf.State.Ready && TurboSelf.isConnected(ctx)) TurboSelf.refresh(ctx)
    }

    val snap = when (val s = state) {
        is TurboSelf.State.Ready -> s.data
        is TurboSelf.State.Loading -> s.previous
        is TurboSelf.State.Failed -> s.previous
        TurboSelf.State.Disconnected -> null
    }
    val connected = state != TurboSelf.State.Disconnected

    Page(
        title = "TurboSelf", onBack = nav.pop,
        subtitle = if (connected) snap?.school?.name ?: "Ta cantine" else "Ta cantine dans Ardoise",
        refreshing = state is TurboSelf.State.Loading && snap != null,
        onRefresh = if (connected) ({ scope.launch { TurboSelf.refresh(ctx) } }) else null,
    ) {
        if (!connected) ConnectForm(demo = vm.isDemo)
        else if (snap == null) {
            when (val s = state) {
                is TurboSelf.State.Failed -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(Icons.Rounded.CloudOff, "TurboSelf ne répond pas", s.message)
                    Button(onClick = { scope.launch { TurboSelf.refresh(ctx) } }) { Text("Réessayer") }
                    TextButton(onClick = { TurboSelf.disconnect(ctx) }) { Text("Déconnecter TurboSelf") }
                }
                else -> Column(Modifier.padding(16.dp)) { SkeletonList(4, 90.dp) }
            }
        } else Dashboard(snap, state, nav)
    }
}

// ======================= Connection =======================

@Composable
private fun ConnectForm(demo: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun go() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try { TurboSelf.connect(ctx, user, pass, demo) } catch (e: TurboSelf.TsException) { error = e.message } finally { busy = false }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(TsRed, TsDeep))).padding(22.dp),
            ) {
                Column {
                    Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Restaurant, null, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Connecte TurboSelf", color = Color.White, fontWeight = FontWeight.Black, fontSize = 24.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ton solde, tes réservations de repas, ton historique et ton QR code du self, directement dans Ardoise.",
                        color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        if (demo) item {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Mode démo", fontWeight = FontWeight.Bold)
                    Text("Essaie TurboSelf avec un compte fictif : aucune connexion n'est faite.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { go() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Essayer avec le compte démo") }
                }
            }
        } else {
            item {
                OutlinedTextField(
                    user, { user = it; error = null }, label = { Text("Identifiant TurboSelf") }, placeholder = { Text("Souvent ton adresse e-mail") },
                    leadingIcon = { Icon(Icons.Rounded.Person, null) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    pass, { pass = it; error = null }, label = { Text("Mot de passe") },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null) }, singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { show = !show }) {
                            Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Masquer" else "Afficher")
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (user.isNotBlank() && pass.isNotEmpty()) go() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                AnimatedVisibility(error != null) {
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { go() }, enabled = !busy && user.isNotBlank() && pass.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = TsRed, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text("Se connecter", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Shield, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Ce sont les identifiants de l'appli ou du site TurboSelf de ta cantine, pas ceux d'École Directe. Ils sont envoyés uniquement à TurboSelf et gardés chiffrés sur ce téléphone. Ardoise n'est pas affiliée à TurboSelf.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ======================= Dashboard =======================

@Composable
private fun Dashboard(snap: TurboSelf.Snapshot, state: TurboSelf.State, nav: Nav) {
    val ctx = LocalContext.current
    var week by rememberSaveable { mutableIntStateOf(0) }
    var confirmLogout by remember { mutableStateOf(false) }
    var showAllHistory by rememberSaveable { mutableStateOf(false) }
    val weeks by TurboSelf.weeks.collectAsStateWithLifecycle()
    LaunchedEffect(week) { TurboSelf.loadWeek(ctx, week) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        (state as? TurboSelf.State.Failed)?.let { f ->
            item {
                AppCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        val at = java.time.Instant.ofEpochMilli(snap.updated).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                        Text("${f.message} Dernières données : ${at.ago()}.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item { BalanceCard(snap) }
        snap.school?.message?.takeIf { it.isNotBlank() }?.let { msg ->
            item {
                Row(Modifier.padding(top = 14.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Campaign, null, Modifier.size(18.dp), tint = TsRed)
                    Spacer(Modifier.width(8.dp))
                    Text(msg.trim(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Card shortcut
        if (snap.host.cardNumber.isNotBlank()) item {
            Spacer(Modifier.height(14.dp))
            AppCard(Modifier.fillMaxWidth()) {
                ListRow(
                    Icons.Rounded.QrCode2, "Mon QR code du self", "À présenter à la borne, en luminosité maximale",
                    onClick = {
                        CanteenCards.load(ctx)
                        val card = CanteenCards.list.value.firstOrNull { it.number == snap.host.cardNumber }
                        if (card != null) nav.push("canteen:${card.id}") else nav.push("canteen")
                    },
                    trailing = { ChevronRight() },
                )
            }
        }

        // Bookings
        item {
            SectionTitle("Réservations")
            if (!snap.host.canBook) {
                Text(
                    "Ton établissement n'autorise pas la réservation en ligne pour ton compte.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Cette semaine", 1 to "Prochaine", 2 to "Dans 2 sem.").forEach { (o, label) ->
                    FilterChip(selected = week == o, onClick = { week = o }, label = { Text(label, maxLines = 1) })
                }
            }
        }
        item { WeekCard(week, weeks[week], snap.host.lunchPrice, enabled = snap.host.canBook) }

        // History
        if (snap.history.isNotEmpty()) {
            item { SectionTitle("Historique") }
            item {
                AppCard(Modifier.fillMaxWidth()) {
                    val list = if (showAllHistory) snap.history else snap.history.take(6)
                    list.forEachIndexed { i, m ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        MovementRow(m)
                    }
                    if (snap.history.size > 6) TextButton(onClick = { showAllHistory = !showAllHistory }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (showAllHistory) "Voir moins" else "Voir tout l'historique (${snap.history.size})")
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(20.dp))
            OutlinedButton(onClick = { confirmLogout = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null); Spacer(Modifier.width(8.dp)); Text("Déconnecter TurboSelf")
            }
            Text(
                "Données de TurboSelf, lues avec ton compte. Ardoise n'est pas affiliée à TurboSelf : en cas de doute, l'appli officielle fait foi.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp),
            )
        }
    }

    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("Déconnecter TurboSelf ?") },
        text = { Text("Ton identifiant et ton mot de passe TurboSelf seront effacés de ce téléphone. Ta carte reste dans « Cartes de cantine ».") },
        confirmButton = { TextButton(onClick = { TurboSelf.disconnect(ctx); confirmLogout = false }) { Text("Déconnecter") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Annuler") } },
    )
}

@Composable
private fun BalanceCard(snap: TurboSelf.Snapshot) {
    val main = snap.mainBalance
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(TsRed, TsDeep))).padding(22.dp),
    ) {
        Box(Modifier.size(200.dp).offset(x = 190.dp, y = (-100).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)))
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(snap.host.fullName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (snap.host.division.isNotBlank()) Text(
                    snap.host.division, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(main?.label?.uppercase() ?: "SOLDE", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text(
                main?.let { TurboSelf.euros(it.cents) } ?: "—", color = Color.White, fontWeight = FontWeight.Black, fontSize = 44.sp,
            )
            val meals = snap.mealsLeft
            val lines = buildList {
                if (meals != null) add(if (meals == 0) "Plus assez pour un repas" else if (meals == 1) "≈ 1 repas restant" else "≈ $meals repas restants")
                if (snap.host.lunchPrice > 0) add("Repas à ${TurboSelf.euros(snap.host.lunchPrice)}")
            }
            if (lines.isNotEmpty()) Text(lines.joinToString(" · "), color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)
            main?.estimatedCents?.takeIf { it != main.cents }?.let { est ->
                Spacer(Modifier.height(8.dp))
                Text(
                    "Après tes réservations : ${TurboSelf.euros(est)}", color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (meals != null && meals <= 3) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, null, Modifier.size(16.dp), tint = Color(0xFFFDE68A))
                    Spacer(Modifier.width(6.dp))
                    Text("Pense à recharger ton compte", color = Color(0xFFFDE68A), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            snap.balances.drop(1).forEach { b ->
                Spacer(Modifier.height(6.dp))
                Text("${b.label} : ${TurboSelf.euros(b.cents)}", color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun WeekCard(offset: Int, load: TurboSelf.WeekLoad?, price: Int, enabled: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<LocalDate?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val w = load?.data
    AppCard(Modifier.fillMaxWidth()) {
        when {
            load == null || (load.loading && w == null) -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            load.error != null && w == null -> Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(load.error, textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { scope.launch { TurboSelf.loadWeek(ctx, offset, force = true) } }) { Text("Réessayer") }
            }
            w == null || w.days.isEmpty() -> Text(
                "Pas de réservation possible cette semaine (vacances ou self fermé).",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp),
            )
            else -> Column {
                val booked = w.days.count { it.booked > 0 }
                Text(
                    "Semaine du ${w.monday.format(dayFmt)} · $booked repas réservé${if (booked > 1) "s" else ""}" + (if (price > 0 && booked > 0) " (${TurboSelf.euros(price * w.days.sumOf { it.booked })})" else "") + (if (w.terminal.isNotBlank()) " · ${w.terminal}" else ""),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                )
                w.days.forEach { d ->
                    val today = d.date == LocalDate.now()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                                .background(if (d.booked > 0) TsRed else MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.FRENCH).replaceFirstChar(Char::uppercase).removeSuffix("."),
                                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    color = if (d.booked > 0) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text("${d.date.dayOfMonth}", fontSize = 16.sp, fontWeight = FontWeight.Black, color = if (d.booked > 0) Color.White else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                when { d.booked > 1 -> "${d.booked} repas réservés"; d.booked == 1 -> "Repas réservé"; else -> "Pas de repas" } + if (today) " · aujourd'hui" else "",
                                fontWeight = if (d.booked > 0) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            val sub = d.message.ifBlank { if (!d.canBook) "Réservation fermée" else "" }
                            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (pending == d.date) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else Switch(
                            checked = d.booked > 0, enabled = enabled && d.canBook && pending == null,
                            colors = SwitchDefaults.colors(checkedTrackColor = TsRed),
                            onCheckedChange = { on ->
                                pending = d.date; error = null
                                scope.launch {
                                    try { TurboSelf.book(ctx, offset, d, if (on) 1 else 0) }
                                    catch (e: TurboSelf.TsException) { error = e.message }
                                    finally { pending = null }
                                }
                            },
                        )
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp)) }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun MovementRow(m: TurboSelf.Movement) {
    val credit = m.cents > 0
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(if (credit) Color(0xFF10B981).copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (credit) Icons.Rounded.AddCard else if (m.label.contains("caf", true)) Icons.Rounded.LocalCafe else Icons.Rounded.Restaurant, null,
                Modifier.size(18.dp), tint = if (credit) Color(0xFF059669) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(m.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            m.date?.let { Text(it.format(histFmt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(
            (if (credit) "+" else "") + TurboSelf.euros(m.cents), fontWeight = FontWeight.Bold,
            color = if (credit) Color(0xFF059669) else MaterialTheme.colorScheme.onSurface,
        )
    }
}
