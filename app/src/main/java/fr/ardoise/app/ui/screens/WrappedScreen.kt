package fr.ardoise.app.ui.screens

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Averages
import fr.ardoise.app.data.EasterEggs
import fr.ardoise.app.data.Focus
import fr.ardoise.app.data.Grade
import fr.ardoise.app.data.GradesData
import fr.ardoise.app.data.Homework
import fr.ardoise.app.data.Lesson
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================================
//  Ardoise Wrapped: the year told as an animated story, with background music.
//  Everything is computed on the phone from data already loaded; nothing is sent anywhere.
// =====================================================================================

private const val PAGE_MS = 7500
private const val ASSET = "wrapped/music.mp3"
private const val ASSET_LABEL = "wrapped/music.txt"

// ---------- Music ----------

/** Background music: a track chosen by the user, or the personal one packaged with the app. */
private class WrappedPlayer(private val ctx: Context) {
    private var mp: MediaPlayer? = null
    private var fade: Job? = null
    var label: String? = null
        private set
    val playing get() = runCatching { mp?.isPlaying == true }.getOrDefault(false)

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("wrapped", Context.MODE_PRIVATE)
        fun savedUri(ctx: Context): Uri? = prefs(ctx).getString("music", null)?.let(Uri::parse)
        fun save(ctx: Context, uri: Uri?) = prefs(ctx).edit().putString("music", uri?.toString()).apply()
    }

    /** Prepares a track (blocking, call off the main thread). Returns false when nothing can be played. */
    fun load(uri: Uri?): Boolean {
        release()
        val p = MediaPlayer()
        val meta = MediaMetadataRetriever()
        return try {
            p.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            var fallback: String? = null
            if (uri != null) {
                p.setDataSource(ctx, uri)
                runCatching { meta.setDataSource(ctx, uri) }
                fallback = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
                    }
                }.getOrNull()
            } else {
                ctx.assets.openFd(ASSET).use { fd ->
                    p.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                    runCatching { meta.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
                }
                fallback = runCatching { ctx.assets.open(ASSET_LABEL).bufferedReader().use { it.readText().trim() } }.getOrNull()
            }
            p.isLooping = true
            p.prepare()
            val artist = runCatching { meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) }.getOrNull()
            val title = runCatching { meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) }.getOrNull()
            label = fallback?.takeIf { it.isNotBlank() }
                ?: listOfNotNull(artist, title).filter { it.isNotBlank() }.joinToString(" — ").ifBlank { "Ta musique" }
            mp = p
            true
        } catch (e: Exception) {
            p.release(); label = null; false
        } finally {
            runCatching { meta.release() }
        }
    }

    fun play(scope: CoroutineScope) {
        val p = mp ?: return
        fade?.cancel()
        fade = scope.launch {
            runCatching { p.setVolume(0f, 0f); if (!p.isPlaying) p.start() }
            for (i in 1..25) { delay(70); val v = (i / 25f).pow(2); runCatching { p.setVolume(v, v) } }
        }
    }

    fun pause(scope: CoroutineScope, then: () -> Unit = {}) {
        val p = mp ?: return then()
        fade?.cancel()
        fade = scope.launch {
            for (i in 14 downTo 0) { delay(30); val v = (i / 15f).pow(2); runCatching { p.setVolume(v, v) } }
            runCatching { if (p.isPlaying) p.pause() }
            then()
        }
    }

    fun release() {
        fade?.cancel()
        mp?.let { runCatching { it.stop() }; it.release() }
        mp = null
    }
}

// ---------- Stats ----------

private data class Persona(val emoji: String, val title: String, val text: String)

private data class WStats(
    val name: String,
    val year: Int,
    val gradeValues: List<Double>,
    val above15: Int,
    val period: String?,
    val general: Double?,
    val top: List<Pair<String, Double>>,
    val bestGrade: Grade?,
    val evo: List<Double>,
    val weekHours: Double,
    val dayHours: List<Pair<String, Double>>,
    val topLesson: Pair<String, Int>?,
    val hwTotal: Int,
    val hwDone: Int,
    val tests: Int,
    val focusMin: Int,
    val streak: Int,
    val focusTop: String?,
    val mathBest: Int,
    val flakesBest: Int,
    val played: Int,
    val eggs: Int,
    val eggsTotal: Int,
    val friends: Int,
    val persona: Persona,
)

private val ACRONYMS = Regex("^(SVT|EPS|NSI|SES|SNT|EMC|HGGSP|HLP|LLCER|DNL|LV\\d|LVA|LVB|AP)$", RegexOption.IGNORE_CASE)
private fun pretty(s: String) = s.trim().lowercase(Locale.FRANCE).split(' ')
    .joinToString(" ") { w -> if (ACRONYMS.matches(w.trimEnd('.', ','))) w.uppercase(Locale.FRANCE) else w }
    .replaceFirstChar { it.titlecase(Locale.FRANCE) }
private fun fmt(v: Double, decimals: Int) =
    if (decimals == 0) v.toInt().toString() else String.format(Locale.FRANCE, "%.${decimals}f", v)
private fun grade20(v: Double) = if (v % 1.0 == 0.0) fmt(v, 0) else fmt(v, 1)

