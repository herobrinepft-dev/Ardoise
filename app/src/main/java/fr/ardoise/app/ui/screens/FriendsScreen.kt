package fr.ardoise.app.ui.screens

import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import fr.ardoise.app.data.Friends
import fr.ardoise.app.data.Lesson
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.mondayOf
import fr.ardoise.app.ui.theme.subjectColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FriendColors = listOf(
    Color(0xFFF472B6), Color(0xFF38BDF8), Color(0xFF34D399), Color(0xFFFBBF24),
    Color(0xFFA78BFA), Color(0xFFFB923C), Color(0xFF2DD4BF), Color(0xFFF87171),
)

fun friendColor(f: Friends.Friend) = FriendColors[Math.floorMod(f.color, FriendColors.size)]

@Composable
fun FriendDot(f: Friends.Friend, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(friendColor(f)).border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(f.name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.45f).sp) }
}

private fun qr(text: String, size: Int = 720): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 1))
    val px = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}

private val dayFmt = DateTimeFormatter.ofPattern("EEE d", Locale.FRANCE)

@Composable
fun FriendsScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val friends by vm.friends.collectAsStateWithLifecycle()
    val importResult by vm.friendImport.collectAsStateWithLifecycle()
    var share by remember { mutableStateOf(vm.myShare()) }
    var showQr by remember { mutableStateOf<Boolean?>(null) }   // value = "request" flag
    var paste by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Friends.Friend?>(null) }
    LaunchedEffect(Unit) { vm.reloadFriends() }

    fun scan() {
        val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(ctx, opts).startScan()
            .addOnSuccessListener { b -> b.rawValue?.let { vm.importFriend(it) } }
            .addOnFailureListener { vm.friendImport.value = Friends.ImportResult.Refused("Scanner indisponible : ${it.message ?: "Google Play Services requis"}") }
    }

    val requests = friends.filter { it.isRequest }
    val accepted = friends.filter { !it.isRequest }

    Page(title = "Mes potes", subtitle = "Ton emploi du temps, partagé comme tu veux", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigAction(Icons.Rounded.QrCode2, "Mon code", Modifier.weight(1f), enabled = !share.paused) { showQr = true }
                    BigAction(Icons.Rounded.QrCodeScanner, "Scanner", Modifier.weight(1f)) { scan() }
                    BigAction(Icons.Rounded.ContentPaste, "Coller", Modifier.weight(1f)) { paste = true }
                }
            }
            item { SectionTitle("Mon partage") }
            item { ShareSettings(share) { share = it; vm.saveShare(it) } }

            if (requests.isNotEmpty()) {
                item { SectionTitle("Demandes d'amis") }
                items(requests, key = { "r" + it.id }) { f ->
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            FriendDot(f, 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, style = MaterialTheme.typography.titleMedium)
                                Text("${f.className.ifBlank { "Classe inconnue" }} · veut partager vos plannings", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.acceptFriend(f.id); vm.markSharedBack(f.id); showQr = false }, modifier = Modifier.weight(1f)) { Text("Accepter") }
                            OutlinedButton(onClick = { vm.removeFriend(f.id) }, modifier = Modifier.weight(1f)) { Text("Refuser") }
                        }
                    }
                }
            }

            item { SectionTitle("Mes potes · ${accepted.size}") }
            if (accepted.isEmpty()) item {
                EmptyState(
                    Icons.Rounded.Groups, "Aucun pote pour l'instant",
                    "Montre ton code à un ami ou scanne le sien : vous verrez vos cours en commun, vos permanences et vos créneaux libres.",
                )
            }
            items(accepted, key = { it.id }) { f -> FriendRow(vm, f) { nav.push("friend:${f.id}") } }
            item {
                Text(
                    "🔒 Aucun serveur : ton emploi du temps passe uniquement par le code que tu montres ou envoies. " +
                        "Chaque partage expire automatiquement, et la personne ne reçoit que ce que tu as choisi (matières, horaires, et si tu veux salles et profs).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }
        }
    }

    showQr?.let { request -> QrDialog(vm, share, request) { showQr = null } }

    if (paste) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        var text by remember { mutableStateOf(cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty().let { if (Friends.extractCode(it) != null) it else "" }) }
        AlertDialog(
            onDismissRequest = { paste = false },
            icon = { Icon(Icons.Rounded.ContentPaste, null) },
            title = { Text("Ajouter avec un code") },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, placeholder = { Text("ARD1:… ou ardoise://ami/…") },
                    minLines = 3, maxLines = 6, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = { Button(onClick = { vm.importFriend(text); paste = false }, enabled = text.isNotBlank()) { Text("Ajouter") } },
            dismissButton = { TextButton(onClick = { paste = false }) { Text("Annuler") } },
        )
    }

    importResult?.let { r ->
        AlertDialog(
            onDismissRequest = { vm.friendImport.value = null },
            icon = { Icon(if (r is Friends.ImportResult.Added) Icons.Rounded.Celebration else Icons.Rounded.Block, null) },
            title = {
                Text(
                    when (r) {
                        is Friends.ImportResult.Added -> if (r.wasKnown) "Planning de ${r.friend.name} mis à jour" else if (r.friend.isRequest) "Demande de ${r.friend.name}" else "${r.friend.name} ajouté·e !"
                        is Friends.ImportResult.Refused -> "Impossible d'ajouter"
                    }, textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    when (r) {
                        is Friends.ImportResult.Added -> buildString {
                            append("${r.friend.lessons.size} cours partagés, valables jusqu'au ${r.friend.expires.format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE))}.")
                            if (!r.friend.sharedBack) append("\n\nPartage ton emploi du temps en retour pour que ${r.friend.name} voie aussi vos moments en commun.")
                        }
                        is Friends.ImportResult.Refused -> r.reason
                    }
                )
            },
            confirmButton = {
                if (r is Friends.ImportResult.Added && !r.friend.sharedBack) {
                    Button(onClick = {
                        vm.friendImport.value = null
                        if (r.friend.isRequest) vm.acceptFriend(r.friend.id)
                        vm.markSharedBack(r.friend.id); showQr = false
                    }) { Text("Partager le mien") }
                } else Button(onClick = { vm.friendImport.value = null }) { Text("OK") }
            },
            dismissButton = {
                if (r is Friends.ImportResult.Added && !r.friend.sharedBack) TextButton(onClick = { vm.friendImport.value = null }) { Text("Plus tard") }
            },
        )
    }
}

