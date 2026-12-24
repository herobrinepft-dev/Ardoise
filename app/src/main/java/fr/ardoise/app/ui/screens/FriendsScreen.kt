package fr.ardoise.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Friends
import fr.ardoise.app.data.Lesson
import fr.ardoise.app.data.Social
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.mondayOf
import fr.ardoise.app.ui.theme.subjectColor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FriendColors = listOf(
    Color(0xFFF472B6), Color(0xFF38BDF8), Color(0xFF34D399), Color(0xFFFBBF24),
    Color(0xFFA78BFA), Color(0xFFFB923C), Color(0xFF2DD4BF), Color(0xFFF87171),
)

fun friendColor(color: Int) = FriendColors[Math.floorMod(color, FriendColors.size)]
fun friendColor(f: Friends.Friend) = friendColor(f.color)

@Composable
fun FriendDot(name: String, color: Int, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(friendColor(color)).border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(name.take(1).uppercase().ifBlank { "?" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.45f).sp) }
}

@Composable
fun FriendDot(f: Friends.Friend, size: Dp) = FriendDot(f.name, f.color, size)

private val dayFmt = DateTimeFormatter.ofPattern("EEE d", Locale.FRANCE)
private const val CODE_CHARS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

/** Keeps only valid code characters and shows them as XXXX-XXXX. */
private fun formatCodeInput(raw: String): String {
    val c = raw.uppercase().filter { it in CODE_CHARS }.take(8)
    return if (c.length > 4) c.substring(0, 4) + "-" + c.substring(4) else c
}

@Composable
fun FriendsScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val friends by vm.friends.collectAsStateWithLifecycle()
    val ui by vm.friendsUi.collectAsStateWithLifecycle()
    val pendingCode by vm.pendingFriendCode.collectAsStateWithLifecycle()
    var codeField by remember { mutableStateOf(TextFieldValue("")) }
    var confirmNewCode by remember { mutableStateOf(false) }
    var editProfile by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.reloadFriends(); vm.refreshFriends() }
    LaunchedEffect(pendingCode) {
        pendingCode?.let { val f = formatCodeInput(it); codeField = TextFieldValue(f, TextRange(f.length)); vm.pendingFriendCode.value = null }
    }
    val profile = ui.profile

    Page(
        title = "Mes potes", subtitle = "Ajoute tes amis avec leur code", onBack = nav.pop,
        actions = {
            if (profile != null && ui.setup) IconButton(onClick = { vm.refreshFriends() }, enabled = !ui.loading) { Icon(Icons.Rounded.Refresh, "Actualiser") }
        },
    ) {
        when {
            !Social.configured -> EmptyState(Icons.Rounded.CloudOff, "Serveur Ardoise non configuré", "Cette version de l'application n'est reliée à aucun serveur : les amis sont indisponibles.")
            vm.socialBlockedByDemo -> EmptyState(Icons.Rounded.Groups, "Les amis nécessitent un vrai compte", "En mode démo, aucun compte en ligne n'est créé. Connecte-toi avec ton compte École Directe pour ajouter tes amis.")
            profile == null || !ui.setup -> SocialOnboarding(vm, ui.busy, ui.error)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (ui.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
                ui.error?.let { e -> item { StatusBanner(e, false, 0) { vm.refreshFriends() } } }
                item { MyCodeCard(profile!!, onNewCode = { confirmNewCode = true }) }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Ajouter un ami", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            val valid = codeField.text.length == 9
                            OutlinedTextField(
                                value = codeField,
                                onValueChange = { v -> val f = formatCodeInput(v.text); codeField = TextFieldValue(f, TextRange(f.length)) },
                                placeholder = { Text("K7P2-9QXM") }, singleLine = true, shape = RoundedCornerShape(14.dp),
                                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 20.sp, letterSpacing = 2.sp),
                                leadingIcon = { Icon(Icons.Rounded.PersonAdd, null) },
                                trailingIcon = {
                                    IconButton(onClick = {
                                        val clip = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                                        Friends.extractCode(clip)?.let { val f = formatCodeInput(it); codeField = TextFieldValue(f, TextRange(f.length)) }
                                    }) { Icon(Icons.Rounded.ContentPaste, "Coller") }
                                },
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { if (valid) { vm.addFriend(codeField.text); codeField = TextFieldValue("") } }),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { vm.addFriend(codeField.text); codeField = TextFieldValue("") },
                                enabled = valid && !ui.busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                            ) {
                                if (ui.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else { Icon(Icons.Rounded.Send, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Envoyer la demande") }
                            }
                        }
                    }
                }

                if (ui.incoming.isNotEmpty()) {
                    item { SectionTitle("Demandes reçues · ${ui.incoming.size}") }
                    items(ui.incoming, key = { "in" + it.id }) { r ->
                        AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                FriendDot(r.person.name, r.person.color, 44.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.person.name.ifBlank { "Quelqu'un" }, style = MaterialTheme.typography.titleMedium)
                                    Text(listOf(r.person.className, "veut devenir ton ami·e").filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.acceptRequest(r) }, enabled = !ui.busy, modifier = Modifier.weight(1f)) { Text("Accepter") }
                                OutlinedButton(onClick = { vm.declineRequest(r) }, enabled = !ui.busy, modifier = Modifier.weight(1f)) { Text("Refuser") }
                            }
                        }
                    }
                }
                if (ui.outgoing.isNotEmpty()) {
                    item { SectionTitle("Demandes envoyées") }
                    items(ui.outgoing, key = { "out" + it.id }) { r ->
                        AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                FriendDot(r.person.name, r.person.color, 40.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.person.name.ifBlank { "En attente" }, style = MaterialTheme.typography.titleMedium)
                                    Text("En attente de sa réponse", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { vm.cancelRequest(r) }, enabled = !ui.busy) { Text("Annuler") }
                            }
                        }
                    }
                }

                item { SectionTitle("Mes potes · ${friends.size}") }
                if (friends.isEmpty()) item {
                    EmptyState(
                        Icons.Rounded.Groups, "Aucun pote pour l'instant",
                        "Partage ton code ou saisis celui d'un ami : une fois la demande acceptée, vous verrez vos cours en commun, vos permanences et vos créneaux libres.",
                    )
                }
                items(friends, key = { it.id }) { f -> FriendRow(vm, f) { nav.push("friend:${f.id}") } }

                item { SectionTitle("Mon partage") }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        ListRow(Icons.Rounded.Badge, profile.displayName.ifBlank { "Choisis ton nom affiché" },
                            listOf(profile.className.ifBlank { "Classe masquée" }, "nom vu par tes amis").joinToString(" · "), onClick = { editProfile = true })
                    }
                }
                item { ShareSettings(vm, ui.shareUploadedAt) }
                item {
                    Text(
                        "🔒 Ton emploi du temps n'est visible que par tes amis acceptés, jusqu'à la date choisie. " +
                            "Le serveur Ardoise ne reçoit ni tes identifiants École Directe, ni tes notes, ni tes messages.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    )
                }
            }
        }
    }

    if (confirmNewCode) AlertDialog(
        onDismissRequest = { confirmNewCode = false },
        icon = { Icon(Icons.Rounded.Autorenew, null) },
        title = { Text("Changer de code ?") },
        text = { Text("Ton code actuel ne fonctionnera plus. Tes amis actuels restent tes amis.") },
        confirmButton = { TextButton(onClick = { confirmNewCode = false; vm.regenerateCode() }) { Text("Nouveau code") } },
        dismissButton = { TextButton(onClick = { confirmNewCode = false }) { Text("Annuler") } },
    )
    if (editProfile && profile != null && ui.setup) ProfileDialog(vm, profile.displayName, profile.className.isNotBlank(), "Enregistrer", onDismiss = { editProfile = false }) { n, c ->
        vm.renameSocial(n, c); editProfile = false
    }
}