private fun persona(top: String?, focusMin: Int, eggs: Int, spread: Double?, played: Int): Persona {
    if (focusMin >= 300) return Persona("🧘", "Maître zen des révisions", "Plus de ${focusMin / 60} heures de concentration. Ton bureau te connaît par cœur.")
    if (eggs >= 10) return Persona("🕵️", "Chasseur de secrets", "$eggs easter eggs dénichés. Rien n'échappe à ton regard.")
    if (played >= 25) return Persona("🎮", "Gamer stratège", "$played parties jouées : tu transformes tout en défi.")
    val t = top?.lowercase(Locale.FRANCE).orEmpty()
    fun has(vararg k: String) = k.any { it in t }
    return when {
        spread != null && spread < 2.5 -> Persona("🎯", "Polyvalent de génie", "Aucune matière ne te fait peur : tes moyennes tiennent dans un mouchoir de poche.")
        has("eps", "sport") -> Persona("⚡", "Athlète", "Toujours en mouvement, toujours au top.")
        has("math", "physi", "chimi", "svt", "scien", "techno", "nsi", "informat", "biolog") -> Persona("🧪", "Cerveau scientifique", "Les équations et les expériences, c'est ton terrain de jeu.")
        has("fran", "philo", "histoire", "lettre", "latin", "grec", "litt") -> Persona("📚", "Âme littéraire", "Les mots, les idées et les grandes histoires : tu les maîtrises.")
        has("angl", "espag", "allem", "ital", "langue", "chinois", "portug", "lv") -> Persona("🌍", "Globe-trotteur", "Tu parles déjà le langage du monde entier.")
        has("art", "music", "plast", "dessin") -> Persona("🎨", "Artiste", "La créativité coule dans tes veines.")
        else -> Persona("🚀", "Explorateur", "Curieux de tout, tu avances à ton rythme… et ça marche.")
    }
}

private fun buildStats(
    ctx: Context, name: String, data: GradesData?, hw: List<Homework>?, weeks: Map<LocalDate, List<Lesson>>,
    focusDays: Map<LocalDate, Int>, focusSubjects: Map<String, Int>, eggs: Int, friends: Int,
): WStats {
    val grades = data?.grades.orEmpty().filter { it.counts }
    var general: Double? = null
    var periodName: String? = null
    var top = emptyList<Pair<String, Double>>()
    var spread: Double? = null
    var evo = emptyList<Double>()
    if (data != null) {
        val period = Averages.currentPeriod(data)
        if (period != null) {
            periodName = period.name
            val subjects = Averages.buildSubjects(period, data.grades)
            general = period.officialGeneral ?: Averages.generalOf(subjects)
            val ranked = subjects.mapNotNull { s -> s.shownAvg?.let { pretty(s.name) to it } }.sortedByDescending { it.second }
            top = ranked.take(5)
            if (ranked.size >= 3) spread = ranked.first().second - ranked.last().second
            evo = Averages.evolution(period, data.grades).map { it.second }
        }
    }
    // A typical week: the loaded week with the most class time.
    val bestWeek = weeks.values.maxByOrNull { w -> w.filter { !it.cancelled }.sumOf { Duration.between(it.start, it.end).toMinutes() } }.orEmpty().filter { !it.cancelled }
    val dayNames = listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam")
    val byDay = bestWeek.groupBy { it.start.dayOfWeek }
    val dayHours = DayOfWeek.entries.take(if (byDay.containsKey(DayOfWeek.SATURDAY)) 6 else 5).map { d ->
        dayNames[d.value - 1] to byDay[d].orEmpty().sumOf { Duration.between(it.start, it.end).toMinutes() } / 60.0
    }
    val topLesson = weeks.values.flatten().filter { !it.cancelled && it.subject.isNotBlank() }
        .groupingBy { pretty(it.subject) }.eachCount().maxByOrNull { it.value }?.toPair()
    val games = ctx.getSharedPreferences("games", Context.MODE_PRIVATE)
    val focusMin = focusDays.values.sum()
    val played = games.getInt("played_math", 0) + games.getInt("played_flakes", 0)
    return WStats(
        name = name, year = LocalDate.now().year,
        gradeValues = grades.mapNotNull { it.on20 },
        above15 = grades.count { (it.on20 ?: 0.0) >= 15 },
        period = periodName, general = general, top = top,
        bestGrade = grades.maxByOrNull { it.on20!! },
        evo = evo,
        weekHours = dayHours.sumOf { it.second }, dayHours = dayHours, topLesson = topLesson,
        hwTotal = hw.orEmpty().size, hwDone = hw.orEmpty().count { it.done }, tests = hw.orEmpty().count { it.isTest },
        focusMin = focusMin, streak = Focus.streak(focusDays),
        focusTop = focusSubjects.filterKeys { it.isNotBlank() }.maxByOrNull { it.value }?.key?.let(::pretty),
        mathBest = games.getInt("best_math", 0), flakesBest = games.getInt("best_flakes", 0), played = played,
        eggs = eggs, eggsTotal = EasterEggs.Egg.entries.size, friends = friends,
        persona = persona(top.firstOrNull()?.first, focusMin, eggs, spread, played),
    )
}

private enum class Page(val colors: List<Color>, val interactive: Boolean = false) {
    INTRO(listOf(Color(0xFF7C3AED), Color(0xFFEC4899), Color(0xFF2563EB))),
    GRADES(listOf(Color(0xFF0EA5E9), Color(0xFF6366F1), Color(0xFF22D3EE))),
    QUIZ(listOf(Color(0xFFF59E0B), Color(0xFFEF4444), Color(0xFFEC4899)), interactive = true),
    TOP(listOf(Color(0xFF10B981), Color(0xFF0EA5E9), Color(0xFF84CC16))),
    AVERAGE(listOf(Color(0xFF8B5CF6), Color(0xFF06B6D4), Color(0xFF6366F1))),
    BEST(listOf(Color(0xFFF97316), Color(0xFFFACC15), Color(0xFFE11D48))),
    EVOLUTION(listOf(Color(0xFFDB2777), Color(0xFF9333EA), Color(0xFFF43F5E))),
    AGENDA(listOf(Color(0xFF2563EB), Color(0xFF14B8A6), Color(0xFF4F46E5))),
    HOMEWORK(listOf(Color(0xFF16A34A), Color(0xFFEAB308), Color(0xFF0D9488))),
    PLAY(listOf(Color(0xFF7C3AED), Color(0xFFF43F5E), Color(0xFF0EA5E9))),
    SECRETS(listOf(Color(0xFF65A30D), Color(0xFF0891B2), Color(0xFFCA8A04))),
    PERSONA(listOf(Color(0xFFE11D48), Color(0xFF7C3AED), Color(0xFFF59E0B)), interactive = true),
    SUMMARY(listOf(Color(0xFF6366F1), Color(0xFFEC4899), Color(0xFF14B8A6))),
}

