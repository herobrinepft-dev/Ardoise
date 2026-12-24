package fr.ardoise.app.ui.screens

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Lesson
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Load
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.mondayOf
import fr.ardoise.app.ui.theme.subjectColor
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@Composable
fun AgendaScreen(vm: AppViewModel) {
    val today = LocalDate.now()
    val startMonday = if (today.dayOfWeek == DayOfWeek.SUNDAY) mondayOf(today).plusWeeks(1) else mondayOf(today)
    var mondayEpoch by rememberSaveable { mutableLongStateOf(startMonday.toEpochDay()) }
    val monday = LocalDate.ofEpochDay(mondayEpoch)
    val weeks by vm.weeks.collectAsStateWithLifecycle()
    val daysOff by vm.daysOff.collectAsStateWithLifecycle()
    val week: Load<List<Lesson>> = weeks[monday] ?: Load(loading = true)
    val now = rememberNow()
    val scope = rememberCoroutineScope()

    LaunchedEffect(monday) { vm.loadWeek(monday) }
    // Holidays running into next week: load it too, to tell when lessons start again.
    val friday = monday.plusDays(4)
    LaunchedEffect(monday, daysOff[friday] != null) { if (daysOff[friday] != null) vm.loadWeek(monday.plusWeeks(1)) }
    val allFriends by vm.friends.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.reloadFriends() }
    val friends = remember(allFriends) { allFriends.filter { !it.expired && !it.hidden } }

    val lessons = week.data.orEmpty()
    val hasSaturday = lessons.any { it.start.dayOfWeek == DayOfWeek.SATURDAY }
    val hasSunday = lessons.any { it.start.dayOfWeek == DayOfWeek.SUNDAY }
    val dayCount = if (hasSunday) 7 else if (hasSaturday) 6 else 5
    val days = (0 until dayCount).map { monday.plusDays(it.toLong()) }

    val initialPage = days.indexOf(today).takeIf { it >= 0 } ?: 0
    val pager = rememberPagerState(initialPage = initialPage) { dayCount }

    val fmt = DateTimeFormatter.ofPattern("d MMMM", FR)
    Page(
        title = "Emploi du temps",
        subtitle = "Semaine du ${monday.format(fmt)}",
        refreshing = week.loading && week.data != null,
        onRefresh = { vm.loadWeek(monday, true) },
        actions = {
            IconButton(onClick = { mondayEpoch = monday.minusWeeks(1).toEpochDay(); scope.launch { pager.scrollToPage(0) } }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Semaine précédente")
            }
            if (monday != startMonday) IconButton(onClick = {
                mondayEpoch = startMonday.toEpochDay()
                scope.launch { pager.scrollToPage((today.dayOfWeek.value - 1).coerceIn(0, 4)) }
            }) { Icon(Icons.Rounded.Today, "Aujourd'hui") }
            IconButton(onClick = { mondayEpoch = monday.plusWeeks(1).toEpochDay(); scope.launch { pager.scrollToPage(0) } }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Semaine suivante")
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                days.forEachIndexed { i, d ->
                    val selected = pager.currentPage == i
                    val isToday = d == today
                    val count = lessons.count { it.start.toLocalDate() == d && !it.cancelled }
                    Surface(
                        onClick = { scope.launch { pager.animateScrollToPage(i) } },
                        shape = RoundedCornerShape(16.dp),
                        color = when {
                            selected -> MaterialTheme.colorScheme.primary
                            isToday -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        val fg = when {
                            selected -> MaterialTheme.colorScheme.onPrimary
                            isToday -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                d.dayOfWeek.getDisplayName(TextStyle.SHORT, FR).trimEnd('.').uppercase(),
                                style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.8f),
                            )
                            Text(d.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, color = fg)
                            Box(
                                Modifier.padding(top = 3.dp).size(5.dp).clip(CircleShape)
                                    .background(if (count > 0) fg.copy(alpha = 0.7f) else androidx.compose.ui.graphics.Color.Transparent)
                            )
                        }
                    }
                }
            }

            StatusBanner(week.error, week.offline, week.updated) { vm.loadWeek(monday, true) }

            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                val day = days[page]
                val dayLessons = lessons.filter { it.start.toLocalDate() == day }
                when {
                    week.data == null && week.loading -> Column(Modifier.padding(top = 8.dp)) { SkeletonList(5, 72.dp) }
                    dayLessons.isEmpty() && daysOff[day] != null -> DayOffState(daysOff.getValue(day), daysOff, day)
                    dayLessons.isEmpty() -> EmptyState(
                        Icons.Rounded.WbSunny, "Aucun cours", day.long(),
                    )
                    else -> DayTimeline(dayLessons, now, friends)
                }
            }
        }
    }
}