@Composable
private fun BigAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (enabled) 1f else 0.4f), modifier = modifier,
    ) {
        Column(Modifier.padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun ShareSettings(share: Friends.MyShare, onChange: (Friends.MyShare) -> Unit) {
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            var name by remember { mutableStateOf(share.name) }
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(30); onChange(share.copy(name = name)) },
                label = { Text("Nom affiché") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Text("Qui peut voir ton emploi du temps ?", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Friends.Audience.entries.forEach { a ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(share.copy(audience = a)) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = share.audience == a, onClick = { onChange(share.copy(audience = a)) })
                    Column {
                        Text(a.label, style = MaterialTheme.typography.bodyLarge)
                        Text(a.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Informations partagées", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = true, onClick = {}, label = { Text("Matières et horaires") }, enabled = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = share.includeRooms, onClick = { onChange(share.copy(includeRooms = !share.includeRooms)) }, label = { Text("Salles") })
                FilterChip(selected = share.includeTeachers, onClick = { onChange(share.copy(includeTeachers = !share.includeTeachers)) }, label = { Text("Professeurs") })
            }
            Spacer(Modifier.height(10.dp))
            Text("Durée du partage", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            val opts = listOf(1 to "1 semaine", 2 to "2 semaines", 4 to "1 mois")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (w, l) ->
                    SegmentedButton(selected = share.weeks == w, onClick = { onChange(share.copy(weeks = w)) }, shape = SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(l) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mettre le partage en pause", style = MaterialTheme.typography.bodyLarge)
                    Text("Plus aucun nouveau code ne peut être généré", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = share.paused, onCheckedChange = { onChange(share.copy(paused = it)) })
            }
        }
    }
}

@Composable
private fun QrDialog(vm: AppViewModel, share: Friends.MyShare, request: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var code by remember { mutableStateOf<String?>(null) }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(share, request) {
        val c = vm.buildFriendCode(share, request)
        if (c == null) { error = "Emploi du temps indisponible."; return@LaunchedEffect }
        code = c
        bmp = withContext(Dispatchers.Default) { runCatching { qr(Friends.linkFor(c)) }.getOrNull() }
        if (bmp == null) error = "Trop de cours pour un QR code : réduis la durée du partage, ou envoie le lien."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (request) "Ajoute-moi !" else "Mon emploi du temps", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.size(260.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(12.dp), contentAlignment = Alignment.Center) {
                    val b = bmp
                    when {
                        b != null -> Image(b.asImageBitmap(), "QR code", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
                        error != null -> Text(error!!, color = Color.Black, textAlign = TextAlign.Center)
                        else -> CircularProgressIndicator()
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Ton ami·e scanne ce code dans Ardoise › Mes potes. " +
                        "${share.audience.label} · ${if (share.weeks == 4) "1 mois" else "${share.weeks} semaine${if (share.weeks > 1) "s" else ""}"}" +
                        (if (share.includeRooms) " · salles" else "") + (if (share.includeTeachers) " · profs" else ""),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(enabled = code != null, onClick = {
                val c = code ?: return@Button
                val text = "${share.name} partage son emploi du temps avec toi sur Ardoise 📅\n\n" +
                    "Ouvre ce lien sur ton téléphone :\n${Friends.linkFor(c)}\n\nOu colle ce code dans Ardoise › Mes potes :\n$c"
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Envoyer mon emploi du temps"))
            }) { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Envoyer le lien") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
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
                        f.expired -> "Partage expiré — demande-lui un nouveau code"
                        weekCommon > 0 -> "$weekCommon cours en commun cette semaine"
                        else -> f.className.ifBlank { "Planning partagé" }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (f.expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!f.expired) Text(
                    "Valable jusqu'au ${f.expires.format(DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE))}" + if (!f.sharedBack) " · tu ne lui as pas encore partagé le tien" else "",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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

    Page(title = f.name, subtitle = listOf(f.className, f.school).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }, onBack = nav.pop) {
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
                        "Supprime son planning de ton téléphone", tint = MaterialTheme.colorScheme.error,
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
            Text(
                "Son planning sera effacé de ton téléphone et ses anciens liens ne seront plus ajoutés automatiquement. " +
                    if (f.sharedBack) "Le planning que tu lui as envoyé expirera de lui-même à la fin de la durée choisie ; ne lui envoie simplement plus de nouveau code." else ""
            )
        },
        confirmButton = {
            Button(onClick = { vm.removeFriend(f.id); confirmRemove = false; nav.pop() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Retirer") }
        },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Annuler") } },
    )
}
