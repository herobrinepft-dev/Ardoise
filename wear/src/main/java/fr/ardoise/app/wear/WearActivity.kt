package fr.ardoise.app.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.*
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// ======================= Style helpers =======================

private val FR = Locale.FRANCE
private val HM = DateTimeFormatter.ofPattern("HH:mm")

private val ArdoiseColors = ColorScheme(
    primary = Color(0xFFB4B4FF),
    primaryDim = Color(0xFF9696E8),
    primaryContainer = Color(0xFF34318A),
    onPrimary = Color(0xFF1A1650),
    onPrimaryContainer = Color(0xFFE3E1FF),
    secondary = Color(0xFFE3B8FF),
    secondaryContainer = Color(0xFF4A2D63),
    onSecondaryContainer = Color(0xFFF5E3FF),
    tertiary = Color(0xFF7DE3C8),
    tertiaryContainer = Color(0xFF1C4C42),
    onTertiaryContainer = Color(0xFFB9F5E4),
    surfaceContainerLow = Color(0xFF16151F),
    surfaceContainer = Color(0xFF1F1E2C),
    surfaceContainerHigh = Color(0xFF2A2939),
    onSurface = Color(0xFFF1EFFF),
    onSurfaceVariant = Color(0xFFC6C3DC),
    outline = Color(0xFF8E8BA6),
    outlineVariant = Color(0xFF45435A),
)

/** Same 11 seeds as the phone (fr.ardoise.app.data.Palettes). */
private val WearPalettes = listOf(
    0xFF4F46E5, 0xFF0284C7, 0xFF059669, 0xFFE5484D, 0xFF8B5CF6, 0xFFD97706,
    0xFFDB2777, 0xFF0D9488, 0xFF3F7D3A, 0xFF1E40AF, 0xFF57534E, 0xFFA21CAF,
)

private fun paletteScheme(seed: Long): ColorScheme {
    val h = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(seed.toInt(), it) }
    fun t(l: Float, s: Float = 1f, shift: Float = 0f) =
        Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf((h[0] + shift + 360f) % 360f, (h[1] * s).coerceIn(0f, 1f), l)))
    return ColorScheme(
        primary = t(0.80f), primaryDim = t(0.70f), primaryContainer = t(0.30f, 0.8f),
        onPrimary = t(0.15f), onPrimaryContainer = t(0.92f),
        secondary = t(0.82f, 0.5f), secondaryContainer = t(0.26f, 0.45f), onSecondaryContainer = t(0.92f, 0.4f),
        tertiary = t(0.80f, 0.8f, 55f), tertiaryContainer = t(0.26f, 0.7f, 55f), onTertiaryContainer = t(0.92f, 0.7f, 55f),
        surfaceContainerLow = t(0.08f, 0.2f), surfaceContainer = t(0.12f, 0.2f), surfaceContainerHigh = t(0.17f, 0.2f),
        onSurface = t(0.96f, 0.2f), onSurfaceVariant = t(0.80f, 0.15f), outline = t(0.58f, 0.15f), outlineVariant = t(0.30f, 0.15f),
    )
}

private val SubjectPalette = listOf(
    0xFF818CF8, 0xFF38BDF8, 0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0xFFF472B6,
    0xFFA78BFA, 0xFF2DD4BF, 0xFFFB923C, 0xFFA3E635, 0xFF22D3EE, 0xFFC084FC,
).map { Color(it) }

private fun subjectColor(code: String, ed: String = ""): Color {
    if (ed.length == 7 && ed.startsWith("#")) runCatching { return Color(android.graphics.Color.parseColor(ed)) }
    return SubjectPalette[abs(code.uppercase().hashCode()) % SubjectPalette.size]
}

private fun gradeColor(on20: Double?): Color = when {
    on20 == null -> Color(0xFFC6C3DC)
    on20 >= 16 -> Color(0xFF4ADE80)
    on20 >= 12 -> Color(0xFF38BDF8)
    on20 >= 10 -> Color(0xFFFBBF24)
    else -> Color(0xFFF87171)
}

