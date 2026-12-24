package fr.ardoise.app.ui.screens

import android.content.Intent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Averages
import fr.ardoise.app.data.EasterEggs
import fr.ardoise.app.data.Focus
import fr.ardoise.app.data.GradesData
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import kotlinx.coroutines.delay
import java.util.Locale

private data class Slide(
    val emoji: String,
    val kicker: String,
    val value: Double?,         // animated number, or null for text only
    val decimals: Int,
    val suffix: String,
    val title: String,
    val text: String,
    val colors: List<Color>,
)

private fun fmt(v: Double, decimals: Int) =
    if (decimals == 0) v.toInt().toString() else String.format(Locale.FRANCE, "%.${decimals}f", v)

/** Builds the story from what is already loaded on the phone (nothing is sent anywhere). */
private fun slides(name: String, data: GradesData?, focusMin: Int, eggs: Int, friends: Int): List<Slide> {
    val out = mutableListOf<Slide>()
    out += Slide("✨", "Ton bilan", null, 0, "", "Salut $name !", "Voici ton année en quelques chiffres. Touche à droite pour avancer, à gauche pour revenir.",
        listOf(Color(0xFF4F46E5), Color(0xFF9333EA)))
    val grades = data?.grades.orEmpty().filter { it.counts }
    if (data != null && grades.isNotEmpty()) {
        out += Slide("📝", "Notes reçues", grades.size.toDouble(), 0, "", "notes depuis la rentrée",
            "Dont ${grades.count { (it.on20 ?: 0.0) >= 15 }} au-dessus de 15/20. Chaque note est un pas de plus.",
            listOf(Color(0xFF0EA5E9), Color(0xFF2563EB)))
        val period = Averages.currentPeriod(data)
        if (period != null) {
            val subjects = Averages.buildSubjects(period, data.grades)
            val general = period.officialGeneral ?: Averages.generalOf(subjects)
            if (general != null) out += Slide("🎯", "Moyenne générale · ${period.name}", general, 2, "/20",
                when { general >= 16 -> "Impressionnant !"; general >= 14 -> "Très beau travail"; general >= 12 -> "Solide !"; general >= 10 -> "Ça tient la route"; else -> "Ça va remonter, promis" },
                "Calculée à partir de tes notes et des coefficients.", listOf(Color(0xFF059669), Color(0xFF0D9488)))
            val best = subjects.filter { it.shownAvg != null }.maxByOrNull { it.shownAvg!! }
            if (best != null) out += Slide("🏅", "Ta matière star", best.shownAvg, 2, "/20",
                best.name.lowercase().replaceFirstChar { it.titlecase() }, "C'est là que tu brilles le plus en ce moment.",
                listOf(Color(0xFFF59E0B), Color(0xFFEA580C)))
            val evo = Averages.evolution(period, data.grades)
            if (evo.size >= 3) {
                val delta = evo.last().second - evo.first().second
                out += Slide(if (delta >= 0) "📈" else "📉", "Ta progression", kotlin.math.abs(delta), 2, " pt",
                    if (delta >= 0.05) "de mieux depuis le début du trimestre" else if (delta <= -0.05) "de moins que le début du trimestre" else "stable, comme un roc",
                    if (delta >= 0) "La régularité, ça paie." else "Rien d'irrattrapable : un bon contrôle et ça repart.",
                    listOf(Color(0xFFDB2777), Color(0xFF9333EA)))
            }
        }
        val top = grades.maxByOrNull { it.on20!! }!!
        out += Slide("🌟", "Ta meilleure note", top.on20, if (top.on20!! % 1.0 == 0.0) 0 else 1, "/20",
            top.subjectName.lowercase().replaceFirstChar { it.titlecase() }, top.title.ifBlank { "Un grand moment." },
            listOf(Color(0xFFE11D48), Color(0xFFF97316)))
    } else {
        out += Slide("📭", "Notes", null, 0, "", "Pas encore de notes", "Ouvre l'onglet Notes pour les charger, puis reviens ici.", listOf(Color(0xFF475569), Color(0xFF1E293B)))
    }
    if (focusMin > 0) out += Slide("⏱️", "Mode révision", focusMin.toDouble(), 0, " min", "de révision chronométrée", "Ton cerveau te dit merci.", listOf(Color(0xFF7C3AED), Color(0xFF4338CA)))
    out += Slide("🥚", "Easter eggs", eggs.toDouble(), 0, " / ${EasterEggs.Egg.entries.size}", "surprises trouvées",
        if (eggs == EasterEggs.Egg.entries.size) "Tu les as toutes trouvées. Légende." else "Il en reste à dénicher… cherche bien !", listOf(Color(0xFF16A34A), Color(0xFF65A30D)))
    if (friends > 0) out += Slide("👋", "Tes potes", friends.toDouble(), 0, "", "ami${if (friends > 1) "s" else ""} sur Ardoise", "Les cours, c'est mieux ensemble.", listOf(Color(0xFF0891B2), Color(0xFF0E7490)))
    out += Slide("🎉", "À suivre…", null, 0, "", "Continue comme ça !", "Ardoise te souhaite une super suite d'année.", listOf(Color(0xFF4F46E5), Color(0xFFDB2777)))
    return out
}

