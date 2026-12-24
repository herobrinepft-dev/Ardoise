package fr.ardoise.app.ui.screens

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.ardoise.app.data.EasterEggs
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Best scores, kept on this device. */
private object Scores {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("games", Context.MODE_PRIVATE)
    fun best(ctx: Context, game: String) = prefs(ctx).getInt("best_$game", 0)
    fun played(ctx: Context, game: String) = prefs(ctx).getInt("played_$game", 0)
    /** Records a score; returns true when it is a new record. */
    fun submit(ctx: Context, game: String, score: Int): Boolean {
        val p = prefs(ctx)
        val record = score > p.getInt("best_$game", 0)
        p.edit().putInt("played_$game", p.getInt("played_$game", 0) + 1)
            .apply { if (record) putInt("best_$game", score) }.apply()
        return record
    }
}

@Composable
fun GamesScreen(nav: Nav) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { refresh++ }
    Page(title = "Jeux", subtitle = "Une petite pause entre deux révisions", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                GameCard(
                    "🧮", "Calcul éclair", "60 secondes pour enchaîner un maximum de calculs. Plus tu enchaînes, plus ça rapporte.",
                    Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF7C3AED))),
                    remember(refresh) { Scores.best(ctx, "math") }, remember(refresh) { Scores.played(ctx, "math") },
                ) { nav.push("game:math") }
            }
            item {
                GameCard(
                    "❄️", "Attrape-flocons", "Touche les flocons avant qu'ils ne touchent le sol. Les dorés valent plus… mais évite le charbon !",
                    Brush.linearGradient(listOf(Color(0xFF0369A1), Color(0xFF0EA5E9))),
                    remember(refresh) { Scores.best(ctx, "flakes") }, remember(refresh) { Scores.played(ctx, "flakes") },
                ) { nav.push("game:flakes") }
            }
        }
    }
}