private fun pagesFor(s: WStats) = buildList {
    add(Page.INTRO)
    if (s.gradeValues.isNotEmpty()) add(Page.GRADES)
    if (s.top.size >= 3) add(Page.QUIZ)
    if (s.top.size >= 2) add(Page.TOP)
    if (s.general != null) add(Page.AVERAGE)
    if (s.bestGrade != null) add(Page.BEST)
    if (s.evo.size >= 3) add(Page.EVOLUTION)
    if (s.weekHours > 0) add(Page.AGENDA)
    if (s.hwTotal > 0) add(Page.HOMEWORK)
    if (s.focusMin > 0 || s.mathBest > 0 || s.flakesBest > 0) add(Page.PLAY)
    add(Page.SECRETS)
    add(Page.PERSONA)
    add(Page.SUMMARY)
}

// ---------- Screen ----------

@Composable
fun WrappedScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val monday = remember { LocalDate.now().with(DayOfWeek.MONDAY) }
    LaunchedEffect(Unit) {
        vm.loadGrades(); vm.loadHomework()
        (0..3).forEach { vm.loadWeek(monday.minusWeeks(it.toLong())) }
        Focus.load(ctx); EasterEggs.load(ctx)
    }
    val grades by vm.grades.collectAsStateWithLifecycle()
    val hw by vm.homework.collectAsStateWithLifecycle()
    val weeks by vm.weeks.collectAsStateWithLifecycle()
    val friends by vm.friends.collectAsStateWithLifecycle()
    val eggs by EasterEggs.found.collectAsStateWithLifecycle()
    val focusDays by Focus.stats.collectAsStateWithLifecycle()
    val focusSubjects by Focus.subjects.collectAsStateWithLifecycle()
    val name = vm.student?.firstName?.let(::pretty).orEmpty()
    val live = remember(grades.data, hw.data, weeks, friends, eggs, focusDays, focusSubjects) {
        buildStats(ctx, name, grades.data, hw.data, weeks.mapValues { it.value.data.orEmpty() }, focusDays, focusSubjects, eggs.size, friends.size)
    }
    // Frozen once the story starts, so pages don't shift while watching.
    var frozen by remember { mutableStateOf<WStats?>(null) }
    val stats = frozen ?: live
    val pages = remember(stats) { pagesFor(stats) }

    // Music
    val player = remember { WrappedPlayer(ctx.applicationContext) }
    var musicUri by remember { mutableStateOf(WrappedPlayer.savedUri(ctx)) }
    var hasMusic by remember { mutableStateOf(false) }
    var trackLabel by remember { mutableStateOf<String?>(null) }
    var muted by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(musicUri) {
        val uri = musicUri
        hasMusic = withContext(Dispatchers.IO) { player.load(uri) || (uri != null && player.load(null)) }
        trackLabel = player.label
        if (started && hasMusic && !muted) player.play(scope)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            WrappedPlayer.save(ctx, uri)
            musicUri = uri
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var resume = false
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> { resume = player.playing; if (resume) player.pause(scope) }
                Lifecycle.Event.ON_START -> if (resume) { player.play(scope); resume = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val close: () -> Unit = { player.pause(scope) { nav.pop() } }
    BackHandler(onBack = close)

    // Story state
    var index by remember { mutableIntStateOf(0) }
    var holding by remember { mutableStateOf(false) }
    val unlocked = remember { mutableStateMapOf<Int, Boolean>() }
    val progress = remember { Animatable(0f) }
    val page = pages[index.coerceIn(0, pages.lastIndex)]
    val waiting = page.interactive && unlocked[index] != true

    fun start() {
        if (started) return
        frozen = live; started = true; index = 1
        if (hasMusic && !muted) player.play(scope)
    }
    fun next() { if (!started) start() else if (index < pages.lastIndex) index++ }
    fun prev() { if (index > 1) index-- }

    var shown by remember { mutableIntStateOf(-1) }
    LaunchedEffect(index, holding, waiting, started) {
        if (shown != index) { progress.snapTo(0f); shown = index }
        if (!started || holding || waiting || page == Page.SUMMARY) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * PAGE_MS).toInt().coerceAtLeast(1), easing = LinearEasing))
        if (index < pages.lastIndex) index++
    }
    LaunchedEffect(page) { if (page == Page.SUMMARY) { delay(1200); EasterEggs.find(ctx, EasterEggs.Egg.WRAPPED) } }

    // Beat pulse (roughly 120 bpm) that makes the scene breathe while the music plays.
    val beatT by rememberInfiniteTransition(label = "beat").animateFloat(0f, 1f, infiniteRepeatable(tween(500, easing = LinearEasing)), label = "b")
    val musicOn = started && hasMusic && !muted
    val pulse = { if (musicOn) (1f - beatT).pow(3) else 0f }

    Box(
        Modifier.fillMaxSize().background(Color(0xFF07070D))
            .pointerInput(pages.size, started) {
                detectTapGestures(
                    onPress = { if (started) { holding = true; tryAwaitRelease(); holding = false } },
                    onTap = { o -> if (started && o.x < size.width / 3f) prev() else next() },
                )
            },
    ) {
        Blobs(page.colors, pulse, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            if (started) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 1..pages.lastIndex) {
                        Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                            val f = when { i < index -> 1f; i == index -> progress.value; else -> 0f }
                            Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Color.White))
                        }
                    }
                }
            } else Spacer(Modifier.height(19.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ARDOISE WRAPPED", color = Color.White, fontWeight = FontWeight.Black, letterSpacing = 2.sp, fontSize = 13.sp,
                    modifier = Modifier.padding(start = 14.dp).weight(1f))
                if (hasMusic) IconButton(onClick = {
                    muted = !muted
                    if (muted) player.pause(scope) else if (started) player.play(scope)
                }) { Icon(if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (muted) "Remettre le son" else "Couper le son", tint = Color.White) }
                IconButton(onClick = { picker.launch(arrayOf("audio/*")) }) { Icon(Icons.Rounded.LibraryMusic, "Choisir la musique", tint = Color.White) }
                IconButton(onClick = close) { Icon(Icons.Rounded.Close, "Fermer", tint = Color.White) }
            }
            AnimatedContent(index, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
                val fwd = targetState > initialState
                (fadeIn(tween(500, 120)) + scaleIn(tween(600, 120), initialScale = if (fwd) 0.88f else 1.1f)) togetherWith
                    (fadeOut(tween(300)) + scaleOut(tween(400), targetScale = if (fwd) 1.12f else 0.9f))
            }, label = "page") { i ->
                val p = pages[i.coerceIn(0, pages.lastIndex)]
                Box(Modifier.fillMaxSize()) {
                    when (p) {
                        Page.INTRO -> IntroPage(stats, hasMusic, pulse, onStart = ::start, onPickMusic = { picker.launch(arrayOf("audio/*")) })
                        Page.GRADES -> GradesPage(stats)
                        Page.QUIZ -> QuizPage(stats) { unlocked[i] = true }
                        Page.TOP -> TopPage(stats)
                        Page.AVERAGE -> AveragePage(stats)
                        Page.BEST -> BestPage(stats)
                        Page.EVOLUTION -> EvolutionPage(stats)
                        Page.AGENDA -> AgendaPage(stats)
                        Page.HOMEWORK -> HomeworkPage(stats)
                        Page.PLAY -> PlayPage(stats)
                        Page.SECRETS -> SecretsPage(stats)
                        Page.PERSONA -> PersonaPage(stats) { unlocked[i] = true }
                        Page.SUMMARY -> SummaryPage(stats, onReplay = { unlocked.clear(); index = 1 })
                    }
                }
            }
            AnimatedVisibility(musicOn && trackLabel != null && page != Page.SUMMARY, enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) {
                NowPlaying(trackLabel.orEmpty(), pulse)
            }
        }
    }
}

