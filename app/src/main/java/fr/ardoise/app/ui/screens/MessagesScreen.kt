package fr.ardoise.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.MessageItem
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private enum class MsgTab(val label: String) { ALL("Tout"), SCHOOL("École"), STUDENTS("Élèves") }

private enum class Period(val label: String) { TODAY("Aujourd'hui"), WEEK("Cette semaine"), MONTH("Ce mois-ci"), OLDER("Plus ancien") }

private fun period(d: LocalDateTime?, today: LocalDate = LocalDate.now()): Period {
    val day = d?.toLocalDate() ?: return Period.OLDER
    val days = ChronoUnit.DAYS.between(day, today)
    return when {
        days <= 0 -> Period.TODAY
        days < 7 -> Period.WEEK
        days < 31 -> Period.MONTH
        else -> Period.OLDER
    }
}

private val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

/** "14:32" today, "hier", or "20 déc." like a chat app. */
private fun LocalDateTime.chatStamp(today: LocalDate = LocalDate.now()): String = when (toLocalDate()) {
    today -> format(timeFmt)
    today.minusDays(1) -> "hier"
    else -> format(shortDate)
}

/** Warm, readable avatar colours, picked from the sender's name so each person keeps theirs. */
private val AvatarTints = listOf(
    0xFFB4533A, 0xFF2E7D32, 0xFF8E3B8A, 0xFF1F6FB2, 0xFFB7791F, 0xFF0F766E, 0xFFA83A5B, 0xFF5B5BD6,
).map { Color(it) }

private fun tintFor(name: String) = AvatarTints[Math.floorMod(name.lowercase().hashCode(), AvatarTints.size)]

private fun initialsOf(name: String): String {
    val words = name.split(" ", "-").filter { w -> w.isNotBlank() && w.first().isLetter() }
    return when (words.size) {
        0 -> "?"
        1 -> words[0].take(2).lowercase().replaceFirstChar { it.uppercase() }
        else -> words.take(2).joinToString("") { it.take(1).uppercase() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(vm: AppViewModel, nav: Nav) {
    val state by vm.messages.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadMessages() }
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(MsgTab.ALL) }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }

    val all = state.data.orEmpty()
    val unread = all.count { !it.read }
    val list = all.filter { m ->
        (tab == MsgTab.ALL || (tab == MsgTab.STUDENTS) == m.fromStudent) &&
            (!unreadOnly || !m.read) &&
            (query.isBlank() || m.subject.contains(query, true) || m.from.contains(query, true))
    }
    val groups = list.groupBy { period(it.date) }.toSortedMap()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Header: back, centred title, filter
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(64.dp).padding(horizontal = 4.dp)) {
            IconButton(onClick = nav.pop, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour")
            }
            Text(
                "Messages", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center),
            )
            val filterTint by animateColorAsState(
                if (unreadOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, label = "filter",
            )
            IconButton(onClick = { unreadOnly = !unreadOnly }, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.Rounded.FilterList, if (unreadOnly) "Afficher tous les messages" else "Seulement les non lus", tint = filterTint)
            }
        }

        PullToRefreshBox(isRefreshing = state.loading && state.data != null, onRefresh = { vm.loadMessages(true) }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text("Message, expéditeur ou objet", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Effacer") }
                        },
                        singleLine = true, shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp),
                    )
                }
                item { StatusBanner(state.error, state.offline, state.updated) { vm.loadMessages(true) } }
                item { InboxStatus(unread, loading = state.loading, onRefresh = { vm.loadMessages(true) }) }
                item {
                    Spacer(Modifier.height(14.dp))
                    SegmentedTabs(tab, counts = MsgTab.entries.associateWith { t ->
                        all.count { m -> !m.read && (t == MsgTab.ALL || (t == MsgTab.STUDENTS) == m.fromStudent) }
                    }) { tab = it }
                    if (unreadOnly) {
                        AssistChip(
                            onClick = { unreadOnly = false }, label = { Text("Non lus seulement") },
                            leadingIcon = { Icon(Icons.Rounded.FilterList, null, Modifier.size(18.dp)) },
                            trailingIcon = { Icon(Icons.Rounded.Close, "Retirer le filtre", Modifier.size(16.dp)) },
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }

                when {
                    state.data == null && state.loading -> item { Spacer(Modifier.height(12.dp)); SkeletonList(6, 64.dp) }
                    list.isEmpty() -> item {
                        EmptyState(
                            if (tab == MsgTab.STUDENTS) Icons.Rounded.Groups else Icons.Rounded.Inbox,
                            when {
                                query.isNotBlank() -> "Aucun résultat"
                                unreadOnly -> "Aucun message non lu"
                                tab == MsgTab.STUDENTS -> "Aucun message d'élève"
                                tab == MsgTab.SCHOOL -> "Aucun message de l'école"
                                else -> "Aucun message"
                            },
                            when {
                                query.isNotBlank() -> "Rien ne correspond à « $query »."
                                tab == MsgTab.STUDENTS -> "Les messages que d'autres élèves t'envoient sur École Directe apparaîtront ici."
                                else -> null
                            },
                        )
                    }
                    else -> groups.forEach { (p, msgs) ->
                        item(key = "h_${p.name}") {
                            Text(
                                p.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 6.dp, top = 22.dp, bottom = 10.dp),
                            )
                        }
                        item(key = "g_${p.name}") {
                            AppCard(Modifier.fillMaxWidth()) {
                                msgs.forEachIndexed { i, m ->
                                    if (i > 0) HorizontalDivider(
                                        Modifier.padding(start = 84.dp, end = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                    ConversationRow(m) { vm.openMessage(m.id); nav.push("msg:${m.id}") }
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
private fun InboxStatus(unread: Int, loading: Boolean, onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val upToDate = unread == 0
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(if (upToDate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary),
                contentAlignment = Alignment.Center,
            ) {
                if (upToDate) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
                else Text(if (unread > 9) "9+" else "$unread", color = MaterialTheme.colorScheme.onTertiary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (upToDate) "Tout est à jour" else if (unread == 1) "1 non lu" else "$unread non lus",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1,
            )
            Text(
                "École et élèves, au même endroit.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        FilledTonalButton(onClick = onRefresh, enabled = !loading, shape = CircleShape, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Rounded.Refresh, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Actualiser", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SegmentedTabs(selected: MsgTab, counts: Map<MsgTab, Int>, onSelect: (MsgTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(5.dp),
    ) {
        MsgTab.entries.forEach { t ->
            val on = t == selected
            val bg by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, label = "seg")
            val fg by animateColorAsState(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, label = "segText")
            Row(
                Modifier.weight(1f).clip(CircleShape).background(bg).clickable { onSelect(t) }.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t.label, color = fg, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.titleSmall)
                val n = counts[t] ?: 0
                if (n > 0) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            "$n", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(m: MessageItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(tintFor(m.from)), contentAlignment = Alignment.Center) {
            Text(initialsOf(m.from), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    m.from, style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (m.read) FontWeight.Medium else FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    m.date?.chatStamp().orEmpty(), style = MaterialTheme.typography.bodySmall,
                    color = if (m.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    fontWeight = if (m.read) FontWeight.Normal else FontWeight.Bold,
                )
                if (m.files > 0) Icon(
                    Icons.Rounded.AttachFile, "Pièce jointe", Modifier.padding(start = 6.dp).size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (m.fromStudent) {
                    Text(
                        "Élève", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Text(
                    m.subject, style = MaterialTheme.typography.bodyLarge,
                    color = if (m.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (m.read) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (!m.read) Box(Modifier.padding(start = 8.dp).size(9.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}