@Composable
private fun SocialOnboarding(vm: AppViewModel, busy: Boolean, error: String?) {
    val default = remember { vm.student?.firstName?.lowercase()?.replaceFirstChar(Char::titlecase).orEmpty() }
    var name by remember { mutableStateOf(default) }
    var shareClass by remember { mutableStateOf(true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("👋", fontSize = 40.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Ton code d'ami", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ardoise va te créer un code unique (par exemple K7P2-9QXM). Donne-le à tes amis, ou saisis le leur : " +
                            "une fois la demande acceptée, vous voyez vos cours en commun et vos créneaux libres.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        name, { name = it.take(30) }, label = { Text("Nom affiché") }, singleLine = true,
                        supportingText = { Text("C'est ce que verront tes amis. Ton prénom suffit.") },
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                    )
                    vm.student?.className?.takeIf { it.isNotBlank() }?.let { cls ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { shareClass = !shareClass }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(shareClass, { shareClass = it })
                            Text("Afficher ma classe ($cls)", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { vm.setupSocial(name, shareClass) }, enabled = name.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Créer mon code d'ami")
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "🔒 Seuls ton nom affiché, ta classe (si tu le veux) et l'emploi du temps que tu choisis de partager sont envoyés au serveur Ardoise. Jamais tes identifiants, tes notes ou tes messages.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MyCodeCard(profile: Social.Profile, onNewCode: () -> Unit) {
    val ctx = LocalContext.current
    var showQr by remember { mutableStateOf(false) }
    if (showQr) InviteQrDialog(profile.friendCode) { showQr = false }
    Surface(
        shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Mon code d'ami", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(
                    profile.friendCode, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = 3.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Code Ardoise", profile.friendCode))
                    android.widget.Toast.makeText(ctx, "Code copié", android.widget.Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Copier") }
                Button(onClick = {
                    val link = Friends.linkFor(profile.friendCode)
                    val text = "Ajoute-moi sur Ardoise 👋 Touche ce lien pour m'ajouter en ami : $link\n\n(ou entre mon code ${profile.friendCode} dans Mes potes)"
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_TITLE, "Rejoins-moi sur Ardoise")
                    ctx.startActivity(Intent.createChooser(send, "Partager mon lien d'ami"))
                }) { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Partager") }
                IconButton(onClick = { showQr = true }) { Icon(Icons.Rounded.QrCode2, "QR code d'invitation", tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                IconButton(onClick = onNewCode) { Icon(Icons.Rounded.Autorenew, "Changer de code", tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        }
    }
}

@Composable
private fun ProfileDialog(vm: AppViewModel, name0: String, class0: Boolean, confirm: String, onDismiss: () -> Unit, onSave: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf(name0) }
    var shareClass by remember { mutableStateOf(class0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Badge, null) },
        title = { Text("Ce que voient tes amis") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(30) }, label = { Text("Nom affiché") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                vm.student?.className?.takeIf { it.isNotBlank() }?.let { cls ->
                    Row(Modifier.fillMaxWidth().clickable { shareClass = !shareClass }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(shareClass, { shareClass = it }); Text("Afficher ma classe ($cls)")
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(name, shareClass) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun ShareSettings(vm: AppViewModel, uploadedAt: Long) {
    var share by remember { mutableStateOf(vm.myShare()) }
    fun change(s: Friends.MyShare) { share = s; vm.saveShare(s) }
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Informations partagées avec tes amis", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = true, onClick = {}, label = { Text("Matières et horaires") }, enabled = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = share.includeRooms, onClick = { change(share.copy(includeRooms = !share.includeRooms)) }, label = { Text("Salles") })
                FilterChip(selected = share.includeTeachers, onClick = { change(share.copy(includeTeachers = !share.includeTeachers)) }, label = { Text("Professeurs") })
            }
            Spacer(Modifier.height(10.dp))
            Text("Durée du partage", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            val opts = listOf(1 to "1 semaine", 2 to "2 semaines", 4 to "1 mois")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (w, l) ->
                    SegmentedButton(selected = share.weeks == w, onClick = { change(share.copy(weeks = w)) }, shape = SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mettre le partage en pause", style = MaterialTheme.typography.bodyLarge)
                    Text("Tes amis ne voient plus ton emploi du temps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = share.paused, onCheckedChange = { change(share.copy(paused = it)) })
            }
            if (!share.paused && uploadedAt > 0) Text(
                "Publié ${formatMillis(uploadedAt)} · mis à jour automatiquement",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun FriendRow(vm: AppViewModel, f: Friends.Friend, onClick: () -> Unit) {
    val weeks by vm.weeks.collectAsStateWithLifecycle()
    val mine = remember(weeks) { weeks.values.flatMap { it.data.orEmpty() } }
    val weekCommon = remember(mine, f) {
        val monday = mondayOf(LocalDate.now())
        mine.filter { !it.start.toLocalDate().isBefore(LocalDate.now()) && it.start.toLocalDate().isBefore(monday.plusWeeks(1)) }
            .count { Friends.commonWith(it, listOf(f)).isNotEmpty() }
    }
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            FriendDot(f, 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.name, style = MaterialTheme.typography.titleMedium)
                    if (f.hidden) { Spacer(Modifier.width(6.dp)); Tag("Masqué", MaterialTheme.colorScheme.outline) }
                }
                Text(
                    when {
                        f.expired -> "Ne partage pas son emploi du temps en ce moment"
                        weekCommon > 0 -> "$weekCommon cours en commun cette semaine"
                        else -> f.className.ifBlank { "Planning partagé" }
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                f.expires?.takeIf { !f.expired }?.let {
                    Text("Partagé jusqu'au ${it.format(DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ChevronRight()
        }
    }
}

@Composable
fun FriendDetailScreen(vm: AppViewModel, nav: Nav, id: String) {
    val friends by vm.friends.collectAsStateWithLifecycle()
    val f = friends.firstOrNull { it.id == id } ?: run { LaunchedEffect(Unit) { vm.reloadFriends() }; return }
    val weeks by vm.weeks.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    LaunchedEffect(Unit) { vm.loadWeek(mondayOf(today)); vm.loadWeek(mondayOf(today).plusWeeks(1)) }
    val mine: List<Lesson> = remember(weeks) { weeks.values.flatMap { it.data.orEmpty() } }
    val days = remember(f, mine) {
        (0L..20L).map { today.plusDays(it) }.filter { d ->
            d.dayOfWeek != DayOfWeek.SUNDAY && (f.lessons.any { it.start.toLocalDate() == d } || mine.any { it.start.toLocalDate() == d })
        }.take(10)
    }
    var day by remember { mutableStateOf(days.firstOrNull() ?: today) }
    val cmp = remember(day, mine, f) { Friends.compare(mine, f, day) }
    var confirmRemove by remember { mutableStateOf(false) }
    val color = friendColor(f)

    Page(title = f.name, subtitle = f.className.ifBlank { null }, onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(days) { d ->
                        val c = remember(d, mine, f) { Friends.compare(mine, f, d) }
                        FilterChip(
                            selected = d == day, onClick = { day = d },
                            label = { Text(if (d == today) "Auj." else d.format(dayFmt).cap()) },
                            trailingIcon = if (c.common.isNotEmpty()) ({ Badge(containerColor = color) { Text("${c.common.size}") } }) else null,
                        )
                    }
                }
            }
            if (f.expired) item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        "${f.name} ne partage pas son emploi du temps en ce moment (partage en pause ou expiré). Vos cours en commun réapparaîtront dès qu'il ou elle le republiera.",
                        Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            item { SectionTitle("Cours en commun") }
            if (cmp.common.isEmpty()) item { Text("Aucun cours ensemble ce jour-là.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp)) }
            items(cmp.common) { (l, _) ->
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(subjectColor(l.subjectCode, l.color)))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(l.subject.lowercase().cap(), style = MaterialTheme.typography.titleMedium)
                            Text("${l.start.hm()} – ${l.end.hm()}${if (l.room.isNotBlank()) " · ${l.room}" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Tag("Avec ${f.name}", color)
                    }
                }
            }
            item { SectionTitle("Permanences et créneaux libres") }
            if (cmp.slots.isEmpty()) item { Text("Pas de trou en commun ce jour-là.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp)) }
            items(cmp.slots) { s ->
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ListRow(
                        when (s.kind) { Friends.SlotKind.LUNCH -> Icons.Rounded.Restaurant; Friends.SlotKind.STUDY -> Icons.Rounded.MenuBook; Friends.SlotKind.FREE -> Icons.Rounded.WbSunny },
                        s.kind.label, "${s.start.hm()} – ${s.end.hm()} · ${minutesLabel(s.minutes)}", tint = color,
                    )
                }
            }
            item { SectionTitle("Son planning") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    if (cmp.theirs.isEmpty()) Text("Pas cours (ou non partagé).", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    cmp.theirs.forEach { o ->
                        val together = cmp.common.any { it.second == o }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(o.start.hm(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
                            Column(Modifier.weight(1f)) {
                                Text(o.subject.lowercase().cap(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf("jusqu'à ${o.end.hm()}", o.room, o.teacher).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (together) Icon(Icons.Rounded.Groups, "Ensemble", tint = color)
                        }
                    }
                }
            }
            item { SectionTitle("Partage") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    ListRow(
                        if (f.hidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        if (f.hidden) "Afficher dans mon agenda" else "Masquer de mon agenda",
                        "Sans supprimer ${f.name}",
                        onClick = { vm.setFriendHidden(f.id, !f.hidden) },
                    )
                    ListRow(
                        Icons.Rounded.PersonRemove, "Retirer ${f.name}",
                        "Vous ne verrez plus vos emplois du temps", tint = MaterialTheme.colorScheme.error,
                        onClick = { confirmRemove = true },
                    )
                }
            }
        }
    }
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        icon = { Icon(Icons.Rounded.PersonRemove, null) },
        title = { Text("Retirer ${f.name} ?") },
        text = {
            Text("${f.name} ne verra plus ton emploi du temps et tu ne verras plus le sien. Vous pourrez vous ajouter à nouveau plus tard avec vos codes.")
        },
        confirmButton = {
            Button(onClick = { vm.removeFriend(f.id); confirmRemove = false; nav.pop() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Retirer") }
        },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Annuler") } },
    )
}


/** Big QR code of the invitation link: a friend scans it with the camera and lands on the app (or the website). */
@Composable
private fun InviteQrDialog(code: String, onDismiss: () -> Unit) {
    val link = Friends.linkFor(code)
    val qr = remember(link) { runCatching { fr.ardoise.app.data.CanteenCards.encode(link, fr.ardoise.app.data.CanteenCards.Format.QR, 720, 720) }.getOrNull() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scanne pour m'ajouter") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (qr != null) androidx.compose.foundation.Image(
                    qr.asImageBitmap(), "QR code de mon lien d'ami",
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(10.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = 2.sp)
                Text(
                    "Ton ami ouvre l'appareil photo de son téléphone et vise ce code : Ardoise s'ouvre (ou le site, s'il ne l'a pas encore).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