// ---------- Building blocks ----------

@Composable
private fun appear(delayMs: Int = 0, durationMs: Int = 700, bouncy: Boolean = false): State<Float> {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, if (bouncy) spring(dampingRatio = 0.45f, stiffness = 260f) else tween(durationMs, easing = FastOutSlowInEasing))
    }
    return a.asState()
}

private fun Modifier.rise(s: State<Float>, distance: Float = 90f) = graphicsLayer {
    val p = s.value
    alpha = p.coerceIn(0f, 1f)
    translationY = (1f - p) * distance
}

private fun Modifier.pop(s: State<Float>) = graphicsLayer {
    val p = s.value
    alpha = p.coerceIn(0f, 1f); scaleX = p; scaleY = p
}

@Composable
private fun Kicker(text: String, delayMs: Int = 0) {
    val a = appear(delayMs)
    Text(
        text.uppercase(Locale.FRANCE), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
        modifier = Modifier.rise(a, 30f).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

@Composable
private fun Big(text: String, size: Int = 40, delayMs: Int = 150, align: TextAlign = TextAlign.Center, modifier: Modifier = Modifier) {
    val a = appear(delayMs, 800)
    Text(text, color = Color.White, fontSize = size.sp, lineHeight = (size * 1.05).sp, fontWeight = FontWeight.Black,
        letterSpacing = (-size / 28f).sp, textAlign = align, modifier = modifier.rise(a))
}

@Composable
private fun Body(text: String, delayMs: Int = 450) {
    val a = appear(delayMs)
    Text(text, color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp, lineHeight = 23.sp, textAlign = TextAlign.Center, modifier = Modifier.rise(a, 40f))
}

@Composable
private fun CountUp(value: Double, decimals: Int, size: Int, suffix: String = "", delayMs: Int = 250, durationMs: Int = 1600) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(delayMs.toLong()); a.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing)) }
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.graphicsLayer { alpha = (a.value * 4).coerceAtMost(1f) }) {
        Text(fmt(value * a.value, decimals), color = Color.White, fontSize = size.sp, fontWeight = FontWeight.Black, letterSpacing = (-size / 20f).sp, lineHeight = size.sp)
        if (suffix.isNotEmpty()) Text(suffix, color = Color.White.copy(alpha = 0.8f), fontSize = (size / 3.2f).sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, bottom = (size / 7).dp))
    }
}

@Composable
private fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 16.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

/** Slowly drifting neon blobs on a dark background; they swell on the beat. */
@Composable
private fun Blobs(colors: List<Color>, pulse: () -> Float, modifier: Modifier) {
    val c0 by animateColorAsState(colors[0], tween(1200), label = "c0")
    val c1 by animateColorAsState(colors[1], tween(1200), label = "c1")
    val c2 by animateColorAsState(colors[2], tween(1200), label = "c2")
    val t by rememberInfiniteTransition(label = "blobs").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "t")
    Canvas(modifier) {
        val w = size.width; val h = size.height; val p = pulse()
        fun blob(c: Color, x: Float, y: Float, r: Float) {
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.85f), c.copy(alpha = 0.25f), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
        }
        blob(c0, w * (0.2f + 0.18f * cos(t)), h * (0.22f + 0.1f * sin(2 * t)), w * (0.85f + 0.06f * p))
        blob(c1, w * (0.85f + 0.12f * sin(t)), h * (0.55f + 0.14f * cos(t)), w * (0.8f + 0.06f * p))
        blob(c2, w * (0.35f + 0.22f * sin(3 * t)), h * (0.95f + 0.06f * cos(2 * t)), w * 0.75f)
        drawRect(Color.Black.copy(alpha = 0.18f))
    }
}

