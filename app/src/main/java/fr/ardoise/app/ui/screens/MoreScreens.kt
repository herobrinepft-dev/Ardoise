package fr.ardoise.app.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.*
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.Session
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.theme.Accents
import fr.ardoise.app.ui.theme.LocalGradeColors
import fr.ardoise.app.ui.theme.NumberStyle

// ======================= More =======================

@Composable
fun MoreScreen(vm: AppViewModel, nav: Nav) {
    val session by vm.session.collectAsStateWithLifecycle()
    val account = (session as? Session.Ready)?.account ?: return
    val idx by vm.studentIndex.collectAsStateWithLifecycle()
    val student = account.students.getOrNull(idx)
    val photos by vm.photos.collectAsStateWithLifecycle()
    val life by vm.schoolLife.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    var confirmLogout by remember { mutableStateOf(false) }
    var customize by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.loadSchoolLife(); vm.loadMessages() }

    Page(title = "Mon compte", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clip(CircleShape).clickable { customize = true }) {
                            ProfileAvatar(vm, student, 64.dp)
                            Box(
                                Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Edit, "Modifier", Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimary) }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(student?.fullName ?: account.fullName, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(student?.className?.ifBlank { null }, student?.school?.ifBlank { null }).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                if (account.isParent) "Compte parent · ${account.fullName}" else "Compte élève · ${account.schoolYear}",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ListRow(
                        Icons.Rounded.Face, "Personnaliser le profil", "Photo, icône et couleur",
                        onClick = { customize = true }, trailing = { ChevronRight() },
                    )
                    if (account.students.size > 1) {
                        ListRow(
                            Icons.Rounded.SwitchAccount, "Changer d'enfant",
                            "${account.students.size} enfants rattachés", onClick = nav.switchStudent,
                            trailing = { ChevronRight() },
                        )
                    }
                }
            }
            item { SectionTitle("Vie scolaire") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    val l = life.data
                    ListRow(
                        Icons.Rounded.EventBusy, "Absences et retards",
                        l?.let { "${it.absences.size} absence(s) · ${it.delays.size} retard(s)" } ?: "Assiduité, justificatifs",
                        tint = LocalGradeColors.current.average, onClick = { nav.push("vie") },
                        trailing = { ChevronRight() },
                    )
                    ListRow(
                        Icons.Rounded.Mail, "Messagerie",
                        messages.data?.let { m -> m.count { !it.read }.let { if (it > 0) "$it message(s) non lu(s)" else "Aucun message non lu" } } ?: "Messages reçus",
                        tint = MaterialTheme.colorScheme.secondary, onClick = { nav.push("messages") },
                        trailing = {
                            val unread = messages.data.orEmpty().count { !it.read }
                            if (unread > 0) Badge { Text("$unread") }
                            ChevronRight()
                        },
                    )
                }
            }
            item { SectionTitle("Social et orientation") }
            item {
                val friends by vm.friends.collectAsStateWithLifecycle()
                val fui by vm.friendsUi.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { vm.reloadFriends() }
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    ListRow(
                        Icons.Rounded.Groups, "Mes potes",
                        fui.incoming.size.let { r -> if (r > 0) "$r demande(s) d'ami en attente" else if (friends.isEmpty()) "Ajoute tes amis avec leur code" else "${friends.size} pote(s) · cours et pauses en commun" },
                        tint = MaterialTheme.colorScheme.tertiary, onClick = { nav.push("friends") },
                        trailing = {
                            val r = fui.incoming.size
                            if (r > 0) Badge { Text("$r") }
                            ChevronRight()
                        },
                    )
                    ListRow(Icons.Rounded.School, "Parcoursup", "Formations, statistiques et analyse de ton dossier", onClick = { nav.push("parcoursup") }, trailing = { ChevronRight() })
                }
            }
            item { SectionTitle("Outils et jeux") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    ListRow(Icons.Rounded.Timer, "Mode révision", "Chrono de concentration, pauses et statistiques", onClick = { nav.push("focus") }, trailing = { ChevronRight() })
                    ListRow(Icons.Rounded.SportsEsports, "Jeux", "Calcul éclair et Attrape-flocons", tint = MaterialTheme.colorScheme.tertiary, onClick = { nav.push("games") }, trailing = { ChevronRight() })
                    ListRow(Icons.Rounded.Headphones, "Ardoise Wrapped", "Ton année en story, en musique", tint = MaterialTheme.colorScheme.primary, onClick = { nav.push("wrapped") }, trailing = { ChevronRight() })
                    ListRow(Icons.Rounded.AutoAwesome, "Mon bilan", "Ton année en quelques chiffres", tint = MaterialTheme.colorScheme.secondary, onClick = { nav.push("recap") }, trailing = { ChevronRight() })
                }
            }
            item { SectionTitle("Application") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    ListRow(
                        Icons.Rounded.ManageAccounts, "Comptes",
                        Profiles.list(androidx.compose.ui.platform.LocalContext.current).size.let { if (it > 1) "$it comptes enregistrés" else "Ajouter un autre compte École Directe" },
                        onClick = { nav.push("accounts") }, trailing = { ChevronRight() },
                    )
                    ListRow(Icons.Rounded.Brush, "Personnalisation", "Palettes, 16 icônes, édition de Noël", onClick = { nav.push("personalize") }, trailing = { ChevronRight() })
                    ListRow(Icons.Rounded.SystemUpdate, "Mises à jour", "Version ${Updates.current} · nouveautés", onClick = { nav.push("updates") }, trailing = { ChevronRight() })
                    ListRow(Icons.Rounded.Settings, "Paramètres", "Thème, notifications, IA", onClick = { nav.push("settings") }, trailing = { ChevronRight() })
                    ListRow(Icons.Rounded.Shield, "Confidentialité", "CGU, politique de confidentialité, mes données", onClick = { nav.push("privacy") }, trailing = { ChevronRight() })
                    ListRow(Icons.Rounded.Refresh, "Tout actualiser", "Recharger toutes les données", onClick = { vm.refreshAll() })
                    ListRow(
                        Icons.AutoMirrored.Rounded.Logout, "Se déconnecter", "Efface les données de cet appareil",
                        tint = MaterialTheme.colorScheme.error, onClick = { confirmLogout = true },
                    )
                }
            }
            item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                var taps by remember { mutableIntStateOf(0) }
                var lastTap by remember { mutableLongStateOf(0L) }
                Text(
                    "Ardoise ${Updates.current} · client indépendant, non affilié à École Directe ni à Aplim.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) {
                            val eggs = fr.ardoise.app.data.EasterEggs
                            val now = System.currentTimeMillis()
                            taps = if (now - lastTap > 1500) 1 else taps + 1
                            lastTap = now
                            eggs.load(ctx)
                            when {
                                taps >= 7 -> { taps = 0; eggs.find(ctx, fr.ardoise.app.data.EasterEggs.Egg.VERSION); nav.push("eggs") }
                                taps >= 3 && !eggs.isFound(fr.ardoise.app.data.EasterEggs.Egg.VERSION) -> eggs.message.value = "Encore ${7 - taps} appui${if (7 - taps > 1) "s" else ""}…"
                            }
                        }
                        .padding(24.dp),
                )
            }
        }
    }

    if (customize && student != null) ProfileCustomizeSheet(vm, student) { customize = false }

    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        icon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
        title = { Text("Se déconnecter ?") },
        text = { Text("Vos identifiants et les données enregistrées sur cet appareil seront supprimés.") },
        confirmButton = {
            Button(
                onClick = { confirmLogout = false; vm.logout() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) { Text("Déconnexion") }
        },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Annuler") } },
    )
}

