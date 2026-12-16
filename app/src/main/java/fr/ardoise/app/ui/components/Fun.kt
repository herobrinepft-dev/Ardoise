package fr.ardoise.app.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.EasterEggs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private val confettiColors = listOf(
    Color(0xFFF43F5E), Color(0xFFF59E0B), Color(0xFFFACC15), Color(0xFF22C55E),
    Color(0xFF0EA5E9), Color(0xFF6366F1), Color(0xFFA855F7), Color(0xFFEC4899),
)

private class Piece(val x: Float, val delay: Float, val speed: Float, val drift: Float, val spin: Float, val size: Float, val color: Color, val round: Boolean)

/** Confetti raining over the whole screen each time [trigger] changes (0 = nothing). */
@Composable
fun ConfettiOverlay(trigger: Long, modifier: Modifier = Modifier) {
    if (trigger == 0L) return
    val progress = remember(trigger) { Animatable(0f) }
    val pieces = remember(trigger) {
        List(140) {
            Piece(
                x = Random.nextFloat(), delay = Random.nextFloat() * 0.35f, speed = 0.8f + Random.nextFloat() * 0.7f,
                drift = (Random.nextFloat() - 0.5f) * 0.25f, spin = (Random.nextFloat() - 0.5f) * 1440f,
                size = 7f + Random.nextFloat() * 9f, color = confettiColors.random(), round = Random.nextFloat() < 0.3f,
            )
        }
    }
    LaunchedEffect(trigger) { progress.animateTo(1f, tween(3200, easing = LinearEasing)) }
    if (progress.value >= 1f) return
    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        pieces.forEach { c ->
            val t = ((p - c.delay) / (1f - c.delay)).coerceIn(0f, 1f) * c.speed
            if (t <= 0f) return@forEach
            val y = -40f + t * (size.height + 80f)
            val x = (c.x + c.drift * t + sin(t * 9f + c.x * 20f) * 0.02f) * size.width
            val alpha = if (p > 0.85f) (1f - p) / 0.15f else 1f
            rotate(c.spin * t, Offset(x, y)) {
                if (c.round) drawCircle(c.color.copy(alpha = alpha), c.size / 2, Offset(x, y))
                else drawRect(c.color.copy(alpha = alpha), Offset(x - c.size / 2, y - c.size / 4), Size(c.size, c.size / 2))
            }
        }
    }
}

/** Gentle snowfall (winter holidays), drawn behind the content. */
@Composable
fun SnowOverlay(modifier: Modifier = Modifier, color: Color = Color.White.copy(alpha = 0.55f)) {
    val flakes = remember { List(45) { Triple(Random.nextFloat(), Random.nextFloat(), 2f + Random.nextFloat() * 4f) } }
    val anim = rememberInfiniteTransition(label = "snow")
    val t by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart), label = "t")
    Canvas(modifier.fillMaxSize()) {
        flakes.forEach { (fx, fy, r) ->
            val speed = 0.5f + r / 8f
            val y = ((fy + t * speed) % 1f) * size.height
            val x = (fx + sin((t * 6.28f * 2) + fy * 10f) * 0.015f) * size.width
            drawCircle(color, r, Offset(x, y))
        }
    }
}

/** Calls [onShake] when the phone is shaken firmly a few times in a row. */
@Composable
fun ShakeDetector(onShake: () -> Unit) {
    val ctx = LocalContext.current
    val callback by rememberUpdatedState(onShake)
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var count = 0
        var first = 0L
        var last = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
                if (g < 2.6f) return
                val now = System.currentTimeMillis()
                if (now - last < 180) return
                if (now - first > 1500) { first = now; count = 0 }
                last = now
                if (++count >= 3) { count = 0; first = 0; callback() }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (acc != null) sm.registerListener(listener, acc, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(listener) }
    }
}

/** Secret page: easter eggs found so far, with hints for the others. */
@Composable
fun EasterEggsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { EasterEggs.load(ctx) }
    val found by EasterEggs.found.collectAsStateWithLifecycle()
    val total = EasterEggs.Egg.entries.size
    var confirmReset by remember { mutableStateOf(false) }
    Page(
        title = "Œufs de Pâques", subtitle = "${found.size}/$total trouvés", onBack = onBack,
        actions = {
            IconButton(onClick = { EasterEggs.fireConfetti() }) { Icon(Icons.Rounded.Celebration, "Confettis") }
            IconButton(onClick = { confirmReset = true }) { Icon(Icons.Rounded.RestartAlt, "Recommencer") }
        },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(18.dp)) {
                        Text(
                            if (found.size == total) "🏆 Collection complète !" else "🥚 Chasse aux œufs",
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (found.size == total) "Tu as trouvé toutes les surprises cachées d'Ardoise. Respect."
                            else "Ardoise cache des surprises un peu partout. Les indices ci-dessous t'aideront à les dénicher.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { found.size / total.toFloat() },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                        )
                    }
                }
            }
            items(EasterEggs.Egg.entries) { e ->
                val ok = e.name in found
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (ok) e.emoji else "🥚", fontSize = 30.sp, modifier = Modifier.alpha(if (ok) 1f else 0.5f))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (ok) e.title else "???", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (ok) e.description else "Indice : ${e.hint}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Recommencer la chasse ?") },
        text = { Text("Les œufs trouvés seront cachés à nouveau.") },
        confirmButton = { TextButton(onClick = { EasterEggs.reset(ctx); EasterEggs.find(ctx, EasterEggs.Egg.VERSION, celebrate = false); confirmReset = false }) { Text("Recommencer") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Annuler") } },
    )
}