@Composable
private fun NowPlaying(label: String, pulse: () -> Float) {
    val t by rememberInfiniteTransition(label = "eq").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(900, easing = LinearEasing)), label = "e")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val bw = size.width / 5
            for (i in 0..2) {
                val hgt = size.height * (0.35f + 0.5f * abs(sin(t + i * 1.3f)) + 0.15f * pulse())
                drawRoundRect(Color.White, Offset(i * bw * 2, size.height - hgt), Size(bw, hgt), androidx.compose.ui.geometry.CornerRadius(bw / 2))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A burst of colourful particles, fired each time [key] changes to a non-zero value. */
@Composable
private fun Burst(key: Int, modifier: Modifier = Modifier) {
    if (key == 0) return
    val a = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { a.animateTo(1f, tween(1600, easing = LinearOutSlowInEasing)) }
    val parts = remember(key) {
        val r = Random(key * 31 + 7)
        List(60) { Triple(r.nextFloat() * 2 * PI.toFloat(), 0.4f + r.nextFloat() * 0.8f, listOf(Color(0xFFFACC15), Color(0xFFF472B6), Color(0xFF34D399), Color(0xFF60A5FA), Color.White)[r.nextInt(5)]) }
    }
    Canvas(modifier.fillMaxSize()) {
        val p = a.value
        if (p >= 1f) return@Canvas
        val c = Offset(size.width / 2, size.height * 0.45f)
        val reach = size.minDimension * 0.75f
        parts.forEach { (ang, sp, col) ->
            val d = reach * sp * p
            val pos = Offset(c.x + cos(ang) * d, c.y + sin(ang) * d + 900f * p * p)
            drawCircle(col.copy(alpha = 1f - p), 6.dp.toPx() * (1f - p * 0.5f), pos)
        }
    }
}

// ---------- Pages ----------

@Composable
private fun IntroPage(s: WStats, hasMusic: Boolean, pulse: () -> Float, onStart: () -> Unit, onPickMusic: () -> Unit) {
    val spin by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(24000, easing = LinearEasing)), label = "r")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(340.dp).graphicsLayer { rotationZ = spin; val k = 1f + 0.04f * pulse(); scaleX = k; scaleY = k; alpha = 0.35f }) {
            val path = Path()
            val n = 12
            for (i in 0 until n * 2) {
                val r = if (i % 2 == 0) size.minDimension / 2 else size.minDimension / 3.1f
                val ang = (PI * i / n).toFloat()
                val x = center.x + cos(ang) * r; val y = center.y + sin(ang) * r
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, Brush.sweepGradient(listOf(Color(0xFFFACC15), Color(0xFFEC4899), Color(0xFF6366F1), Color(0xFFFACC15)), center))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
            val lines = listOf("TON", "ANNÉE", "SUR", "ARDOISE")
            lines.forEachIndexed { i, l ->
                val a = appear(200 + i * 160, 750)
                val dir = if (i % 2 == 0) -1 else 1
                Text(l, color = Color.White, fontSize = 54.sp, lineHeight = 52.sp, fontWeight = FontWeight.Black, letterSpacing = (-3).sp,
                    modifier = Modifier.graphicsLayer { alpha = a.value; translationX = (1 - a.value) * 400f * dir })
            }
            Spacer(Modifier.height(14.dp))
            val chip = appear(1000, bouncy = true)
            Text("WRAPPED ${s.year}", color = Color.Black, fontWeight = FontWeight.Black, letterSpacing = 3.sp, fontSize = 16.sp,
                modifier = Modifier.pop(chip).clip(CircleShape).background(Brush.horizontalGradient(listOf(Color(0xFFFDE047), Color(0xFFF9A8D4)))).padding(horizontal = 18.dp, vertical = 8.dp))
            Spacer(Modifier.height(18.dp))
            Body(if (s.name.isNotBlank()) "Salut ${s.name} ! On revit ton année ensemble ?" else "On revit ton année ensemble ?", 1250)
            Spacer(Modifier.height(20.dp))
            val btn = appear(1500, bouncy = true)
            Button(onClick = onStart, modifier = Modifier.pop(btn).height(56.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) {
                Text("▶  C'est parti", fontWeight = FontWeight.Black, fontSize = 18.sp)
            }
            if (!hasMusic) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onPickMusic) { Text("🎵 Ajouter une musique de fond", color = Color.White) }
            }
        }
    }
}

@Composable
private fun GradesPage(s: WStats) {
    val chips = remember { s.gradeValues.shuffled(Random(3)).take(16) }
    val t by rememberInfiniteTransition(label = "rain").animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "t")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val hPx = with(LocalDensity.current) { maxHeight.toPx() }
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }
        chips.forEachIndexed { i, v ->
            val r = Random(i * 17 + 1)
            val phase = r.nextFloat(); val x = r.nextFloat() * 0.85f; val rot = r.nextFloat() * 30f - 15f; val speed = 0.7f + r.nextFloat() * 0.6f
            Text(grade20(v), color = Color.White, fontWeight = FontWeight.Black, fontSize = (16 + r.nextInt(14)).sp,
                modifier = Modifier
                    .offset { IntOffset((x * wPx).toInt(), (((t * speed + phase) % 1f) * (hPx + 200f) - 100f).toInt()) }
                    .graphicsLayer { rotationZ = rot; alpha = 0.45f }
                    .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
        PageColumn {
            Kicker("Cette année")
            Spacer(Modifier.height(16.dp))
            CountUp(s.gradeValues.size.toDouble(), 0, 140)
            Big("notes reçues", 38, 400)
            Spacer(Modifier.height(16.dp))
            Body(if (s.above15 > 0) "Dont ${s.above15} au-dessus de 15/20. Pas mal du tout." else "Chaque note est un pas de plus.", 900)
        }
    }
}