@Composable
fun RecapScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.loadGrades(); Focus.load(ctx); EasterEggs.load(ctx) }
    val grades by vm.grades.collectAsStateWithLifecycle()
    val friends by vm.friends.collectAsStateWithLifecycle()
    val eggs by EasterEggs.found.collectAsStateWithLifecycle()
    val focus by Focus.stats.collectAsStateWithLifecycle()
    val name = vm.student?.firstName?.lowercase()?.replaceFirstChar { it.titlecase() } ?: ""
    val list = remember(grades.data, eggs, focus, friends) { slides(name, grades.data, focus.values.sum(), eggs.size, friends.size) }
    var index by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val slide = list[index.coerceIn(0, list.lastIndex)]

    var shown by remember { mutableIntStateOf(-1) }
    LaunchedEffect(index, paused) {
        if (shown != index) { progress.snapTo(0f); shown = index }
        if (paused) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * 6500).toInt().coerceAtLeast(1), easing = LinearEasing))
        if (index < list.lastIndex) index++
    }

    val bg by animateColorAsState(slide.colors[0], tween(600), label = "bg0")
    val bg2 by animateColorAsState(slide.colors[1], tween(600), label = "bg1")
    Box(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(bg, bg2)))
            .pointerInput(list.size) {
                detectTapGestures(
                    onPress = { paused = true; tryAwaitRelease(); paused = false },
                    onTap = { o ->
                        if (o.x < size.width / 3) { if (index > 0) index-- } else if (index < list.lastIndex) index++
                    },
                )
            },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                list.indices.forEach { i ->
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
                        val f = when { i < index -> 1f; i == index -> progress.value; else -> 0f }
                        Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Color.White))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Mon bilan Ardoise", color = Color.White, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp).weight(1f))
                IconButton(onClick = {
                    val text = list.filter { it.value != null }.joinToString("\n") { "${it.emoji} ${it.kicker} : ${fmt(it.value!!, it.decimals)}${it.suffix} ${it.title}" }
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Mon bilan Ardoise ✨\n$text\n\nFais le tien avec Ardoise : ${fr.ardoise.app.data.Friends.SITE}"), "Partager mon bilan"))
                }) { Icon(Icons.Rounded.Share, "Partager", tint = Color.White) }
                IconButton(onClick = nav.pop) { Icon(Icons.Rounded.Close, "Fermer", tint = Color.White) }
            }
            AnimatedContent(index, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(400)) { it / 3 * dir } + fadeIn(tween(400))) togetherWith (slideOutHorizontally(tween(300)) { -it / 4 * dir } + fadeOut(tween(250)))
            }, label = "slide") { i ->
                SlideView(list[i.coerceIn(0, list.lastIndex)])
            }
        }
    }
}

@Composable
private fun SlideView(s: Slide) {
    val count = remember { Animatable(0f) }
    val emoji = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        emoji.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 200f))
    }
    LaunchedEffect(Unit) { delay(150); count.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
    val float = rememberInfiniteTransition(label = "f").animateFloat(-8f, 8f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(s.emoji, fontSize = 88.sp, modifier = Modifier.graphicsLayer { scaleX = emoji.value; scaleY = emoji.value; translationY = float.value })
        Spacer(Modifier.height(20.dp))
        Text(s.kicker.uppercase(), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge, letterSpacing = 2.sp, textAlign = TextAlign.Center)
        if (s.value != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(fmt(s.value * count.value, s.decimals), color = Color.White, fontSize = 76.sp, fontWeight = FontWeight.Black)
                Text(s.suffix, color = Color.White.copy(alpha = 0.85f), fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 14.dp, start = 4.dp))
            }
        }
        Text(s.title, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(s.text, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}