private fun fmt(v: Double?): String =
    if (v == null) "—" else String.format(FR, "%.2f", v).trimEnd('0').trimEnd(',')

private fun String.cap() = lowercase(FR).replaceFirstChar { it.titlecase(FR) }

private fun dayLabel(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Aujourd'hui"
    LocalDate.now().plusDays(1) -> "Demain"
    else -> d.format(DateTimeFormatter.ofPattern("EEEE d MMM", FR)).cap()
}

private fun minutes(m: Long) = if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}"

@Composable
private fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = LocalDateTime.now() } }
    return now
}

// ======================= Activity =======================

class WearActivity : ComponentActivity() {
    private val listener = DataClient.OnDataChangedListener { SummaryStore.onDataChanged(applicationContext, it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SummaryStore.load(applicationContext)
        setContent {
            val dynamic = remember { runCatching { dynamicColorScheme(this) }.getOrNull() }
            val summary = SummaryStore.summary.collectAsStateWithLifecycle().value
            val palette = summary?.palette ?: 0
            val festive = summary?.festive == true
            val scheme = remember(palette, dynamic, festive) {
                when {
                    festive -> paletteScheme(0xFF1B6B43).copy(
                        tertiary = Color(0xFFF59AAE), tertiaryContainer = Color(0xFF7A1530), onTertiaryContainer = Color(0xFFFDE2E7),
                        secondary = Color(0xFFE7C873), secondaryContainer = Color(0xFF5A4414), onSecondaryContainer = Color(0xFFF8E7B9),
                    )
                    palette < 0 -> dynamic ?: ArdoiseColors
                    palette == 0 -> ArdoiseColors
                    else -> paletteScheme(WearPalettes.getOrElse(palette) { WearPalettes[0] })
                }
            }
            MaterialTheme(colorScheme = scheme) {
                AppScaffold { WearApp() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Wearable.getDataClient(this).addListener(listener)
    }

    override fun onPause() {
        super.onPause()
        Wearable.getDataClient(this).removeListener(listener)
    }
}

@Composable
private fun WearApp() {
    val ctx = LocalContext.current
    val summary by SummaryStore.summary.collectAsStateWithLifecycle()
    val nav = rememberSwipeDismissableNavController()
    LaunchedEffect(Unit) { SummaryStore.fetch(ctx) }
    val s = summary

    SwipeDismissableNavHost(navController = nav, startDestination = "home") {
        composable("home") { HomeScreen(s) { nav.navigate(it) } }
        composable("grades") { s?.let { GradesScreen(it, open = { r -> nav.navigate(r) }) } }
        composable("subjects") { s?.let { SubjectsScreen(it) { code -> nav.navigate("subject/$code") } } }
        composable("subject/{code}") { e ->
            val code = e.arguments?.getString("code").orEmpty()
            s?.let { SubjectScreen(it, code) { i -> nav.navigate("grade/$i") } }
        }
        composable("grade/{i}") { e ->
            val i = e.arguments?.getString("i")?.toIntOrNull() ?: 0
            s?.grades?.getOrNull(i)?.let { GradeScreen(it) }
        }
        composable("agenda") { s?.let { AgendaScreen(it) } }
        composable("homework") { s?.let { HomeworkScreen(it) { id -> nav.navigate("hw/$id") } } }
        composable("hw/{id}") { e ->
            val id = e.arguments?.getString("id")?.toIntOrNull() ?: 0
            s?.homework?.firstOrNull { it.id == id }?.let { HomeworkDetail(it) }
        }
        composable("messages") { s?.let { MessagesScreen(it) { i -> nav.navigate("msg/$i") } } }
        composable("msg/{i}") { e ->
            val i = e.arguments?.getString("i")?.toIntOrNull() ?: 0
            s?.messages?.getOrNull(i)?.let { MessageDetail(it) }
        }
        composable("life") { s?.let { LifeScreen(it) } }
    }
}

// ======================= Building blocks =======================

/** A screen made of a TransformingLazyColumn whose items morph as they scroll to the edges. */
@Composable
private fun ListPage(
    edgeButton: (@Composable BoxScope.() -> Unit)? = null,
    content: TransformingLazyColumnScope.(spec: androidx.wear.compose.material3.lazy.TransformationSpec) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    if (edgeButton != null) {
        ScreenScaffold(scrollState = state, edgeButton = edgeButton) { padding ->
            TransformingLazyColumn(
                state = state, contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) { content(spec) }
        }
    } else {
        ScreenScaffold(scrollState = state) { padding ->
            TransformingLazyColumn(
                state = state, contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) { content(spec) }
        }
    }
}

@Composable
private fun Ring(progress: Float, color: Color, size: Dp, stroke: Dp = 5.dp, content: @Composable BoxScope.() -> Unit = {}) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxSize(),
            colors = ProgressIndicatorDefaults.colors(indicatorColor = color, trackColor = color.copy(alpha = 0.18f)),
            strokeWidth = stroke,
        )
        content()
    }
}

@Composable
private fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

@Composable
private fun IconBadge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(30.dp).clip(CircleShape).background(tint.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Header(text: String) {
    ListHeader { Text(text, textAlign = TextAlign.Center) }
}

// ======================= Home =======================

@Composable
private fun HomeScreen(s: Summary?, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var syncing by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf<String?>(null) }
    val now = rememberNow()

    val spin = rememberInfiniteTransition(label = "spin")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "a")