@Composable
private fun QuizPage(s: WStats, onAnswered: () -> Unit) {
    val correct = s.top.first().first
    val options = remember { (listOf(correct) + s.top.drop(1).shuffled(Random(9)).take(2).map { it.first }).shuffled(Random(5)) }
    var picked by remember { mutableStateOf<String?>(null) }
    var burst by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(picked) {
        val p = picked ?: return@LaunchedEffect
        onAnswered()
        if (p == correct) burst++ else repeat(4) { shake.animateTo(if (it % 2 == 0) 18f else -18f, tween(60)) }.also { shake.animateTo(0f, tween(60)) }
    }
    Box(Modifier.fillMaxSize()) {
        PageColumn {
            Kicker("Petit quiz")
            Spacer(Modifier.height(18.dp))
            Big("D'après toi, quelle est ta meilleure matière ?", 34)
            Spacer(Modifier.height(28.dp))
            options.forEachIndexed { i, o ->
                val a = appear(500 + i * 150, bouncy = true)
                val bg by animateColorAsState(
                    when { picked == null -> Color.White.copy(alpha = 0.14f); o == correct -> Color(0xFF22C55E); o == picked -> Color(0xFFEF4444); else -> Color.White.copy(alpha = 0.06f) },
                    tween(350), label = "opt",
                )
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).pop(a)
                        .graphicsLayer { if (o == picked && o != correct) translationX = shake.value }
                        .clip(RoundedCornerShape(20.dp)).background(bg)
                        .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)), RoundedCornerShape(20.dp))
                        .clickable(enabled = picked == null) { picked = o }
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(o, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (picked != null && o == correct) Text("✓", color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp)
                    if (picked != null && o == picked && o != correct) Text("✗", color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            AnimatedVisibility(picked != null, enter = fadeIn() + expandVertically()) {
                Text(
                    (if (picked == correct) "Bien vu ! " else "Raté ! ") + "C'est $correct, avec ${fmt(s.top.first().second, 2)}/20 de moyenne.",
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                )
            }
            if (picked == null) { Spacer(Modifier.height(8.dp)); Body("Touche une réponse", 1100) }
        }
        Burst(burst)
    }
}

@Composable
private fun TopPage(s: WStats) {
    PageColumn {
        Kicker("Ton top ${s.top.size}")
        Spacer(Modifier.height(16.dp))
        Big("Tes matières les plus fortes", 34)
        Spacer(Modifier.height(26.dp))
        val n = s.top.size
        s.top.forEachIndexed { i, (name, avg) ->
            val a = appear(500 + (n - 1 - i) * 420, 650)
            val first = i == 0
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).rise(a, 60f), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", color = if (first) Color(0xFFFDE047) else Color.White.copy(alpha = 0.7f), fontWeight = FontWeight.Black,
                    fontSize = if (first) 44.sp else 30.sp, modifier = Modifier.width(48.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (first) 20.sp else 16.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(fmt(avg, 2), color = Color.White, fontWeight = FontWeight.Black, fontSize = if (first) 20.sp else 16.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(if (first) 10.dp else 6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth((avg / 20.0).toFloat().coerceIn(0f, 1f) * a.value.coerceIn(0f, 1f)).fillMaxHeight()
                            .background(if (first) Brush.horizontalGradient(listOf(Color(0xFFFDE047), Color(0xFFF97316))) else SolidColor(Color.White)))
                    }
                }
            }
        }
    }
}

@Composable
private fun AveragePage(s: WStats) {
    val g = s.general ?: 0.0
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(250); sweep.animateTo((g / 20.0).toFloat().coerceIn(0f, 1f), tween(1700, easing = FastOutSlowInEasing)) }
    PageColumn {
        Kicker("Moyenne générale" + (s.period?.let { " · $it" } ?: ""))
        Spacer(Modifier.height(24.dp))
        Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 22.dp.toPx()
                drawArc(Color.White.copy(alpha = 0.14f), 135f, 270f, false, style = Stroke(stroke, cap = StrokeCap.Round),
                    topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke))
                drawArc(Brush.sweepGradient(listOf(Color(0xFF22D3EE), Color(0xFFA78BFA), Color(0xFFF472B6), Color(0xFF22D3EE))), 135f, 270f * sweep.value, false,
                    style = Stroke(stroke, cap = StrokeCap.Round), topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke))
            }
            CountUp(g, 2, 64, "/20", 250, 1700)
        }
        Spacer(Modifier.height(18.dp))
        Big(when { g >= 16 -> "Impressionnant !"; g >= 14 -> "Très beau travail"; g >= 12 -> "Solide !"; g >= 10 -> "Ça tient la route"; else -> "Ça va remonter, promis" }, 34, 1500)
        Spacer(Modifier.height(10.dp))
        Body("Calculée avec tes notes et les coefficients.", 1800)
    }
}

@Composable
private fun BestPage(s: WStats) {
    val g = s.bestGrade ?: return
    val spin by rememberInfiniteTransition(label = "rays").animateFloat(0f, 360f, infiniteRepeatable(tween(30000, easing = LinearEasing)), label = "r")
    val card = appear(300, bouncy = true)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            rotate(spin) {
                val r = size.maxDimension
                for (i in 0 until 18) {
                    val a0 = (i * 20f) * (PI / 180).toFloat(); val a1 = (i * 20f + 9f) * (PI / 180).toFloat()
                    val p = Path().apply { moveTo(center.x, center.y); lineTo(center.x + cos(a0) * r, center.y + sin(a0) * r); lineTo(center.x + cos(a1) * r, center.y + sin(a1) * r); close() }
                    drawPath(p, Color.White.copy(alpha = 0.07f))
                }
            }
        }
        PageColumn {
            Kicker("Ta meilleure note")
            Spacer(Modifier.height(22.dp))
            Column(
                Modifier.pop(card).clip(RoundedCornerShape(32.dp)).background(Color.White).padding(horizontal = 34.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("🌟", fontSize = 44.sp)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(grade20(g.on20!!), color = Color(0xFF111827), fontSize = 96.sp, fontWeight = FontWeight.Black, letterSpacing = (-4).sp, lineHeight = 96.sp)
                    Text("/20", color = Color(0xFF6B7280), fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 14.dp))
                }
                Text(pretty(g.subjectName), color = Color(0xFF111827), fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(22.dp))
            Body(g.title + (g.date?.let { " · le " + it.format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE)) } ?: ""), 900)
        }
    }
}

