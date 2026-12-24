package fr.ardoise.app.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Focus
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun FocusScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Focus.load(ctx); vm.loadHomework() }
    val st by Focus.state.collectAsStateWithLifecycle()
    val stats by Focus.stats.collectAsStateWithLifecycle()
    val subjects by Focus.subjects.collectAsStateWithLifecycle()
    val homework by vm.homework.collectAsStateWithLifecycle()
    var length by remember { mutableIntStateOf(Focus.focusMinutes(ctx)) }
    var subject by remember { mutableStateOf(st.subject) }

    // Second-by-second clock while a phase runs.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(st.phase, st.paused) {
        while (st.phase != Focus.Phase.IDLE && !st.paused) {
            now = System.currentTimeMillis()
            Focus.tick(ctx)
            delay(250)
        }
    }

    // Subjects worth revising: upcoming homework and tests first.
    val suggestions = remember(homework.data) {
        homework.data.orEmpty().filter { !it.done && !it.due.isBefore(LocalDate.now()) }
            .sortedWith(compareBy({ !it.isTest }, { it.due }))
            .map { it.subject.lowercase().replaceFirstChar { c -> c.titlecase() } }.distinct().take(8)
    }

    val running = st.phase != Focus.Phase.IDLE
    val left = if (running) st.left(now) else length * 60_000L
    val total = if (running) st.total.coerceAtLeast(1) else length * 60_000L
    val fraction = if (running) left.toFloat() / total else 1f
    val today = LocalDate.now()
    val todayMin = stats[today] ?: 0
    val week = (0..6).map { today.minusDays((6 - it).toLong()) }
    val weekMin = week.sumOf { stats[it] ?: 0 }
    val streak = Focus.streak(stats)

    Page(title = "Mode révision", subtitle = "Concentre-toi, Ardoise s'occupe du chrono", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    TimerRing(fraction, st.phase, st.paused)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when {
                                st.paused -> "En pause"
                                st.phase == Focus.Phase.FOCUS -> "Concentration"
                                st.phase == Focus.Phase.BREAK -> "Pause"
                                else -> "Prêt ?"
                            },
                            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val sec = (left + 999) / 1000
                        Text(
                            "%02d:%02d".format(sec / 60, sec % 60),
                            fontSize = 60.sp, fontWeight = FontWeight.Light, fontFamily = FontFamily.Monospace,
                        )
                        if (running && st.subject.isNotBlank()) Text(st.subject, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (running) Text(
                            "Session ${st.cycle + if (st.phase == Focus.Phase.FOCUS) 1 else 0} · pause longue toutes les 4",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    if (!running) {
                        Button(onClick = { Focus.start(ctx, subject) }, modifier = Modifier.height(56.dp).weight(1f)) {
                            Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Commencer", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        FilledTonalButton(onClick = { if (st.paused) Focus.resume(ctx) else Focus.pause(ctx) }, modifier = Modifier.height(56.dp).weight(1f)) {
                            Icon(if (st.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null)
                            Spacer(Modifier.width(6.dp)); Text(if (st.paused) "Reprendre" else "Pause")
                        }
                        OutlinedButton(onClick = { Focus.skip(ctx) }, modifier = Modifier.height(56.dp)) {
                            Icon(Icons.Rounded.SkipNext, "Passer")
                        }
                        OutlinedButton(onClick = { Focus.stop(ctx) }, modifier = Modifier.height(56.dp)) {
                            Icon(Icons.Rounded.Stop, "Arrêter")
                        }
                    }
                }
            }
            if (!running) {
                item { SectionTitle("Durée d'une session") }
                item {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Focus.durations.forEachIndexed { i, m ->
                            SegmentedButton(
                                selected = length == m,
                                onClick = { length = m; Focus.setFocusMinutes(ctx, m) },
                                shape = SegmentedButtonDefaults.itemShape(i, Focus.durations.size),
                            ) { Text("$m min") }
                        }
                    }
                }
                item { SectionTitle("Je révise…") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip(selected = subject.isBlank(), onClick = { subject = "" }, label = { Text("Un peu de tout") }) }
                        items(suggestions) { s -> FilterChip(selected = subject == s, onClick = { subject = s }, label = { Text(s) }) }
                    }
                }
            }
            item { SectionTitle("Mes statistiques") }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(Modifier.weight(1f), "Aujourd'hui", minutesLabel(todayMin.toLong()))
                    StatTile(Modifier.weight(1f), "7 jours", minutesLabel(weekMin.toLong()))
                    StatTile(Modifier.weight(1f), "Série", if (streak == 0) "—" else "$streak j 🔥")
                }
            }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    WeekBars(week.map { it to (stats[it] ?: 0) })
                }
            }
            if (subjects.isNotEmpty()) {
                item { SectionTitle("Par matière") }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val max = subjects.values.max().coerceAtLeast(1)
                            subjects.entries.sortedByDescending { it.value }.take(6).forEach { (s, m) ->
                                Column {
                                    Row {
                                        Text(s, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        Text(minutesLabel(m.toLong()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    }
                                    LinearProgressIndicator(
                                        progress = { m.toFloat() / max }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp),
                                        strokeCap = StrokeCap.Round, drawStopIndicator = {},
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    "Astuce : le chrono continue même si tu quittes Ardoise. Une notification te prévient à la fin de chaque session et de chaque pause.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun TimerRing(fraction: Float, phase: Focus.Phase, paused: Boolean) {
    val anim by animateFloatAsState(fraction, tween(400), label = "ring")
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val breathe = rememberInfiniteTransition(label = "b")
    val glow by breathe.animateFloat(0.92f, 1.04f, infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "g")
    val running = phase != Focus.Phase.IDLE && !paused
    val color = if (phase == Focus.Phase.BREAK) tertiary else primary
    Canvas(Modifier.size(280.dp)) {
        val stroke = 18.dp.toPx()
        val r = size.minDimension / 2 - stroke
        val c = Offset(size.width / 2, size.height / 2)
        if (running) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.18f), color.copy(alpha = 0f)), c, r * 1.25f * glow), r * 1.25f * glow, c)
        drawCircle(track, r, c, style = Stroke(stroke))
        drawArc(
            Brush.sweepGradient(listOf(color.copy(alpha = 0.6f), color, color.copy(alpha = 0.6f)), c),
            -90f, 360f * anim, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun StatTile(modifier: Modifier, label: String, value: String) {
    AppCard(modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WeekBars(days: List<Pair<LocalDate, Int>>) {
    val max = days.maxOf { it.second }.coerceAtLeast(25)
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Row(Modifier.fillMaxWidth().height(150.dp).padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        days.forEach { (d, m) ->
            val h by animateFloatAsState(m.toFloat() / max, tween(700), label = "bar")
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                if (m > 0) Text("$m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.width(18.dp).weight(1f, fill = false).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
                        val bh = size.height * h
                        drawRoundRect(primary, Offset(0f, size.height - bh), Size(size.width, bh), androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
                    }
                }
                Text(
                    d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.FRANCE),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (d == LocalDate.now()) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
