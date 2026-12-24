package fr.ardoise.app.ui.screens

import androidx.compose.ui.platform.LocalContext
import fr.ardoise.app.data.EasterEggs
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Homework
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.theme.subjectColor
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkScreen(vm: AppViewModel) {
    val state by vm.homework.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadHomework() }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val today = LocalDate.now()
    val all = state.data.orEmpty()
    val shown = if (filter == 0) all.filter { !it.done } else all
    val grouped = shown.groupBy { it.due }.toSortedMap()
    val doneCount = all.count { it.done }

    // Easter egg: every homework done. Confetti when the last one gets ticked.
    val ctx = LocalContext.current
    val allDone = all.isNotEmpty() && doneCount == all.size
    var wasAllDone by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(allDone) {
        if (allDone && !EasterEggs.find(ctx, EasterEggs.Egg.ALL_DONE) && wasAllDone == false) EasterEggs.fireConfetti()
        wasAllDone = allDone
    }

    LaunchedEffect(Unit) { fr.ardoise.app.data.Tasks.load(ctx) }
    val tasks by fr.ardoise.app.data.Tasks.list.collectAsStateWithLifecycle()
    var showTaskDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<fr.ardoise.app.data.Tasks.Task?>(null) }
    if (showTaskDialog) TaskDialog(
        task = editing,
        subjects = remember(all) { all.map { it.subject.lowercase().replaceFirstChar { c -> c.titlecase() } }.distinct().take(10) },
        onDismiss = { showTaskDialog = false },
        onSave = { title, due, subject, important ->
            val e = editing
            if (e == null) fr.ardoise.app.data.Tasks.add(ctx, title, due, subject, important)
            else fr.ardoise.app.data.Tasks.update(ctx, e.copy(title = title, due = due, subject = subject, important = important))
            showTaskDialog = false
        },
        onDelete = editing?.let { e -> { fr.ardoise.app.data.Tasks.remove(ctx, e.id); showTaskDialog = false } },
    )

    Page(
        title = "Devoirs",
        subtitle = if (all.isEmpty()) null else "${all.size - doneCount} à faire sur ${all.size}",
        refreshing = state.loading,
        onRefresh = { vm.loadHomework(true) },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { StatusBanner(state.error, state.offline, state.updated) { vm.loadHomework(true) } }

            if (all.isNotEmpty()) item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Progression", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(
                                "$doneCount / ${all.size}",
                                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { if (all.isEmpty()) 0f else doneCount.toFloat() / all.size },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                            strokeCap = StrokeCap.Round, drawStopIndicator = {},
                        )
                        val tests = all.count { it.isTest && !it.due.isBefore(today) }
                        if (tests > 0) {
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "$tests contrôle${if (tests > 1) "s" else ""} à venir",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            item {
                SectionTitle("Mes tâches", action = {
                    TextButton(onClick = { editing = null; showTaskDialog = true }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Ajouter")
                    }
                })
            }
            val shownTasks = if (filter == 0) tasks.filter { !it.done } else tasks
            if (shownTasks.isEmpty()) item {
                Text(
                    if (tasks.isEmpty()) "Ajoute tes propres tâches : réviser un chapitre, rapporter un livre… Elles restent sur ton téléphone."
                    else "Toutes tes tâches sont faites ✅",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            items(shownTasks, key = { "task${it.id}" }) { t ->
                TaskCard(t, today, onToggle = { fr.ardoise.app.data.Tasks.toggle(ctx, t.id) }, onEdit = { editing = t; showTaskDialog = true })
            }

            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    listOf("À faire", "Tous").forEachIndexed { i, l ->
                        SegmentedButton(
                            selected = filter == i, onClick = { filter = i },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(l) }
                    }
                }
            }

            when {
                state.data == null && state.loading -> item { SkeletonList(4, 110.dp) }
                grouped.isEmpty() -> item {
                    EmptyState(
                        Icons.Rounded.Celebration,
                        if (all.isEmpty()) "Aucun devoir" else "Tout est fait !",
                        if (all.isEmpty()) "Le cahier de textes est vide pour les jours à venir." else "Profitez de votre temps libre.",
                    )
                }
                else -> grouped.forEach { (date, list) ->
                    item(key = "h$date") {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                date.relative(today), style = MaterialTheme.typography.titleMedium,
                                color = if (date == today.plusDays(1)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (date.relative(today) != date.long()) Text(
                                date.short(), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(list, key = { "hw${it.id}" }) { h -> HomeworkCard(h) { vm.toggleHomework(h) } }
                }
            }
        }
    }
}

@Composable
private fun HomeworkCard(h: Homework, onToggle: () -> Unit) {
    var expanded by rememberSaveable(h.id) { mutableStateOf(false) }
    val color = subjectColor(h.subjectCode)
    AppCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).animateContentSize(),
        onClick = { expanded = !expanded },
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp).alpha(if (h.done) 0.6f else 1f)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        h.subject.lowercase().cap(), style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (h.isTest || h.online || h.attachments.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (h.isTest) Tag("Contrôle", MaterialTheme.colorScheme.error)
                        if (h.online) Tag("À rendre en ligne", MaterialTheme.colorScheme.tertiary)
                        if (h.attachments.isNotEmpty()) Tag("${h.attachments.size} pièce(s) jointe(s)", MaterialTheme.colorScheme.secondary)
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (h.html.isNotBlank()) {
                    HtmlText(h.html, maxLines = if (expanded) Int.MAX_VALUE else 3)
                } else {
                    Text(
                        "Touchez pour voir le détail.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (expanded) {
                    if (h.attachments.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        h.attachments.forEach {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.AttachFile, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(4.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (h.sessionHtml.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Contenu de la séance", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(4.dp))
                                HtmlText(h.sessionHtml, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    listOfNotNull(
                        h.givenOn?.let { "Donné le ${it.short().lowercase()}" },
                        h.teacher.ifBlank { null },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Checkbox(checked = h.done, onCheckedChange = { onToggle() })
        }
    }
}


@Composable
private fun TaskCard(t: fr.ardoise.app.data.Tasks.Task, today: LocalDate, onToggle: () -> Unit, onEdit: () -> Unit) {
    val late = !t.done && t.due.isBefore(today)
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).alpha(if (t.done) 0.6f else 1f)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = t.done, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f)) {
                Text(
                    t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (t.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                )
                Text(
                    listOfNotNull(t.due.relative(today), t.subject.ifBlank { null }).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (t.important) Icon(Icons.Rounded.Star, "Important", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TaskDialog(
    task: fr.ardoise.app.data.Tasks.Task?,
    subjects: List<String>,
    onDismiss: () -> Unit,
    onSave: (String, LocalDate, String, Boolean) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val today = LocalDate.now()
    var title by remember { mutableStateOf(task?.title ?: "") }
    var due by remember { mutableStateOf(task?.due ?: today.plusDays(1)) }
    var subject by remember { mutableStateOf(task?.subject ?: "") }
    var important by remember { mutableStateOf(task?.important ?: false) }
    var picker by remember { mutableStateOf(false) }
    if (picker) {
        val zone = java.time.ZoneOffset.UTC
        val st = rememberDatePickerState(initialSelectedDateMillis = due.atStartOfDay(zone).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { picker = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { due = java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                    picker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picker = false }) { Text("Annuler") } },
        ) { DatePicker(st) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AddTask, null) },
        title = { Text(if (task == null) "Nouvelle tâche" else "Modifier la tâche") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it.take(200) }, label = { Text("À faire") }, singleLine = false, maxLines = 3, modifier = Modifier.fillMaxWidth())
                Text("Pour quand ?", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Aujourd'hui" to today, "Demain" to today.plusDays(1), "Dans 1 semaine" to today.plusWeeks(1)).forEach { (l, d) ->
                        FilterChip(selected = due == d, onClick = { due = d }, label = { Text(l) })
                    }
                    AssistChip(onClick = { picker = true }, label = { Text(due.short()) }, leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp)) })
                }
                if (subjects.isNotEmpty()) {
                    Text("Matière (facultatif)", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        subjects.forEach { s -> FilterChip(selected = subject == s, onClick = { subject = if (subject == s) "" else s }, label = { Text(s, maxLines = 1) }) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Important", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(important, { important = it })
                }
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(title, due, subject, important) }) { Text("Enregistrer") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Annuler") }
            }
        },
    )
}