@Composable
private fun EvolutionPage(s: WStats) {
    val draw = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(300); draw.animateTo(1f, tween(2200, easing = FastOutSlowInEasing)) }
    val delta = s.evo.last() - s.evo.first()
    PageColumn {
        Kicker("Ta courbe")
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(if (delta >= 0) "+" else "−", color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black)
            CountUp(abs(delta), 2, 80, " pt", 300, 1800)
        }
        Big(if (delta >= 0.05) "de progression" else if (delta <= -0.05) "depuis le début de la période" else "stable comme un roc", 30, 500)
        Spacer(Modifier.height(24.dp))
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val min = s.evo.min() - 0.5; val max = s.evo.max() + 0.5
            val pts = s.evo.mapIndexed { i, v -> Offset(size.width * i / (s.evo.size - 1), (size.height * (1 - (v - min) / (max - min))).toFloat()) }
            val line = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]; val b = pts[i]; val mx = (a.x + b.x) / 2
                    cubicTo(mx, a.y, mx, b.y, b.x, b.y)
                }
            }
            val measure = PathMeasure().apply { setPath(line, false) }
            val partial = Path()
            measure.getSegment(0f, measure.length * draw.value, partial, true)
            val fill = Path().apply { addPath(partial); lineTo(size.width * draw.value, size.height); lineTo(0f, size.height); close() }
            clipRect(right = size.width * draw.value) {
                drawPath(fill, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent)))
            }
            drawPath(partial, Color.White, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            if (draw.value > 0.98f) drawCircle(Color.White, 9.dp.toPx(), pts.last())
        }
        Spacer(Modifier.height(18.dp))
        Body(if (delta >= 0) "La régularité, ça paie." else "Rien d'irrattrapable : un bon contrôle et ça repart.", 1400)
    }
}

@Composable
private fun AgendaPage(s: WStats) {
    PageColumn {
        Kicker("Une semaine type")
        Spacer(Modifier.height(16.dp))
        CountUp(s.weekHours, if (s.weekHours % 1.0 == 0.0) 0 else 1, 110, " h")
        Big("de cours par semaine", 32, 400)
        Spacer(Modifier.height(28.dp))
        val maxH = (s.dayHours.maxOfOrNull { it.second } ?: 1.0).coerceAtLeast(1.0)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
            s.dayHours.forEachIndexed { i, (day, h) ->
                val a = appear(700 + i * 140, bouncy = true)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fmt(h, if (h % 1.0 == 0.0) 0 else 1), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.rise(a, 20f))
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(30.dp).height((110 * h / maxH).dp).graphicsLayer {
                        scaleY = a.value.coerceAtLeast(0f); transformOrigin = TransformOrigin(0.5f, 1f)
                    }.clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color.White, Color.White.copy(alpha = 0.45f)))))
                    Spacer(Modifier.height(6.dp))
                    Text(day, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        s.topLesson?.let { (subject, n) -> Body("Ta matière la plus présente : $subject, avec $n cours au compteur.", 1600) }
    }
}

@Composable
private fun HomeworkPage(s: WStats) {
    val ratio = s.hwDone.toFloat() / s.hwTotal
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(300); sweep.animateTo(ratio, tween(1600, easing = FastOutSlowInEasing)) }
    PageColumn {
        Kicker("Devoirs")
        Spacer(Modifier.height(24.dp))
        Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val st = 26.dp.toPx()
                drawCircle(Color.White.copy(alpha = 0.14f), size.minDimension / 2 - st / 2, style = Stroke(st))
                drawArc(Color.White, -90f, 360f * sweep.value, false, style = Stroke(st, cap = StrokeCap.Round),
                    topLeft = Offset(st / 2, st / 2), size = Size(size.width - st, size.height - st))
            }
            CountUp(ratio * 100.0, 0, 64, "%", 300, 1600)
        }
        Spacer(Modifier.height(20.dp))
        Big("${s.hwDone} devoir${if (s.hwDone > 1) "s" else ""} déjà fait${if (s.hwDone > 1) "s" else ""}", 32, 900)
        Spacer(Modifier.height(10.dp))
        Body("Sur ${s.hwTotal} dans ton cahier de texte" + (if (s.tests > 0) ", dont ${s.tests} contrôle${if (s.tests > 1) "s" else ""}." else "."), 1300)
    }
}

