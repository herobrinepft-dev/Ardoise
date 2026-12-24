package fr.ardoise.app.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import fr.ardoise.app.data.EasterEggs
import fr.ardoise.app.ui.components.ShakeDetector
import fr.ardoise.app.ui.components.SnowOverlay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.*
import fr.ardoise.app.ui.*
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.theme.NumberStyle
import fr.ardoise.app.ui.theme.gradeColor
import fr.ardoise.app.ui.theme.subjectColor
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun rememberNow(): LocalDateTime {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            delay(30_000); value = LocalDateTime.now()
        }
    }
    return now
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, nav: Nav) {
    val session by vm.session.collectAsStateWithLifecycle()
    val account = (session as? Session.Ready)?.account ?: return
    val idx by vm.studentIndex.collectAsStateWithLifecycle()
    val student = account.students.getOrNull(idx)
    val grades by vm.grades.collectAsStateWithLifecycle()
    val weeks by vm.weeks.collectAsStateWithLifecycle()
    val daysOff by vm.daysOff.collectAsStateWithLifecycle()
    val homework by vm.homework.collectAsStateWithLifecycle()
    val feed by vm.feed.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val now = rememberNow()
    val today = now.toLocalDate()

    val lessons = remember(weeks, today) {
        val m = mondayOf(today)
        weeks.filterKeys { !it.isBefore(m) }.toSortedMap().values.flatMap { it.data.orEmpty() }.filter { !it.cancelled }
    }
    val current = lessons.firstOrNull { !now.isBefore(it.start) && now.isBefore(it.end) }
    val next = lessons.firstOrNull { it.start.isAfter(now) }
    val todayLessons = weeks[mondayOf(today)]?.data.orEmpty().filter { it.start.toLocalDate() == today }

    val refreshing = grades.loading || homework.loading || feed.loading
    val firstName = if (account.isParent) account.firstName else student?.firstName.orEmpty()
    val greeting = when (now.hour) {
        in 5..11 -> "Bonjour"
        in 12..17 -> "Bon après-midi"
        else -> "Bonsoir"
    }

    val ctx = LocalContext.current
    var quote by remember { mutableStateOf<String?>(null) }
    val festive by fr.ardoise.app.data.Festive.active.collectAsStateWithLifecycle()
    ShakeDetector {
        if (festive) {
            // Christmas edition: gifts instead of confetti.
            EasterEggs.fireGifts()
            EasterEggs.find(ctx, EasterEggs.Egg.GIFTS, celebrate = false)
        } else if (!EasterEggs.find(ctx, EasterEggs.Egg.SHAKE)) EasterEggs.fireConfetti()
    }
    quote?.let { q ->
        AlertDialog(
            onDismissRequest = { quote = null },
            icon = { Text("💬", fontSize = 28.sp) },
            text = { Text(q, style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { quote = null }) { Text("Merci !") } },
            dismissButton = { TextButton(onClick = { quote = (EasterEggs.quotes - q).random() }) { Text("Une autre") } },
        )
    }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refreshAll() }, modifier = Modifier.fillMaxSize()) {
        if (festive) SnowOverlay(
            color = if (fr.ardoise.app.ui.theme.LocalIsDark.current) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.5f)
            else androidx.compose.ui.graphics.Color(0xFF94A3B8).copy(alpha = 0.45f),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (festive) item(key = "garland") {
                fr.ardoise.app.ui.components.ChristmasGarland(Modifier.statusBarsPadding().padding(horizontal = 6.dp, vertical = 2.dp))
            }
            item {
                Row(
                    Modifier.fillMaxWidth().then(if (festive) Modifier else Modifier.statusBarsPadding())
                        .padding(start = 20.dp, end = 16.dp, top = if (festive) 4.dp else 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            today.long(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val name = if (firstName.isNotBlank()) ", ${firstName.lowercase().cap()}" else ""
                        val season = remember(today) { EasterEggs.season() }
                        Text(
                            when {
                                season != null -> "${season.greeting}$name ${season.emoji}"
                                EasterEggs.isNight(now) -> "Il est tard$name 🌙"
                                EasterEggs.isWeekendSoon(now) -> "Bon week-end$name 🎉"
                                else -> "$greeting$name"
                            },
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.pointerInput(Unit) {
                                detectTapGestures(onLongPress = {
                                    EasterEggs.find(ctx, EasterEggs.Egg.GREETING, celebrate = false)
                                    quote = EasterEggs.quotes.random()
                                })
                            },
                        )
                        if (student != null) Text(
                            listOf(if (account.isParent) student.fullName else null, student.className, student.school)
                                .filter { !it.isNullOrBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val unread = messages.data.orEmpty().count { !it.read }
                    IconButton(onClick = { nav.push("messages") }) {
                        BadgedBox(badge = { if (unread > 0) Badge { Text("$unread") } }) {
                            Icon(Icons.Rounded.MailOutline, "Messagerie")
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.clip(CircleShape).clickable { nav.push("more") }) {
                        ProfileAvatar(vm, student, 52.dp)
                    }
                }
            }

            if (vm.isDemo) item {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Explore, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Mode démo", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Text("Élève et données fictifs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                        TextButton(onClick = { vm.logout() }) { Text("Se connecter") }
                    }
                }
            }

            item {
                val offline = (session as? Session.Ready)?.offline == true || grades.offline
                StatusBanner(null, offline, grades.updated) { vm.refreshAll() }
            }

            val off = daysOff[today]
            if (off != null && current == null) item {
                HolidayCard(off, next, today, onClick = { nav.openTab(Tab.AGENDA) })
            } else item { NextLessonCard(current, next, now, onClick = { nav.openTab(Tab.AGENDA) }) }

            if (festive) item(key = "xmas") {
                fr.ardoise.app.ui.components.ChristmasCard(
                    onAdvent = { nav.push("advent") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            item {
                val data = grades.data
                val period = data?.let { currentPeriod(it) }
                val general = if (data != null && period != null) {
                    period.officialGeneral ?: Averages.generalOf(Averages.buildSubjects(period, data.grades))
                } else null
                val upcoming = homework.data.orEmpty().filter { !it.done && !it.due.isBefore(today) }
                val unread = messages.data.orEmpty().count { !it.read }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatTile(
                        Modifier.weight(1f), Icons.Rounded.Insights, "Moyenne",
                        formatNum(general), gradeColor(general),
                    ) { nav.openTab(Tab.GRADES) }
                    StatTile(
                        Modifier.weight(1f), Icons.Rounded.TaskAlt, "Devoirs",
                        if (homework.data == null) "—" else upcoming.size.toString(),
                        MaterialTheme.colorScheme.tertiary,
                    ) { nav.openTab(Tab.HOMEWORK) }
                    StatTile(
                        Modifier.weight(1f), Icons.Rounded.MailOutline, "Non lus",
                        if (messages.data == null) "—" else unread.toString(),
                        MaterialTheme.colorScheme.secondary,
                    ) { nav.push("messages") }
                }
            }

            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ShortcutChip(Modifier.weight(1f), "⏱️", "Réviser") { nav.push("focus") }
                    ShortcutChip(Modifier.weight(1f), "🎮", "Jeux") { nav.push("games") }
                    ShortcutChip(Modifier.weight(1f), "🎧", "Wrapped") { nav.push("wrapped") }
                }
            }

            if (todayLessons.isNotEmpty()) {
                item { SectionTitle("Aujourd'hui · ${todayLessons.size} cours") }
                item { TodayStrip(todayLessons, now) }
            }

            val recent = grades.data?.grades.orEmpty().sortedByDescending { it.date }.take(12)
            item {
                SectionTitle("Dernières notes") {
                    TextButton(onClick = { nav.openTab(Tab.GRADES) }) { Text("Tout voir") }
                }
            }
            item {
                when {
                    grades.data == null && grades.loading -> SkeletonList(1, 110.dp)
                    recent.isEmpty() -> Text(
                        grades.error ?: "Aucune note pour le moment.",
                        Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(recent, key = { it.id }) { g -> RecentGradeCard(g) { nav.openTab(Tab.GRADES) } }
                    }
                }
            }

            val todo = homework.data.orEmpty().filter { !it.done && !it.due.isBefore(today) }.take(5)
            item {
                SectionTitle("À faire bientôt") {
                    TextButton(onClick = { nav.openTab(Tab.HOMEWORK) }) { Text("Tout voir") }
                }
            }
            item {
                when {
                    homework.data == null && homework.loading -> SkeletonList(2, 64.dp)
                    todo.isEmpty() -> AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Celebration, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text(homework.error ?: "Tout est fait, bravo !", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    else -> AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        todo.forEachIndexed { i, h ->
                            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            CompactHomework(h, onToggle = { vm.toggleHomework(h) }, onClick = { nav.openTab(Tab.HOMEWORK) })
                        }
                    }
                }
            }

            val postits = feed.data?.postits.orEmpty()
            if (postits.isNotEmpty()) {
                item { SectionTitle("Informations de l'établissement") }
                items(postits, key = { "p" + it.id }) { p ->
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Campaign, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    listOfNotNull(p.author.ifBlank { null }, p.date?.short()).joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            HtmlText(p.html, maxLines = 8)
                        }
                    }
                }
            }

            val timeline = feed.data?.timeline.orEmpty().take(6)
            if (timeline.isNotEmpty()) {
                item { SectionTitle("Activité récente") }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        timeline.forEach { t ->
                            ListRow(
                                icon = when (t.typeIcon()) {
                                    1 -> Icons.Rounded.Insights
                                    2 -> Icons.Rounded.EventBusy
                                    3 -> Icons.Rounded.Mail
                                    4 -> Icons.Rounded.Description
                                    else -> Icons.Rounded.Notifications
                                },
                                title = t.title.ifBlank { t.type },
                                subtitle = listOfNotNull(t.subtitle.ifBlank { null }, t.date?.short()).joinToString(" · "),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun TimelineItem.typeIcon(): Int = when {
    type.contains("Note", true) -> 1
    type.contains("Absence", true) || type.contains("Retard", true) || type.contains("VieScolaire", true) -> 2
    type.contains("Messag", true) -> 3
    type.contains("Document", true) -> 4
    else -> 0
}

@Composable
private fun ShortcutChip(modifier: Modifier, emoji: String, label: String, onClick: () -> Unit) {
    AppCard(modifier, onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 18.sp)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** During holidays: when lessons start again, instead of a far-away "next lesson". */
@Composable
private fun HolidayCard(off: fr.ardoise.app.data.DayOff, next: Lesson?, today: java.time.LocalDate, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val back = next?.start?.toLocalDate()
    val days = back?.let { java.time.temporal.ChronoUnit.DAYS.between(today, it) }
    val wave by rememberInfiniteTransition(label = "sun").animateFloat(
        -6f, 6f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "r",
    )
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(cs.primary, cs.tertiary)))
            .glassSheen(fr.ardoise.app.ui.theme.LocalGlass.current)
            .clickable(onClick = onClick)
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (off.holiday) "${off.label} · pas de cours aujourd'hui" else off.label, color = cs.onPrimary.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Text(if (off.holiday) "Bonnes vacances !" else "Journée spéciale", color = cs.onPrimary, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        back == null -> "Repose-toi bien, tu l'as mérité."
                        days == 1L -> "Reprise demain à ${next.start.hm()} avec ${next.subject.lowercase().cap()}"
                        else -> "Reprise ${back.long().lowercase()} · dans $days jours"
                    },
                    color = cs.onPrimary.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                if (today.monthValue == 12 && today.dayOfMonth >= 20 || today.monthValue == 1 && today.dayOfMonth <= 6) "🎄" else "🏖️",
                fontSize = 44.sp, modifier = Modifier.graphicsLayer { rotationZ = wave },
            )
        }
    }
}

@Composable
private fun NextLessonCard(current: Lesson?, next: Lesson?, now: LocalDateTime, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val lesson = current ?: next
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(cs.primary, cs.tertiary)))
            .glassSheen(fr.ardoise.app.ui.theme.LocalGlass.current)
            .clickable(onClick = onClick)
            .padding(20.dp)
    ) {
        Column {
            val label = when {
                current != null -> "En cours · fin à ${current.end.hm()}"
                next != null && next.start.toLocalDate() == now.toLocalDate() ->
                    "Prochain cours · dans ${minutesLabel(Duration.between(now, next.start).toMinutes().coerceAtLeast(1))}"
                next != null -> "Prochain cours · ${next.start.toLocalDate().relative().lowercase()} à ${next.start.hm()}"
                else -> "Emploi du temps"
            }
            Text(label, color = cs.onPrimary.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            if (lesson == null) {
                Text("Aucun cours à venir", color = cs.onPrimary, style = MaterialTheme.typography.headlineSmall)
                Text("Profitez-en pour souffler un peu.", color = cs.onPrimary.copy(alpha = 0.85f))
            } else {
                Text(
                    lesson.subject.lowercase().cap(), color = cs.onPrimary,
                    style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    InfoChip(Icons.Rounded.Schedule, "${lesson.start.hm()} – ${lesson.end.hm()}")
                    if (lesson.room.isNotBlank()) InfoChip(Icons.Rounded.Place, lesson.room)
                }
                if (lesson.teacher.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    InfoChip(Icons.Rounded.Person, lesson.teacher)
                }
                if (current != null) {
                    val total = Duration.between(current.start, current.end).toMinutes().coerceAtLeast(1)
                    val done = Duration.between(current.start, now).toMinutes()
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = cs.onPrimary, trackColor = cs.onPrimary.copy(alpha = 0.25f),
                        strokeCap = StrokeCap.Round, drawStopIndicator = {},
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoChip(icon: ImageVector, text: String) {
    val c = MaterialTheme.colorScheme.onPrimary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(text, color = c, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatTile(modifier: Modifier, icon: ImageVector, label: String, value: String, color: Color, onClick: () -> Unit) {
    AppCard(modifier, onClick = onClick) {
        Column(Modifier.padding(14.dp)) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = color, modifier = Modifier.size(19.dp)) }
            Spacer(Modifier.height(10.dp))
            Text(value, style = NumberStyle, fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TodayStrip(lessons: List<Lesson>, now: LocalDateTime) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(lessons, key = { it.id + it.start }) { l ->
            val color = subjectColor(l.subjectCode, l.color)
            val past = now.isAfter(l.end)
            val live = !now.isBefore(l.start) && now.isBefore(l.end)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (live) color.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = if (live) androidx.compose.foundation.BorderStroke(1.5.dp, color) else null,
                modifier = Modifier.width(150.dp),
            ) {
                Column(Modifier.padding(12.dp).then(if (past) Modifier.background(Color.Transparent) else Modifier)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            l.start.hm(), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (l.cancelled) {
                            Spacer(Modifier.width(6.dp)); Tag("Annulé", MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        l.subject.lowercase().cap(), style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (past || l.cancelled) 0.5f else 1f),
                    )
                    Text(
                        l.room.ifBlank { " " }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentGradeCard(g: Grade, onClick: () -> Unit) {
    val color = subjectColor(g.subjectCode)
    AppCard(Modifier.width(158.dp), onClick = onClick) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(6.dp))
                Text(
                    g.subjectName.lowercase().cap(), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            GradePill(g.display, g.on20, g.outOf, big = true)
            Spacer(Modifier.height(10.dp))
            Text(g.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(min = 40.dp))
            Text(
                g.date?.short().orEmpty(), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun CompactHomework(h: Homework, onToggle: () -> Unit, onClick: () -> Unit) {
    val color = subjectColor(h.subjectCode)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(36.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(h.subject.lowercase().cap(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (h.isTest) { Spacer(Modifier.width(6.dp)); Tag("Contrôle", MaterialTheme.colorScheme.error) }
            }
            Text(
                h.due.relative(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(checked = h.done, onCheckedChange = { onToggle() })
    }
}

@Composable
internal fun ChevronRight() = Icon(
    Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
    tint = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** The period containing today (non-annual), else the latest one that has grades. */
fun currentPeriod(data: GradesData, today: LocalDate = LocalDate.now()): Period? = Averages.currentPeriod(data, today)