/** A holiday / day off: a calm, friendly card instead of an empty timetable. */
@Composable
private fun DayOffState(off: fr.ardoise.app.data.DayOff, all: Map<LocalDate, fr.ardoise.app.data.DayOff>, day: LocalDate) {
    // End of the run of consecutive days off containing this day (within the loaded weeks).
    var last = day
    for (i in 1..30L) {
        val d = day.plusDays(i)
        if (all[d] != null) last = d else if (d.dayOfWeek.value < 6) break
    }
    val festive = day.monthValue == 12 && day.dayOfMonth in 20..31 || day.monthValue == 1 && day.dayOfMonth <= 6
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "off")
        val s by pulse.animateFloat(0.94f, 1.06f, androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1800), androidx.compose.animation.core.RepeatMode.Reverse), label = "s")
        Text(if (festive) "🎄" else if (off.holiday) "🏖️" else "📅", fontSize = 64.sp, modifier = Modifier.graphicsLayer { scaleX = s; scaleY = s })
        Spacer(Modifier.height(16.dp))
        Text(off.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(day.long(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (off.holiday) {
            Spacer(Modifier.height(16.dp))
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    if (last > day) "Pas de cours jusqu'au ${last.format(DateTimeFormatter.ofPattern("EEEE d MMMM", FR))} inclus"
                    else "Profite bien de ta journée !",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun DayTimeline(lessons: List<Lesson>, now: LocalDateTime, friends: List<fr.ardoise.app.data.Friends.Friend> = emptyList()) {
    val first = lessons.first().start
    val last = lessons.maxOf { it.end }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
        item {
            Text(
                "${lessons.count { !it.cancelled }} cours · de ${first.hm()} à ${last.hm()}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
        }
        lessons.forEachIndexed { i, l ->
            if (i > 0) {
                val prevEnd = lessons.subList(0, i).maxOf { it.end }
                val gap = Duration.between(prevEnd, l.start).toMinutes()
                if (gap >= 15) item(key = "gap$i") { BreakRow(gap, prevEnd.toLocalTime().hour in 11..13 && gap >= 45) }
            }
            item(key = "l${l.id}_$i") { LessonRow(l, now, remember(l, friends) { fr.ardoise.app.data.Friends.commonWith(l, friends) }) }
        }
    }
}

@Composable
private fun BreakRow(minutes: Long, lunch: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 64.dp, top = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (lunch) Icons.Rounded.Restaurant else Icons.Rounded.Coffee, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "${if (lunch) "Pause déjeuner" else "Pause"} · ${minutesLabel(minutes)}",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun LessonRow(l: Lesson, now: LocalDateTime, with: List<fr.ardoise.app.data.Friends.Friend> = emptyList()) {
    val color = subjectColor(l.subjectCode, l.color)
    val live = !now.isBefore(l.start) && now.isBefore(l.end)
    val past = now.isAfter(l.end)
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.width(52.dp).padding(top = 12.dp), horizontalAlignment = Alignment.End) {
            Text(l.start.hm(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(l.end.hm(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (l.cancelled) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest,
            border = if (live) BorderStroke(2.dp, color) else null,
            modifier = Modifier.weight(1f),
        ) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(Modifier.width(6.dp).fillMaxHeight().background(color.copy(alpha = if (l.cancelled) 0.35f else 1f)))
                Column(Modifier.padding(14.dp).weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            l.subject.lowercase().cap(),
                            style = MaterialTheme.typography.titleMedium,
                            textDecoration = if (l.cancelled) TextDecoration.LineThrough else null,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (past || l.cancelled) 0.55f else 1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (live) { Spacer(Modifier.width(8.dp)); Tag("En cours", color) }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (l.room.isNotBlank()) Meta(Icons.Rounded.Place, l.room)
                        if (l.teacher.isNotBlank()) Meta(Icons.Rounded.Person, l.teacher)
                    }
                    if (with.isNotEmpty() && !l.cancelled) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                                with.take(3).forEach { f -> FriendDot(f, 22.dp) }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Avec " + when (with.size) {
                                    1 -> with[0].name
                                    2 -> "${with[0].name} et ${with[1].name}"
                                    else -> "${with[0].name}, ${with[1].name} +${with.size - 2}"
                                },
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                    if (l.cancelled || l.modified || l.hasHomework || l.group.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (l.cancelled) Tag("Annulé", MaterialTheme.colorScheme.error)
                            if (l.modified && !l.cancelled) Tag("Modifié", MaterialTheme.colorScheme.tertiary)
                            if (l.hasHomework) Tag("Devoir", MaterialTheme.colorScheme.primary)
                            if (l.group.isNotBlank()) Tag(l.group, MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Meta(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