    ListPage(
        edgeButton = {
            EdgeButton(
                onClick = {
                    if (syncing) return@EdgeButton
                    syncing = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch {
                        val ok = SummaryStore.requestRefresh(ctx)
                        syncMsg = if (ok) "Synchronisation demandée" else "Téléphone injoignable"
                        delay(if (ok) 6000 else 1500)
                        syncing = false
                    }
                },
                buttonSize = EdgeButtonSize.Medium,
            ) {
                Icon(
                    Icons.Rounded.Sync, "Actualiser",
                    modifier = Modifier.size(24.dp).then(if (syncing) Modifier.rotate(angle) else Modifier),
                )
            }
        },
    ) { spec ->
        item {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when {
                        s == null || s.student.isBlank() -> "Ardoise"
                        s.festive -> "Joyeuses fêtes ${s.student} 🎄"
                        else -> "Salut ${s.student} 👋"
                    },
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (s?.festive == true) {
                    val today = LocalDate.now()
                    if (today.monthValue == 12 && today.dayOfMonth <= 25) {
                        val n = 25 - today.dayOfMonth
                        Text(
                            if (n == 0) "Joyeux Noël ! 🎁" else if (n == 1) "Noël demain ✨" else "Noël dans $n jour${if (n > 1) "s" else ""} ✨",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
                Text(
                    LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", FR)).cap(),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (s == null) {
            item {
                Text(
                    "Ouvrez Ardoise sur votre téléphone et connectez-vous pour synchroniser la montre.",
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            return@ListPage
        }

        item { NowCard(s, now, SurfaceTransformation(spec), Modifier.transformedHeight(this, spec)) { open("agenda") } }

        item {
            Card(
                onClick = { open("grades") },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ring(((s.general ?: 0.0) / 20).toFloat(), gradeColor(s.general), 48.dp, 4.dp) {
                        Text(fmt(s.general), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = gradeColor(s.general))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Moyenne", style = MaterialTheme.typography.titleSmall)
                        Text(
                            listOfNotNull(s.classGeneral?.let { "Classe ${fmt(it)}" }, s.period.ifBlank { null }).joinToString(" · "),
                            style = MaterialTheme.typography.bodyExtraSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        val todo = s.todo
        val tests = todo.count { it.test }
        item {
            FilledTonalButton(
                onClick = { open("homework") },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
                icon = { Icon(Icons.Rounded.TaskAlt, null) },
                label = { Text("Devoirs") },
                secondaryLabel = {
                    Text(
                        if (todo.isEmpty()) "Tout est fait ✓"
                        else "${todo.size} à faire${if (tests > 0) " · $tests contrôle${if (tests > 1) "s" else ""}" else ""}"
                    )
                },
            )
        }
        val today = s.lessons.filter { it.start.toLocalDate() == LocalDate.now() && !it.cancelled }
        item {
            FilledTonalButton(
                onClick = { open("agenda") },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
                icon = { Icon(Icons.Rounded.CalendarMonth, null) },
                label = { Text("Agenda") },
                secondaryLabel = {
                    Text(
                        if (today.isEmpty()) "Pas de cours aujourd'hui"
                        else "${today.size} cours · fin ${today.maxOf { it.end }.format(HM)}"
                    )
                },
            )
        }
        item {
            FilledTonalButton(
                onClick = { open("messages") },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
                icon = { Icon(if (s.unread > 0) Icons.Rounded.MarkEmailUnread else Icons.Rounded.Mail, null) },
                label = { Text("Messages") },
                secondaryLabel = { Text(if (s.unread > 0) "${s.unread} non lu${if (s.unread > 1) "s" else ""}" else "Aucun non lu") },
            )
        }
        item {
            FilledTonalButton(
                onClick = { open("life") },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
                icon = { Icon(Icons.Rounded.EventBusy, null) },
                label = { Text("Vie scolaire") },
                secondaryLabel = { Text("${s.absences} abs. · ${s.delays} retard${if (s.delays > 1) "s" else ""}") },
            )
        }
        item {
            val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(s.updated), ZoneId.systemDefault())
            Text(
                syncMsg ?: "Synchro ${if (t.toLocalDate() == LocalDate.now()) "à ${t.format(HM)}" else "le ${t.format(DateTimeFormatter.ofPattern("d/MM HH:mm"))}"}",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun NowCard(
    s: Summary,
    now: LocalDateTime,
    tr: SurfaceTransformation,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val next = s.nextLesson(now)
    val cs = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        transformation = tr,
        colors = CardDefaults.cardColors(containerColor = cs.primaryContainer),
    ) {
        if (next == null) {
            Text("Aucun cours à venir", style = MaterialTheme.typography.titleSmall, color = cs.onPrimaryContainer)
            Text("Profite de ton temps libre", style = MaterialTheme.typography.bodyExtraSmall, color = cs.onPrimaryContainer.copy(alpha = 0.8f))
            return@Card
        }
        val live = !now.isBefore(next.start)
        val color = subjectColor(next.code, next.color)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val progress = if (live) {
                Duration.between(next.start, now).toMinutes().toFloat() / Duration.between(next.start, next.end).toMinutes().coerceAtLeast(1)
            } else {
                val until = Duration.between(now, next.start).toMinutes()
                if (until <= 60) 1f - until / 60f else 0f
            }
            Ring(progress, color, 40.dp, 4.dp) {
                Icon(if (live) Icons.Rounded.PlayArrow else Icons.Rounded.Schedule, null, tint = color, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    when {
                        live -> "EN COURS · ${minutes(Duration.between(now, next.end).toMinutes())}"
                        next.start.toLocalDate() == now.toLocalDate() -> {
                            val m = Duration.between(now, next.start).toMinutes()
                            if (m <= 90) "DANS ${minutes(m).uppercase(FR)}" else "À ${next.start.format(HM)}"
                        }
                        else -> "${dayLabel(next.start.toLocalDate()).uppercase(FR)} ${next.start.format(HM)}"
                    },
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    color = cs.onPrimaryContainer.copy(alpha = 0.85f),
                )
                Text(
                    next.subject.cap(), style = MaterialTheme.typography.titleSmall, color = cs.onPrimaryContainer,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf("${next.start.format(HM)}–${next.end.format(HM)}", next.room).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyExtraSmall, color = cs.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
        }
    }
}

// ======================= Grades =======================

@Composable
private fun GradesScreen(s: Summary, open: (String) -> Unit) {
    ListPage(
        edgeButton = {
            EdgeButton(onClick = { open("subjects") }, buttonSize = EdgeButtonSize.Small) { Text("Matières") }
        },
    ) { spec ->
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Ring(((s.general ?: 0.0) / 20).toFloat(), gradeColor(s.general), 96.dp, 7.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(fmt(s.general), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = gradeColor(s.general))
                        Text("/20", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    listOfNotNull(s.period.ifBlank { null }, s.classGeneral?.let { "classe ${fmt(it)}" }).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        item { Header("Dernières notes") }
        s.grades.take(20).forEachIndexed { i, g ->
            item { GradeRow(g, SurfaceTransformation(spec), Modifier.transformedHeight(this, spec)) { open("grade/$i") } }
        }
        if (s.grades.isEmpty()) item { Text("Aucune note", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun GradeRow(g: WGrade, tr: SurfaceTransformation, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier.fillMaxWidth(), transformation = tr) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(subjectColor(g.code), 7.dp)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        g.subject.cap(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(g.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(gradeColor(g.on20).copy(alpha = 0.18f))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(
                    g.value + if (g.outOf != 20.0) "/${fmt(g.outOf)}" else "",
                    fontWeight = FontWeight.Bold, fontSize = 15.sp, color = gradeColor(g.on20),
                )
            }
        }
    }
}

@Composable
private fun SubjectsScreen(s: Summary, open: (String) -> Unit) {
    ListPage { spec ->
        item { Header("Matières") }
        s.subjects.sortedByDescending { it.avg }.forEach { sub ->
            item {
                Button(
                    onClick = { open(sub.code) },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    icon = {
                        Ring((sub.avg / 20).toFloat(), gradeColor(sub.avg), 30.dp, 3.dp)
                    },
                    label = { Text(sub.name.cap(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            "${fmt(sub.avg)}${sub.classAvg?.let { " · cl. ${fmt(it)}" }.orEmpty()}",
                            color = gradeColor(sub.avg),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun SubjectScreen(s: Summary, code: String, openGrade: (Int) -> Unit) {
    val sub = s.subjects.firstOrNull { it.code == code }
    val grades = s.grades.withIndex().filter { it.value.code == code }
    ListPage { spec ->
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    (sub?.name ?: grades.firstOrNull()?.value?.subject ?: code).cap(),
                    style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                    color = subjectColor(code), maxLines = 2,
                )
                Spacer(Modifier.height(6.dp))
                Ring(((sub?.avg ?: 0.0) / 20).toFloat(), gradeColor(sub?.avg), 70.dp, 6.dp) {
                    Text(fmt(sub?.avg), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = gradeColor(sub?.avg))
                }
                sub?.classAvg?.let {
                    Text("Classe ${fmt(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Header("${grades.size} note${if (grades.size > 1) "s" else ""}") }
        grades.forEach { (i, g) ->
            item { GradeRow(g, SurfaceTransformation(spec), Modifier.transformedHeight(this, spec)) { openGrade(i) } }
        }
    }
}

@Composable
private fun GradeScreen(g: WGrade) {
    ListPage { _ ->
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(g.subject.cap(), style = MaterialTheme.typography.labelMedium, color = subjectColor(g.code))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(g.value, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = gradeColor(g.on20))
                    Text("/${fmt(g.outOf)}", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp, start = 2.dp))
                }
                Text(g.title, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
                Text(
                    listOfNotNull(g.type.ifBlank { null }, g.date?.format(DateTimeFormatter.ofPattern("d MMMM", FR))).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
        if (g.outOf != 20.0 && g.on20 != null) item { InfoLine("Sur 20", fmt(g.on20)) }
        item { InfoLine("Coefficient", fmt(g.coef)) }
        g.classAvg?.let { item { InfoLine("Moy. classe", fmt(it)) } }
        g.min?.let { item { InfoLine("Plus basse", fmt(it)) } }
        g.max?.let { item { InfoLine("Plus haute", fmt(it)) } }
        if (!g.significant) item { InfoLine("Comptée", "Non") }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
    }
}

// ======================= Agenda =======================

@Composable
private fun AgendaScreen(s: Summary) {
    val days = s.lessons.map { it.start.toLocalDate() }.distinct().sorted().ifEmpty { listOf(LocalDate.now()) }
    val pager = rememberPagerState { days.size }
    val now = rememberNow()
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val day = days[page]
            val lessons = s.lessons.filter { it.start.toLocalDate() == day }
            ListPage { spec ->
                item {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(dayLabel(day), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (lessons.isNotEmpty()) Text(
                            "${lessons.count { !it.cancelled }} cours · ${lessons.first().start.format(HM)}–${lessons.maxOf { it.end }.format(HM)}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (lessons.isEmpty()) item {
                    Text("Aucun cours", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp))
                }
                lessons.forEach { l ->
                    item { LessonCard(l, now, SurfaceTransformation(spec), Modifier.transformedHeight(this, spec)) }
                }
            }
        }
        if (days.size > 1) {
            HorizontalPageIndicator(pagerState = pager, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun LessonCard(l: WLesson, now: LocalDateTime, tr: SurfaceTransformation, modifier: Modifier) {
    val color = subjectColor(l.code, l.color)
    val live = !now.isBefore(l.start) && now.isBefore(l.end)
    val past = !now.isBefore(l.end)
    Card(
        onClick = {},
        modifier = modifier.fillMaxWidth().then(if (live) Modifier.border(2.dp, color, RoundedCornerShape(26.dp)) else Modifier),
        transformation = tr,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(34.dp).clip(CircleShape).background(color.copy(alpha = if (l.cancelled || past) 0.4f else 1f)))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${l.start.format(HM)} – ${l.end.format(HM)}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    l.subject.cap(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (l.cancelled) TextDecoration.LineThrough else null,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (past || l.cancelled) 0.55f else 1f),
                )
                Text(
                    if (l.cancelled) "Annulé" else listOf(l.room, l.teacher).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = if (l.cancelled) Color(0xFFF87171) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (l.with.isNotBlank() && !l.cancelled) Text(
                    "👥 Avec ${l.with}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (live) {
            val p = Duration.between(l.start, now).toMinutes().toFloat() / Duration.between(l.start, l.end).toMinutes().coerceAtLeast(1)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { p.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                colors = ProgressIndicatorDefaults.colors(indicatorColor = color, trackColor = color.copy(alpha = 0.2f)),
            )
        }
    }
}

// ======================= Homework =======================

@Composable
private fun HomeworkScreen(s: Summary, open: (Int) -> Unit) {
    val list = s.homework
    ListPage { spec ->
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Devoirs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                if (list.isNotEmpty()) {
                    val done = list.count { it.done }
                    Text("$done / ${list.size} faits", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (list.isEmpty()) item { Text("Aucun devoir à venir 🎉", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp)) }
        list.groupBy { it.due }.toSortedMap().forEach { (d, items) ->
            item { Header(dayLabel(d)) }
            items.forEach { h ->
                item {
                    Card(
                        onClick = { open(h.id) },
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Dot(subjectColor(h.code))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                h.subject.cap(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textDecoration = if (h.done) TextDecoration.LineThrough else null,
                            )
                            Icon(
                                if (h.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                                tint = if (h.done) Color(0xFF4ADE80) else MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp),
                            )
                        }
                        if (h.test) Text("CONTRÔLE", style = MaterialTheme.typography.labelSmall, color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                        if (h.text.isNotBlank()) Text(
                            h.text.replace("\n", " "), style = MaterialTheme.typography.bodyExtraSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeworkDetail(h: WHomework) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var error by remember { mutableStateOf<String?>(null) }
    ListPage(
        edgeButton = {
            EdgeButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch {
                        val ok = SummaryStore.setHomeworkDone(ctx, h.id, !h.done)
                        error = if (ok) null else "Téléphone injoignable"
                    }
                },
                buttonSize = EdgeButtonSize.Medium,
                colors = if (h.done) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
            ) {
                Icon(if (h.done) Icons.Rounded.Undo else Icons.Rounded.Check, null, Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (h.done) "À refaire" else "Fait")
            }
        },
    ) { _ ->
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(subjectColor(h.code))
                    Spacer(Modifier.width(6.dp))
                    Text(h.subject.cap(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "Pour ${dayLabel(h.due).lowercase(FR)}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (h.test) Text("CONTRÔLE", style = MaterialTheme.typography.labelSmall, color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                if (h.done) Text("✓ Fait", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4ADE80))
            }
        }
        item {
            Text(
                h.text.ifBlank { "Pas de détail disponible." },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        error?.let { e -> item { Text(e, color = Color(0xFFF87171), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } }
    }
}

// ======================= Messages =======================

@Composable
private fun MessagesScreen(s: Summary, open: (Int) -> Unit) {
    ListPage { spec ->
        item { Header("Messages") }
        if (s.messages.isEmpty()) item { Text("Aucun message", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
        s.messages.forEachIndexed { i, m ->
            item {
                TitleCard(
                    onClick = { open(i) },
                    title = {
                        Text(
                            m.from, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (m.read) FontWeight.Normal else FontWeight.Bold,
                        )
                    },
                    time = {
                        m.date?.let {
                            Text(if (it.toLocalDate() == LocalDate.now()) it.format(HM) else it.format(DateTimeFormatter.ofPattern("d/MM")))
                        }
                    },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!m.read) { Dot(MaterialTheme.colorScheme.primary, 6.dp); Spacer(Modifier.width(5.dp)) }
                        Text(m.subject, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageDetail(m: WMessage) {
    ListPage { _ ->
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Mail, null, tint = MaterialTheme.colorScheme.primary)
                Text(m.from, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                m.date?.let {
                    Text(
                        it.format(DateTimeFormatter.ofPattern("EEEE d MMMM · HH:mm", FR)).cap(),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
            }
        }
        item { Text(m.subject, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(8.dp)) }
        item {
            Text(
                "Le contenu complet est disponible dans Ardoise sur votre téléphone.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ======================= Vie scolaire =======================

@Composable
private fun LifeScreen(s: Summary) {
    ListPage { spec ->
        item { Header("Vie scolaire") }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Counter(s.absences, "Abs.", Color(0xFFFBBF24))
                Counter(s.unjustified, "Non just.", Color(0xFFF87171))
                Counter(s.delays, "Retards", Color(0xFF38BDF8))
            }
        }
        if (s.sanctions > 0) item {
            Text("${s.sanctions} sanction${if (s.sanctions > 1) "s" else ""}", style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFF87171), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        if (s.events.isNotEmpty()) item { Header("Récemment") }
        s.events.forEach { e ->
            item {
                Card(
                    onClick = {},
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(
                            if (e.kind.equals("Retard", true)) Icons.Rounded.Timer else Icons.Rounded.EventBusy,
                            if (e.justified) Color(0xFF4ADE80) else Color(0xFFF87171),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(e.kind.ifBlank { "Absence" }, style = MaterialTheme.typography.titleSmall)
                            Text(e.date, style = MaterialTheme.typography.bodyExtraSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            Text(
                                if (e.justified) "Justifiée" else "Non justifiée", style = MaterialTheme.typography.labelSmall,
                                color = if (e.justified) Color(0xFF4ADE80) else Color(0xFFF87171),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Counter(n: Int, label: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Text("$n", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = color)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