// ======================= Vie scolaire =======================

@Composable
fun SchoolLifeScreen(vm: AppViewModel, nav: Nav) {
    val state by vm.schoolLife.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadSchoolLife() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val data = state.data
    val gc = LocalGradeColors.current

    Page(
        title = "Vie scolaire", onBack = nav.pop,
        refreshing = state.loading, onRefresh = { vm.loadSchoolLife(true) },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { StatusBanner(state.error, state.offline, state.updated) { vm.loadSchoolLife(true) } }
            if (data != null) item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CountTile(Modifier.weight(1f), data.absences.size, "Absences", gc.average)
                    CountTile(Modifier.weight(1f), data.absences.count { !it.justified }, "Non justifiées", gc.low)
                    CountTile(Modifier.weight(1f), data.delays.size, "Retards", MaterialTheme.colorScheme.tertiary)
                    CountTile(Modifier.weight(1f), data.sanctions.count { !it.positive }, "Sanctions", MaterialTheme.colorScheme.secondary)
                }
            }
            item {
                val labels = listOf("Absences", "Retards", "Sanctions", "Encouragements")
                ScrollableTabRow(
                    selectedTabIndex = tab, edgePadding = 16.dp,
                    containerColor = Color.Transparent, divider = {},
                ) {
                    labels.forEachIndexed { i, l ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(l) })
                    }
                }
            }
            when {
                data == null && state.loading -> item { Column(Modifier.padding(top = 8.dp)) { SkeletonList(4, 72.dp) } }
                data == null -> {}
                tab <= 1 -> {
                    val list = if (tab == 0) data.absences else data.delays
                    if (list.isEmpty()) item {
                        EmptyState(Icons.Rounded.Verified, if (tab == 0) "Aucune absence" else "Aucun retard", "Assiduité exemplaire !")
                    } else items(list, key = { "e" + it.id + it.kind }) { e -> EventCard(e) }
                }
                else -> {
                    val list = data.sanctions.filter { if (tab == 3) it.positive else !it.positive }
                    if (list.isEmpty()) item {
                        EmptyState(
                            if (tab == 3) Icons.Rounded.EmojiEvents else Icons.Rounded.Verified,
                            if (tab == 3) "Aucun encouragement" else "Aucune sanction",
                        )
                    } else items(list, key = { "s" + it.id }) { s -> SanctionCard(s) }
                }
            }
        }
    }
}