@Composable
private fun GameCard(emoji: String, title: String, text: String, bg: Brush, best: Int, played: Int, onPlay: () -> Unit) {
    Surface(onClick = onPlay, shape = RoundedCornerShape(28.dp), color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.background(bg).padding(20.dp)) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(emoji, fontSize = 40.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                        Text(
                            if (played == 0) "Jamais joué" else "Record : $best · $played partie${if (played > 1) "s" else ""}",
                            style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                    Icon(Icons.Rounded.PlayCircle, null, tint = Color.White, modifier = Modifier.size(44.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
            }
        }
    }
}

// ---------- Shared game frame ----------

@Composable
private fun GameFrame(title: String, bg: Brush, onBack: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(bg)) {
        content()
        Row(Modifier.statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun GameOver(score: Int, best: Int, record: Boolean, details: String, onReplay: () -> Unit, onQuit: () -> Unit) {
    val scale = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.45f)) }
    Column(
        Modifier.fillMaxSize().padding(32.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(if (record) "🏆" else "⏱️", fontSize = 64.sp)
        Text(if (record) "Nouveau record !" else "Terminé !", style = MaterialTheme.typography.headlineMedium, color = Color.White, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(8.dp))
        Text("$score", fontSize = 72.sp, color = Color.White, fontWeight = FontWeight.Black)
        Text("points", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.height(8.dp))
        Text(details, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center)
        if (!record && best > 0) Text("Record : $best", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(28.dp))
        Button(onClick = onReplay, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black), modifier = Modifier.fillMaxWidth().height(54.dp)) {
            Icon(Icons.Rounded.Replay, null); Spacer(Modifier.width(8.dp)); Text("Rejouer", fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onQuit) { Text("Retour aux jeux", color = Color.White) }
    }
}

@Composable
private fun Countdown(onDone: () -> Unit) {
    var n by remember { mutableIntStateOf(3) }
    val s = remember { Animatable(1.6f) }
    LaunchedEffect(Unit) {
        while (n > 0) { s.snapTo(1.6f); s.animateTo(1f, tween(700, easing = FastOutSlowInEasing)); delay(200); n-- }
        onDone()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(if (n > 0) "$n" else "Go !", fontSize = 120.sp, color = Color.White, fontWeight = FontWeight.Black, modifier = Modifier.graphicsLayer { scaleX = s.value; scaleY = s.value; alpha = 2f - s.value })
    }
}

// ---------- Calcul éclair ----------

private data class Question(val text: String, val answer: Int)

private fun question(level: Int): Question {
    val r = Random
    return when (r.nextInt(if (level < 3) 2 else 4)) {
        0 -> { val a = r.nextInt(2, 10 + level * 8); val b = r.nextInt(2, 10 + level * 8); Question("$a + $b", a + b) }
        1 -> { val a = r.nextInt(5, 15 + level * 8); val b = r.nextInt(1, a); Question("$a − $b", a - b) }
        2 -> { val a = r.nextInt(2, 6 + level); val b = r.nextInt(2, 10); Question("$a × $b", a * b) }
        else -> { val b = r.nextInt(2, 10); val q = r.nextInt(2, 6 + level); Question("${b * q} ÷ $b", q) }
    }
}

@Composable
fun MathGameScreen(nav: Nav) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableIntStateOf(0) } // 0 countdown, 1 playing, 2 over
    var score by remember { mutableIntStateOf(0) }
    var combo by remember { mutableIntStateOf(0) }
    var bestCombo by remember { mutableIntStateOf(0) }
    var good by remember { mutableIntStateOf(0) }
    var bad by remember { mutableIntStateOf(0) }
    var timeLeft by remember { mutableIntStateOf(60) }
    var q by remember { mutableStateOf(question(0)) }
    var input by remember { mutableStateOf("") }
    var record by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val pop = remember { Animatable(1f) }
    val bg = Brush.verticalGradient(listOf(Color(0xFF312E81), Color(0xFF6D28D9)))

    fun reset() { score = 0; combo = 0; bestCombo = 0; good = 0; bad = 0; timeLeft = 60; q = question(0); input = ""; phase = 0 }

    LaunchedEffect(phase) {
        if (phase == 1) {
            while (timeLeft > 0) { delay(1000); timeLeft-- }
            record = Scores.submit(ctx, "math", score)
            if (score >= 40) EasterEggs.find(ctx, EasterEggs.Egg.MATHLETE)
            if (record) EasterEggs.fireConfetti()
            phase = 2
        }
    }

    fun submit() {
        val v = input.toIntOrNull() ?: return
        if (v == q.answer) {
            combo++; good++; bestCombo = maxOf(bestCombo, combo)
            score += 1 + (combo / 5)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            scope.launch { pop.snapTo(1.25f); pop.animateTo(1f, spring(dampingRatio = 0.4f)) }
            q = question(good / 5)
        } else {
            combo = 0; bad++
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch { shake.animateTo(0f, keyframes { durationMillis = 300; 18f at 50; -18f at 120; 10f at 190; 0f at 300 }) }
        }
        input = ""
    }

    GameFrame("Calcul éclair", bg, nav.pop) {
        when (phase) {
            0 -> Countdown { phase = 1 }
            2 -> GameOver(
                score, Scores.best(ctx, "math"), record,
                "$good bonne${if (good > 1) "s" else ""} réponse${if (good > 1) "s" else ""} · $bad erreur${if (bad > 1) "s" else ""} · meilleure série ×$bestCombo",
                onReplay = { reset() }, onQuit = nav.pop,
            )
            else -> Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp, start = 20.dp, end = 20.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("⭐ $score", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (combo >= 3) Text("🔥 ×$combo", style = MaterialTheme.typography.titleMedium, color = Color(0xFFFDE68A), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(16.dp))
                    Text("⏱ $timeLeft s", style = MaterialTheme.typography.titleLarge, color = if (timeLeft <= 10) Color(0xFFFCA5A5) else Color.White, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(
                    progress = { timeLeft / 60f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp).clip(CircleShape),
                    color = Color.White, trackColor = Color.White.copy(alpha = 0.2f), drawStopIndicator = {},
                )
                Spacer(Modifier.weight(1f))
                Text(
                    q.text, fontSize = 56.sp, color = Color.White, fontWeight = FontWeight.Black,
                    modifier = Modifier.graphicsLayer { translationX = shake.value; scaleX = pop.value; scaleY = pop.value },
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth(0.6f).height(64.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) { Text(input.ifEmpty { "?" }, fontSize = 36.sp, color = Color.White.copy(alpha = if (input.isEmpty()) 0.4f else 1f), fontWeight = FontWeight.Bold) }
                Spacer(Modifier.weight(1f))
                val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
                keys.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { k ->
                            Surface(
                                onClick = {
                                    when (k) {
                                        "⌫" -> input = input.dropLast(1)
                                        "OK" -> submit()
                                        else -> if (input.length < 4) {
                                            input += k
                                            // Auto-validate as soon as the answer has the right number of digits.
                                            if (input.length == q.answer.toString().length && input.toIntOrNull() == q.answer) submit()
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(18.dp),
                                color = if (k == "OK") Color(0xFFFDE68A) else Color.White.copy(alpha = 0.14f),
                                modifier = Modifier.weight(1f).height(60.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (k == "⌫") Icon(Icons.AutoMirrored.Rounded.Backspace, "Effacer", tint = Color.White)
                                    else Text(k, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (k == "OK") Color(0xFF3B2A00) else Color.White)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

// ---------- Attrape-flocons ----------

private enum class FlakeKind { NORMAL, GOLD, COAL }

private class Falling(var x: Float, var y: Float, val speed: Float, val size: Float, val kind: FlakeKind, val spin: Float)
private class Burst(val x: Float, val y: Float, val born: Long, val color: Color, val text: String)

@Composable
fun FlakesGameScreen(nav: Nav) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var phase by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var caught by remember { mutableIntStateOf(0) }
    var record by remember { mutableStateOf(false) }
    val items = remember { mutableStateListOf<Falling>() }
    val bursts = remember { mutableStateListOf<Burst>() }
    var frame by remember { mutableLongStateOf(0L) }
    val bg = Brush.verticalGradient(listOf(Color(0xFF0C1E3E), Color(0xFF1E3A8A), Color(0xFF3B82F6)))

    fun reset() { score = 0; lives = 3; caught = 0; items.clear(); bursts.clear(); phase = 0 }

    LaunchedEffect(phase) {
        if (phase != 1) return@LaunchedEffect
        var last = 0L
        var spawnIn = 0f
        val start = System.currentTimeMillis()
        while (lives > 0) {
            withFrameMillis { t ->
                val dt = if (last == 0L) 0.016f else ((t - last) / 1000f).coerceAtMost(0.05f)
                last = t
                val elapsed = (System.currentTimeMillis() - start) / 1000f
                val difficulty = 1f + elapsed / 25f
                spawnIn -= dt
                if (spawnIn <= 0f) {
                    spawnIn = (0.9f / difficulty).coerceAtLeast(0.28f)
                    val roll = Random.nextFloat()
                    val kind = when { roll < 0.08f -> FlakeKind.GOLD; roll < 0.08f + (0.06f * difficulty).coerceAtMost(0.22f) -> FlakeKind.COAL; else -> FlakeKind.NORMAL }
                    items += Falling(0.08f + Random.nextFloat() * 0.84f, -0.05f, (0.16f + Random.nextFloat() * 0.1f) * difficulty, 0.045f + Random.nextFloat() * 0.03f, kind, Random.nextFloat() * 2 - 1)
                }
                val gone = mutableListOf<Falling>()
                items.forEach { f ->
                    f.y += f.speed * dt
                    if (f.y > 1.02f) {
                        gone += f
                        if (f.kind != FlakeKind.COAL) lives--
                    }
                }
                items.removeAll(gone)
                bursts.removeAll { System.currentTimeMillis() - it.born > 700 }
                frame = t
            }
        }
        record = Scores.submit(ctx, "flakes", score)
        if (record) EasterEggs.fireConfetti()
        phase = 2
    }

    GameFrame("Attrape-flocons", bg, nav.pop) {
        when (phase) {
            0 -> Countdown { phase = 1 }
            2 -> GameOver(score, Scores.best(ctx, "flakes"), record, "$caught flocon${if (caught > 1) "s" else ""} attrapé${if (caught > 1) "s" else ""}", onReplay = { reset() }, onQuit = nav.pop)
            else -> {
                Canvas(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures { p ->
                            val w = size.width.toFloat(); val h = size.height.toFloat()
                            val hit = items.lastOrNull { f ->
                                val dx = f.x * w - p.x; val dy = f.y * h - p.y
                                val r = f.size * w * 1.5f
                                dx * dx + dy * dy < r * r
                            } ?: return@detectTapGestures
                            items.remove(hit)
                            when (hit.kind) {
                                FlakeKind.NORMAL -> { score += 1; caught++; bursts += Burst(p.x, p.y, System.currentTimeMillis(), Color.White, "+1") }
                                FlakeKind.GOLD -> { score += 5; caught++; bursts += Burst(p.x, p.y, System.currentTimeMillis(), Color(0xFFFDE047), "+5") }
                                FlakeKind.COAL -> { lives--; bursts += Burst(p.x, p.y, System.currentTimeMillis(), Color(0xFFF87171), "−❤") }
                            }
                            haptic.performHapticFeedback(if (hit.kind == FlakeKind.COAL) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                        }
                    }
                ) {
                    frame.let { }
                    // Snowy ground
                    drawRect(Color.White.copy(alpha = 0.9f), Offset(0f, size.height * 0.985f))
                    items.forEach { f ->
                        val c = Offset(f.x * size.width, f.y * size.height)
                        val r = f.size * size.width
                        when (f.kind) {
                            FlakeKind.COAL -> {
                                drawCircle(Color(0xFF1F2937), r * 0.9f, c)
                                drawCircle(Color(0xFF4B5563), r * 0.35f, c + Offset(-r * 0.25f, -r * 0.25f))
                            }
                            else -> drawSnowflake(c, r, if (f.kind == FlakeKind.GOLD) Color(0xFFFDE047) else Color.White, f.y * 360f * f.spin)
                        }
                    }
                    val now = System.currentTimeMillis()
                    bursts.forEach { b ->
                        val t = (now - b.born) / 700f
                        for (i in 0 until 8) {
                            val a = i / 8f * 2 * PI.toFloat()
                            drawCircle(b.color.copy(alpha = 1f - t), 5f * (1 - t) + 2f, Offset(b.x + cos(a) * 80f * t, b.y + sin(a) * 80f * t))
                        }
                    }
                }
                bursts.forEach { b ->
                    key(b.born) {
                        val t = remember { Animatable(0f) }
                        LaunchedEffect(Unit) { t.animateTo(1f, tween(700)) }
                        Text(
                            b.text, color = b.color, fontWeight = FontWeight.Black, fontSize = 22.sp,
                            modifier = Modifier.graphicsLayer { translationX = b.x - 20f; translationY = b.y - 60f - t.value * 80f; alpha = 1f - t.value },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp, start = 20.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("❄️ $score", style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                    Text("❤️".repeat(lives.coerceAtLeast(0)) + "🤍".repeat((3 - lives).coerceIn(0, 3)), fontSize = 22.sp)
                }
            }
        }
    }
}

private fun DrawScope.drawSnowflake(c: Offset, r: Float, color: Color, angle: Float) {
    rotate(angle, c) {
        val stroke = Stroke(r * 0.16f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        for (i in 0 until 6) {
            val a = i / 6f * 2 * PI.toFloat()
            val end = Offset(c.x + cos(a) * r, c.y + sin(a) * r)
            drawLine(color, c, end, stroke.width, androidx.compose.ui.graphics.StrokeCap.Round)
            val m = Offset(c.x + cos(a) * r * 0.55f, c.y + sin(a) * r * 0.55f)
            for (s in listOf(-0.6f, 0.6f)) {
                drawLine(color, m, Offset(m.x + cos(a + s) * r * 0.3f, m.y + sin(a + s) * r * 0.3f), stroke.width * 0.8f, androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
        drawCircle(color, r * 0.14f, c)
    }
}