@Composable
private fun StatTile(emoji: String, value: String, label: String, delayMs: Int, modifier: Modifier) {
    val a = appear(delayMs, bouncy = true)
    Column(
        modifier.pop(a).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.14f))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)), RoundedCornerShape(24.dp)).padding(16.dp),
    ) {
        Text(emoji, fontSize = 28.sp)
        Spacer(Modifier.height(6.dp))
        Text(value, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp, maxLines = 1)
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun PlayPage(s: WStats) {
    val tiles = buildList {
        if (s.focusMin > 0) add(Triple("⏱️", if (s.focusMin >= 120) "${s.focusMin / 60} h ${s.focusMin % 60}" else "${s.focusMin} min", "de révision chronométrée"))
        if (s.streak > 0) add(Triple("🔥", "${s.streak} j", "de révisions d'affilée"))
        if (s.mathBest > 0) add(Triple("🧮", "${s.mathBest}", "record au Calcul éclair"))
        if (s.flakesBest > 0) add(Triple("❄️", "${s.flakesBest}", "record à l'Attrape-flocons"))
        if (s.played > 0) add(Triple("🎮", "${s.played}", "partie${if (s.played > 1) "s" else ""} jouée${if (s.played > 1) "s" else ""}"))
    }.take(4)
    PageColumn {
        Kicker("Révisions & jeux")
        Spacer(Modifier.height(16.dp))
        Big("Ton côté champion", 38)
        Spacer(Modifier.height(24.dp))
        tiles.chunked(2).forEachIndexed { row, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEachIndexed { col, (e, v, l) -> StatTile(e, v, l, 500 + (row * 2 + col) * 220, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
        }
        s.focusTop?.let { Spacer(Modifier.height(8.dp)); Body("Matière la plus révisée : $it.", 1500) }
    }
}

@Composable
private fun SecretsPage(s: WStats) {
    val wobble by rememberInfiniteTransition(label = "egg").animateFloat(-12f, 12f, infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "w")
    val egg = appear(150, bouncy = true)
    PageColumn {
        Text("🥚", fontSize = 110.sp, modifier = Modifier.pop(egg).graphicsLayer { rotationZ = wobble; transformOrigin = TransformOrigin(0.5f, 0.9f) })
        Spacer(Modifier.height(10.dp))
        Kicker("Chasse aux secrets", 300)
        Spacer(Modifier.height(10.dp))
        CountUp(s.eggs.toDouble(), 0, 110, " / ${s.eggsTotal}", 400)
        Big("easter eggs trouvés", 32, 600)
        Spacer(Modifier.height(14.dp))
        Body(when {
            s.eggs >= s.eggsTotal -> "Tu les as tous trouvés. Légende absolue."
            s.eggs == 0 -> "Ardoise cache des surprises partout… à toi de jouer."
            else -> "Il en reste ${s.eggsTotal - s.eggs} à dénicher. Cherche bien !"
        }, 1000)
        if (s.friends > 0) {
            Spacer(Modifier.height(22.dp))
            val a = appear(1500, bouncy = true)
            Text("👋 ${s.friends} ami${if (s.friends > 1) "s" else ""} sur Ardoise", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.pop(a).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 18.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun PersonaPage(s: WStats, onRevealed: () -> Unit) {
    var revealed by remember { mutableStateOf(false) }
    val flip by animateFloatAsState(if (revealed) 180f else 0f, tween(900, easing = FastOutSlowInEasing), label = "flip")
    val float by rememberInfiniteTransition(label = "f").animateFloat(-8f, 8f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")
    var burst by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current.density
    Box(Modifier.fillMaxSize()) {
        PageColumn {
            Kicker("Ta personnalité Ardoise")
            Spacer(Modifier.height(26.dp))
            val a = appear(300, bouncy = true)
            Box(
                Modifier.size(260.dp, 340.dp).pop(a)
                    .graphicsLayer { rotationY = flip; cameraDistance = 14f * density; translationY = if (revealed) 0f else float }
                    .clip(RoundedCornerShape(30.dp))
                    .background(if (flip <= 90f) Brush.linearGradient(listOf(Color(0xFF1F1147), Color(0xFF3B0764))) else Brush.linearGradient(listOf(Color(0xFFFDE047), Color(0xFFF472B6), Color(0xFFA78BFA))))
                    .border(BorderStroke(2.dp, Color.White.copy(alpha = 0.5f)), RoundedCornerShape(30.dp))
                    .clickable(enabled = !revealed) { revealed = true; burst++; onRevealed() },
                contentAlignment = Alignment.Center,
            ) {
                if (flip <= 90f) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("?", color = Color.White, fontSize = 120.sp, fontWeight = FontWeight.Black)
                        Text("Touche pour révéler", color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
                    }
                } else {
                    Column(Modifier.graphicsLayer { rotationY = 180f }.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(s.persona.emoji, fontSize = 84.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(s.persona.title, color = Color(0xFF1E1B4B), fontSize = 28.sp, lineHeight = 30.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                        Text(s.persona.text, color = Color(0xFF1E1B4B).copy(alpha = 0.8f), fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Body(if (revealed) "Calculée à partir de tes moyennes, de tes révisions et de tes trouvailles." else "Ta carte t'attend…", 600)
        }
        Burst(burst)
    }
}

@Composable
private fun SummaryCard(s: WStats, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF312E81), Color(0xFF9D174D), Color(0xFF0F766E))))
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ARDOISE WRAPPED ${s.year}", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(s.name.ifBlank { "Mon année" }, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
            }
            Text(s.persona.emoji, fontSize = 44.sp)
        }
        Text(s.persona.title, color = Color(0xFFFDE047), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        s.top.firstOrNull()?.let { (subject, _) ->
            Spacer(Modifier.height(12.dp))
            Text("MATIÈRE STAR", color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(subject, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        val cells = buildList {
            s.general?.let { add("Moyenne" to "${fmt(it, 2)}/20") }
            if (s.gradeValues.isNotEmpty()) add("Notes" to "${s.gradeValues.size}")
            s.bestGrade?.let { add("Meilleure note" to "${grade20(it.on20!!)}/20") }
            if (s.focusMin > 0) add("Révisions" to "${s.focusMin} min")
            add("Easter eggs" to "${s.eggs}/${s.eggsTotal}")
        }.take(6)
        cells.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                row.forEach { (k, v) ->
                    Column(Modifier.weight(1f)) {
                        Text(k.uppercase(Locale.FRANCE), color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(v, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Fait avec Ardoise ✨", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
    }
}

@Composable
private fun SummaryPage(s: WStats, onReplay: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val card = appear(200, bouncy = true)
    var burst by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { delay(500); burst = 1 }
    Box(Modifier.fillMaxSize()) {
        PageColumn {
            Big("Quelle année, ${s.name.ifBlank { "champion" }} !", 28, 0)
            Spacer(Modifier.height(14.dp))
            SummaryCard(s, Modifier.fillMaxWidth().pop(card).drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            })
            Spacer(Modifier.height(16.dp))
            val b = appear(900, bouncy = true)
            Row(Modifier.pop(b), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = {
                    scope.launch {
                        val bmp = layer.toImageBitmap().asAndroidBitmap()
                        val file = withContext(Dispatchers.IO) {
                            File(ctx.cacheDir, "share").apply { mkdirs() }.resolve("ardoise-wrapped.png").also { f ->
                                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                            }
                        }
                        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
                        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                            .putExtra(Intent.EXTRA_TEXT, "Mon Ardoise Wrapped ${s.year} ✨ Découvre le tien : ${fr.ardoise.app.data.Friends.SITE}").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        ctx.startActivity(Intent.createChooser(send, "Partager mon Wrapped"))
                    }
                }, shape = CircleShape, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black), modifier = Modifier.height(52.dp)) {
                    Icon(Icons.Rounded.Share, null); Spacer(Modifier.width(8.dp)); Text("Partager", fontWeight = FontWeight.Black)
                }
                OutlinedButton(onClick = onReplay, shape = CircleShape, border = BorderStroke(1.5.dp, Color.White), modifier = Modifier.height(52.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                    Icon(Icons.Rounded.Replay, null); Spacer(Modifier.width(8.dp)); Text("Revoir", fontWeight = FontWeight.Bold)
                }
            }
        }
        Burst(burst)
    }
}