@Composable
private fun CountTile(modifier: Modifier, count: Int, label: String, color: Color) {
    AppCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(count.toString(), style = NumberStyle, fontSize = 24.sp, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EventCard(e: AttendanceEvent) {
    val gc = LocalGradeColors.current
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (e.justified) gc.excellent else gc.low
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (e.kind.equals("Retard", true)) Icons.Rounded.Timer else Icons.Rounded.EventBusy, null, tint = tint)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.display.ifBlank { e.date?.long().orEmpty() }, style = MaterialTheme.typography.titleSmall)
                Text(
                    listOfNotNull(e.label.ifBlank { null }, e.reason.ifBlank { null }).joinToString(" · ").ifBlank { e.kind },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (e.comment.isNotBlank()) Text(e.comment, style = MaterialTheme.typography.bodySmall)
            }
            Tag(if (e.justified) "Justifiée" else "Non justifiée", tint)
        }
    }
}

@Composable
private fun SanctionCard(s: Sanction) {
    val color = if (s.positive) LocalGradeColors.current.excellent else MaterialTheme.colorScheme.error
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.padding(14.dp)) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(if (s.positive) Icons.Rounded.EmojiEvents else Icons.Rounded.Gavel, null, tint = color) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.label.ifBlank { s.kind }, style = MaterialTheme.typography.titleSmall)
                Text(
                    listOfNotNull(s.display.ifBlank { s.date?.long() }, s.by.ifBlank { null }?.let { "par $it" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (s.reason.isNotBlank()) Text("Motif : ${s.reason}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                if (s.todo.isNotBlank()) Text("À faire : ${s.todo}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ======================= Messages =======================

@Composable
fun MessagesScreen(vm: AppViewModel, nav: Nav) {
    val state by vm.messages.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadMessages() }
    var query by rememberSaveable { mutableStateOf("") }
    val list = state.data.orEmpty().filter {
        query.isBlank() || it.subject.contains(query, true) || it.from.contains(query, true)
    }

    Page(
        title = "Messagerie", onBack = nav.pop,
        subtitle = state.data?.let { m -> "${m.count { !it.read }} non lu(s)" },
        refreshing = state.loading, onRefresh = { vm.loadMessages(true) },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { StatusBanner(state.error, state.offline, state.updated) { vm.loadMessages(true) } }
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text("Rechercher un message") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true, shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            when {
                state.data == null && state.loading -> item { SkeletonList(6, 64.dp) }
                list.isEmpty() -> item { EmptyState(Icons.Rounded.Inbox, "Aucun message", if (query.isBlank()) null else "Aucun résultat pour « $query »") }
                else -> item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        list.forEachIndexed { i, m ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            MessageRow(m) { vm.openMessage(m.id); nav.push("msg:${m.id}") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageRow(m: MessageItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val initials = m.from.split(" ").filter { it.isNotBlank() && it.first().isLetter() && it.length > 1 && !it.endsWith(".") }
            .takeLast(2).joinToString("") { it.take(1) }.uppercase()
        Avatar(initials, null, 42.dp, MaterialTheme.colorScheme.secondaryContainer)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    m.from, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (m.read) FontWeight.Normal else FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text(
                    m.date?.ago().orEmpty(), style = MaterialTheme.typography.labelSmall,
                    color = if (m.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    m.subject, style = MaterialTheme.typography.bodyMedium,
                    color = if (m.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (m.read) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (m.files > 0) Icon(Icons.Rounded.AttachFile, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!m.read) Box(Modifier.padding(start = 6.dp).size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

@Composable
fun MessageDetailScreen(vm: AppViewModel, nav: Nav, id: Int) {
    val messages by vm.messages.collectAsStateWithLifecycle()
    val contents by vm.messageContent.collectAsStateWithLifecycle()
    val msg = messages.data?.firstOrNull { it.id == id }
    val content = contents[id]
    LaunchedEffect(id) { vm.openMessage(id) }

    Page(title = msg?.subject ?: "Message", onBack = nav.pop) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (msg != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    Avatar(msg.from.take(1).uppercase(), null, 44.dp, MaterialTheme.colorScheme.secondaryContainer)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(msg.from, style = MaterialTheme.typography.titleSmall)
                        Text(
                            msg.date?.let { "${it.toLocalDate().long()} à ${it.hm()}" }.orEmpty(),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            AppCard(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(16.dp)) {
                    when {
                        content == null || content.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        content.error != null -> Text(content.error, color = MaterialTheme.colorScheme.error)
                        else -> {
                            HtmlText(content.data?.html.orEmpty().ifBlank { "<i>Message vide</i>" }, style = MaterialTheme.typography.bodyLarge)
                            val files = content.data?.files.orEmpty()
                            if (files.isNotEmpty()) {
                                Spacer(Modifier.height(16.dp))
                                Text("Pièces jointes", style = MaterialTheme.typography.labelLarge)
                                files.forEach {
                                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.AttachFile, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(it, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ======================= Settings =======================

@Composable
fun SettingsScreen(vm: AppViewModel, nav: Nav) {
    val s by vm.settings.collectAsStateWithLifecycle()
    Page(title = "Paramètres", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SectionTitle("Apparence") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Thème", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(10.dp))
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            val opts = listOf(ThemeMode.SYSTEM to "Système", ThemeMode.LIGHT to "Clair", ThemeMode.DARK to "Sombre")
                            opts.forEachIndexed { i, (mode, label) ->
                                SegmentedButton(
                                    selected = s.themeMode == mode,
                                    onClick = { vm.updateSettings { it.copy(themeMode = mode) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                                ) { Text(label) }
                            }
                        }
                    }
                    ListRow(
                        Icons.Rounded.BlurOn, "Style Liquid Glass", "Surfaces translucides sur un fond fluide",
                        trailing = {
                            Switch(checked = s.liquidGlass, onCheckedChange = { v -> vm.updateSettings { it.copy(liquidGlass = v) } })
                        },
                        onClick = { vm.updateSettings { it.copy(liquidGlass = !it.liquidGlass) } },
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ListRow(
                            Icons.Rounded.AutoAwesome, "Couleurs dynamiques", "Utiliser les couleurs de votre fond d'écran",
                            trailing = {
                                Switch(checked = s.dynamicColor, onCheckedChange = { v -> vm.updateSettings { it.copy(dynamicColor = v) } })
                            },
                            onClick = { vm.updateSettings { it.copy(dynamicColor = !it.dynamicColor) } },
                        )
                    }
                    ListRow(
                        Icons.Rounded.Palette, "Palettes et icône",
                        "${Accents[s.accent.coerceIn(0, Accents.lastIndex)].name} · ${AppIcons.names[AppIcons.current(androidx.compose.ui.platform.LocalContext.current)]}",
                        onClick = { nav.push("personalize") }, trailing = { ChevronRight() },
                    )
                }
            }
            item { SectionTitle("Notes") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    ListRow(
                        Icons.Rounded.Groups, "Moyennes de classe", "Afficher les moyennes de la classe",
                        trailing = {
                            Switch(checked = s.showClassAverage, onCheckedChange = { v -> vm.updateSettings { it.copy(showClassAverage = v) } })
                        },
                        onClick = { vm.updateSettings { it.copy(showClassAverage = !it.showClassAverage) } },
                    )
                }
            }
            item { SectionTitle("Cours en direct") }
            item { LiveLessonSettings(vm, s) }
            item { SectionTitle("Notifications") }
            item { NotificationSettings(vm, s) }
            item { SectionTitle("Assistant IA") }
            item { AiSettings(vm, s) }
            item { SectionTitle("Confidentialité") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrivacyLine(Icons.Rounded.Lock, "Identifiants chiffrés avec une clé matérielle (Android Keystore).")
                        PrivacyLine(Icons.Rounded.Dns, "Connexion directe aux serveurs d'École Directe, sans intermédiaire.")
                        PrivacyLine(Icons.Rounded.CloudOff, "Données mises en cache localement pour le mode hors ligne, effacées à la déconnexion.")
                        PrivacyLine(Icons.Rounded.Block, "Aucune publicité, aucun traçage.")
                    }
                }
            }
            item {
                Text(
                    "Ardoise 1.0.0 — application indépendante et non officielle. École Directe est une marque de son éditeur.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        }
    }
}

@Composable
private fun PrivacyLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SwitchRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Box(Modifier.alpha(if (enabled) 1f else 0.45f)) {
        ListRow(
            icon, title, subtitle,
            trailing = { Switch(checked = checked, onCheckedChange = if (enabled) onChange else null, enabled = enabled) },
            onClick = if (enabled) ({ onChange(!checked) }) else null,
        )
    }
}

@Composable
private fun LiveLessonSettings(vm: AppViewModel, s: AppSettings) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var exact by remember { mutableStateOf(fr.ardoise.app.data.LiveLesson.canScheduleExact(ctx)) }
    var granted by remember { mutableStateOf(Notifier.canPost(ctx)) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted = it; fr.ardoise.app.data.LiveLesson.update(ctx) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                exact = fr.ardoise.app.data.LiveLesson.canScheduleExact(ctx)
                granted = Notifier.canPost(ctx)
            }
        }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        SwitchRow(
            Icons.Rounded.Timer, "Sur l'écran verrouillé",
            "Cours actuel, salle et temps restant dans une notification persistante", s.liveLesson,
        ) { v ->
            vm.updateSettings { it.copy(liveLesson = v) }
            if (v && !granted && Build.VERSION.SDK_INT >= 33) launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (s.liveLesson && !exact && Build.VERSION.SDK_INT >= 31) {
            ListItem(
                headlineContent = { Text("Mise à jour à la minute près") },
                supportingContent = { Text("Autorise les alarmes exactes pour que le cours change pile à la sonnerie") },
                leadingContent = { Icon(Icons.Rounded.Alarm, null) },
                trailingContent = {
                    TextButton(onClick = {
                        ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                .setData(android.net.Uri.parse("package:${ctx.packageName}"))
                        )
                    }) { Text("Autoriser") }
                },
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            )
        }
        ListItem(
            headlineContent = { Text("Widget « Cours en direct »") },
            supportingContent = { Text("Appui long sur l'écran d'accueil › Widgets › Ardoise") },
            leadingContent = { Icon(Icons.Rounded.Widgets, null) },
            trailingContent = {
                if (Build.VERSION.SDK_INT >= 26) TextButton(onClick = {
                    val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
                    val cn = android.content.ComponentName(ctx, fr.ardoise.app.data.LiveLessonWidget::class.java)
                    if (mgr.isRequestPinAppWidgetSupported) mgr.requestPinAppWidget(cn, null, null)
                }) { Text("Ajouter") }
            },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        )
        Row(Modifier.padding(start = 8.dp, bottom = 4.dp)) {
            TextButton(onClick = {
                if (!granted && Build.VERSION.SDK_INT >= 33) launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                fr.ardoise.app.data.LiveLesson.preview(ctx)
            }) { Icon(Icons.Rounded.Visibility, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Aperçu") }
            TextButton(onClick = { fr.ardoise.app.data.LiveLesson.update(ctx) }) {
                Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Actualiser")
            }
        }
    }
}

@Composable
private fun NotificationSettings(vm: AppViewModel, s: AppSettings) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var granted by remember { mutableStateOf(Notifier.canPost(ctx)) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted = it }
    val loggedWithSave = vm.repo.hasSavedLogin
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        SwitchRow(Icons.Rounded.NotificationsActive, "Activer les notifications", "Vérification automatique en arrière-plan", s.notifEnabled) { v ->
            vm.updateSettings { it.copy(notifEnabled = v) }
            if (v && !granted && Build.VERSION.SDK_INT >= 33) launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (s.notifEnabled && !granted && Build.VERSION.SDK_INT >= 33) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Autorisation refusée par Android.", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) { Text("Autoriser") }
                }
            }
        }
        if (s.notifEnabled && !loggedWithSave) {
            Text(
                "Les notifications nécessitent l'option « Rester connecté » lors de la connexion.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        val on = s.notifEnabled
        SwitchRow(Icons.Rounded.Insights, "Nouvelles notes", null, s.notifGrades, on) { v -> vm.updateSettings { it.copy(notifGrades = v) } }
        SwitchRow(Icons.Rounded.TaskAlt, "Devoirs et contrôles", null, s.notifHomework, on) { v -> vm.updateSettings { it.copy(notifHomework = v) } }
        SwitchRow(Icons.Rounded.Mail, "Messages", null, s.notifMessages, on) { v -> vm.updateSettings { it.copy(notifMessages = v) } }
        SwitchRow(Icons.Rounded.EventBusy, "Vie scolaire", "Absences, retards, sanctions", s.notifSchoolLife, on) { v -> vm.updateSettings { it.copy(notifSchoolLife = v) } }
        SwitchRow(Icons.Rounded.CalendarMonth, "Cours annulés", null, s.notifTimetable, on) { v -> vm.updateSettings { it.copy(notifTimetable = v) } }
        if (on) Column(Modifier.padding(16.dp)) {
            Text("Fréquence de vérification", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            val opts = listOf(30 to "30 min", 60 to "1 h", 180 to "3 h", 360 to "6 h")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (m, l) ->
                    SegmentedButton(
                        selected = s.notifInterval == m, onClick = { vm.updateSettings { it.copy(notifInterval = m) } },
                        shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                    ) { Text(l) }
                }
            }
            TextButton(onClick = { vm.testNotifications() }, modifier = Modifier.padding(top = 6.dp)) {
                Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Vérifier maintenant")
            }
        }
    }
}

@Composable
private fun AiSettings(vm: AppViewModel, s: AppSettings) {
    var url by remember(s.aiUrl) { mutableStateOf(s.aiUrl) }
    val status by vm.aiStatus.collectAsStateWithLifecycle()
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        SwitchRow(Icons.Rounded.Dataset, "Partager mes données scolaires", "Notes, devoirs et cours, sans nom ni identifiant", s.aiIncludeData) { v ->
            vm.updateSettings { it.copy(aiIncludeData = v) }
        }
        SwitchRow(Icons.Rounded.Psychology, "Mode réflexion approfondie", "Réponses plus poussées mais plus lentes", s.aiThinking) { v ->
            vm.updateSettings { it.copy(aiThinking = v) }
        }
        Column(Modifier.padding(16.dp)) {
            Text("Serveur llama.cpp", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = url, onValueChange = { url = it }, singleLine = true,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                supportingText = {
                    Text(
                        when (val st = status) {
                            is fr.ardoise.app.ui.AiStatus.Online -> "Connecté · modèle ${st.model}"
                            is fr.ardoise.app.ui.AiStatus.Offline -> st.message
                            fr.ardoise.app.ui.AiStatus.Checking -> "Test en cours…"
                            else -> "Adresse du serveur compatible OpenAI"
                        }
                    )
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { vm.updateSettings { it.copy(aiUrl = url.trim()) }; vm.checkAi(force = true) }) { Text("Tester et enregistrer") }
                if (url != DEFAULT_AI_URL) TextButton(onClick = { url = DEFAULT_AI_URL; vm.updateSettings { it.copy(aiUrl = DEFAULT_AI_URL) } }) { Text("Par défaut") }
            }
            if (s.aiConsent) TextButton(onClick = { vm.updateSettings { it.copy(aiConsent = false) } }) { Text("Retirer mon consentement") }
        }
    }
}
