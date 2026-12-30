package fr.ardoise.app

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.ardoise.app.data.ChristmasMidnight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * "JOYEUX NOËL" at Christmas midnight: night sky, snow, fireworks, Santa's sleigh in front of
 * the moon and golden letters falling into place. It can show over the lock screen; nothing of
 * the student's data is visible here, and "Ouvrir Ardoise" asks to unlock first.
 */
class NoelActivity : ComponentActivity() {
    companion object { const val EXTRA_PREVIEW = "noel_preview" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (!intent.getBooleanExtra(EXTRA_PREVIEW, false)) ChristmasMidnight.markShown(this)
        celebrate()
        setContent { NoelScene(onOpen = ::openArdoise, onClose = ::finish) }
    }

    /** A little "ding-ding" in the hand. */
    private fun celebrate() = runCatching {
        val v = getSystemService(Vibrator::class.java) ?: return@runCatching
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 60, 120, 60, 260, 140), intArrayOf(0, 160, 0, 160, 0, 255), -1))
        }
    }

    private fun openArdoise() {
        val go = {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }
        val km = getSystemService(KeyguardManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && km?.isKeyguardLocked == true) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { go() }
            })
        } else go()
    }
}

private val Gold = Color(0xFFFFD86B)
private val GoldDeep = Color(0xFFF59E0B)
private val GoldLight = Color(0xFFFFF4C2)
private val FireworkColors = listOf(
    Color(0xFFFFD86B), Color(0xFFEF4444), Color(0xFF22C55E), Color(0xFFF8FAFC),
    Color(0xFFF472B6), Color(0xFF60A5FA), Color(0xFFFB923C),
)

private class Burst(val start: Float, val x: Float, val y: Float, val seed: Int, val rocket: Boolean)

@Composable
private fun NoelScene(onOpen: () -> Unit, onClose: () -> Unit) {
    // Scene clock in seconds.
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val t0 = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - t0) / 1e9f }
    }
    val taps = remember { mutableStateListOf<Burst>() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF040822), Color(0xFF101A4A), Color(0xFF2B1650), Color(0xFF4A1638))))
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    taps.add(Burst(time, p.x / size.width, p.y / size.height, Random.nextInt(), rocket = false))
                    if (taps.size > 12) taps.removeAt(0)
                }
            },
    ) {
        val density = LocalDensity.current.density
        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
        Canvas(Modifier.fillMaxSize()) {
            val t = time
            drawStars(t)
            drawMoonAndSleigh(t, paint, density)
            drawFireworks(t, taps, density)
            drawSnow(t, density)
        }

        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Title(time)
            Spacer(Modifier.height(18.dp))
            Emojis(time)
            Spacer(Modifier.height(22.dp))
            AnimatedVisibility(time > 2.6f, enter = fadeIn(tween(900)) + slideInVertically(tween(900)) { it / 2 }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Il est minuit : c'est Noël ! ✨",
                        color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Ardoise te souhaite de merveilleuses fêtes, plein de cadeaux et de bons moments avec ceux que tu aimes.",
                        color = Color.White.copy(alpha = 0.78f), fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 21.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "25 décembre ${LocalDate.now().let { if (it.monthValue == 1) it.year - 1 else it.year }}",
                        color = Gold.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            AnimatedVisibility(time > 3.8f, enter = fadeIn(tween(800))) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(
                        onClick = onOpen,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF3B1D05)),
                        modifier = Modifier.fillMaxWidth(0.78f).height(54.dp),
                    ) { Text("Ouvrir Ardoise", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = onClose) { Text("Fermer", color = Color.White.copy(alpha = 0.7f)) }
                    Text("Touche le ciel pour lancer des feux d'artifice 🎆", color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp)
                }
            }
        }
    }
}

/** "JOYEUX" then "NOËL": golden letters falling from the sky one by one, with a bounce. */
@Composable
private fun Title(time: Float) {
    val shimmer = (time * 260f) % 1400f
    val brush = Brush.linearGradient(
        listOf(GoldDeep, Gold, GoldLight, Gold, GoldDeep),
        start = Offset(shimmer - 700f, 0f), end = Offset(shimmer, 260f), tileMode = TileMode.Mirror,
    )
    val glow = Shadow(Gold.copy(alpha = 0.75f), Offset.Zero, blurRadius = 38f)
    val breathe = if (time > 2.2f) 1f + 0.025f * sin((time - 2.2f) * 2.4f) else 1f
    Column(
        Modifier.graphicsLayer { scaleX = breathe; scaleY = breathe },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Word("JOYEUX", 0.35f, 46.sp, 9.sp, brush, glow)
        Word("NOËL", 0.35f + 6 * 0.09f + 0.15f, 92.sp, 4.sp, brush, glow)
    }
}

@Composable
private fun Word(text: String, delayS: Float, size: androidx.compose.ui.unit.TextUnit, spacing: androidx.compose.ui.unit.TextUnit, brush: Brush, glow: Shadow) {
    Row {
        text.forEachIndexed { i, c ->
            val drop = remember { Animatable(-1f) }
            val spin = remember { Animatable(if (i % 2 == 0) -35f else 35f) }
            val alpha = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(((delayS + i * 0.09f) * 1000).toLong())
                launch { alpha.animateTo(1f, tween(250)) }
                launch { spin.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)) }
                drop.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
            }
            Text(
                c.toString(),
                style = TextStyle(
                    brush = brush, shadow = glow, fontSize = size, fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Serif, letterSpacing = spacing,
                ),
                modifier = Modifier.graphicsLayer {
                    translationY = drop.value * 900f
                    rotationZ = spin.value
                    this.alpha = alpha.value
                },
            )
        }
    }
}

@Composable
private fun Emojis(time: Float) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        listOf("🎄", "🎅", "🎁", "⛄", "🦌").forEachIndexed { i, e ->
            val start = 1.6f + i * 0.12f
            val k = ((time - start) / 0.5f).coerceIn(0f, 1f)
            val bounce = if (time > start + 0.5f) sin((time - start) * 4f + i) * 6f else 0f
            Text(
                e, fontSize = 30.sp,
                modifier = Modifier.graphicsLayer {
                    alpha = k; scaleX = 0.4f + 0.6f * k; scaleY = 0.4f + 0.6f * k
                    translationY = bounce * density - (1f - k) * 40f
                },
            )
        }
    }
}

// ---------- Canvas layers ----------

private val stars = List(110) { Random(it * 31 + 7).let { r -> floatArrayOf(r.nextFloat(), r.nextFloat() * 0.75f, r.nextFloat() * 2.2f + 0.6f, r.nextFloat() * 6f, r.nextFloat() * 2f + 1f) } }

private fun DrawScope.drawStars(t: Float) {
    for (s in stars) {
        val a = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * s[4] + s[3]))
        drawCircle(Color.White.copy(alpha = a * 0.9f), s[2] * density / 2f, Offset(s[0] * size.width, s[1] * size.height))
    }
}

private val flakes = List(150) { Random(it * 17 + 3).let { r -> floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat() * 3f + 1.2f, r.nextFloat() * 0.06f + 0.035f, r.nextFloat() * 6f) } }

private fun DrawScope.drawSnow(t: Float, density: Float) {
    for (f in flakes) {
        val y = ((f[1] + t * f[3]) % 1.05f) * size.height
        val x = (f[0] * size.width + sin(t * 0.8f + f[4]) * 18f * density + size.width) % size.width
        drawCircle(Color.White.copy(alpha = 0.55f + f[2] / 10f), f[2] * density / 2f, Offset(x, y))
    }
}

private fun DrawScope.drawMoonAndSleigh(t: Float, paint: Paint, density: Float) {
    val moon = Offset(size.width * 0.78f, size.height * 0.14f)
    val r = 38f * density
    drawCircle(Brush.radialGradient(listOf(GoldLight.copy(alpha = 0.35f), Color.Transparent), moon, r * 3.2f), r * 3.2f, moon)
    drawCircle(Color(0xFFFFF7D6), r, moon)
    drawCircle(Color(0xFFEDE3B5), r * 0.22f, moon + Offset(-r * 0.3f, -r * 0.2f))
    drawCircle(Color(0xFFEDE3B5), r * 0.14f, moon + Offset(r * 0.35f, r * 0.3f))

    // Santa crosses the sky every 12 seconds, passing in front of the moon.
    val cycle = ((t - 1.2f) % 12f).let { if (t < 1.2f) -1f else it }
    if (cycle in 0f..6f) {
        val p = cycle / 6f
        paint.textSize = 30f * density
        val text = "🦌🦌🦌🛷🎅"
        val tw = paint.measureText(text)
        val x = size.width + 20f - p * (size.width + tw + 80f)
        val y = moon.y + 14f * density - sin(p * PI.toFloat()) * 40f * density + sin(p * 14f) * 6f * density
        for (k in 1..18) {
            val tx = x + tw + k * 12f * density
            val ty = y - 10f * density + sin(p * 14f + k * 0.5f) * 8f * density
            drawCircle(Gold.copy(alpha = (1f - k / 19f) * 0.85f), (5f - k * 0.22f).coerceAtLeast(1f) * density / 2f, Offset(tx, ty))
        }
        drawIntoCanvas { it.nativeCanvas.drawText(text, x, y, paint) }
    }
}

/** Automatic show (a rocket every 0.8 s from 2 s) plus the bursts the user taps. */
private fun DrawScope.drawFireworks(t: Float, taps: List<Burst>, density: Float) {
    val first = 2f
    val every = 0.8f
    if (t > first - 0.7f) {
        val last = ((t - first) / every).toInt()
        for (i in (last - 3).coerceAtLeast(0)..last + 1) {
            val r = Random(i * 7919 + 13)
            drawBurst(Burst(first + i * every, 0.12f + r.nextFloat() * 0.76f, 0.1f + r.nextFloat() * 0.32f, i, rocket = true), t, density)
        }
    }
    for (b in taps) drawBurst(b, t, density)
}

private fun DrawScope.drawBurst(b: Burst, t: Float, density: Float) {
    val r = Random(b.seed)
    val color = FireworkColors[r.nextInt(FireworkColors.size)]
    val second = FireworkColors[r.nextInt(FireworkColors.size)]
    val center = Offset(b.x * size.width, b.y * size.height)
    val age = t - b.start
    if (b.rocket && age in -0.6f..0f) {
        val k = 1f + age / 0.6f
        val from = Offset(center.x + (r.nextFloat() - 0.5f) * 60f * density, size.height)
        val pos = from + (center - from) * (1f - (1f - k) * (1f - k))
        drawCircle(GoldLight, 2.6f * density, pos)
        for (j in 1..6) drawCircle(Gold.copy(alpha = 0.5f - j * 0.07f), (2.2f - j * 0.25f) * density, pos + Offset(0f, j * 9f * density))
        return
    }
    if (age < 0f || age > 1.9f) return
    val fade = (1f - age / 1.9f).coerceIn(0f, 1f)
    val n = 56
    val speed = (110f + r.nextFloat() * 80f) * density
    val spread = 1f - (1f - (age / 1.1f).coerceAtMost(1f)).let { it * it * it }
    if (age < 0.15f) drawCircle(Color.White.copy(alpha = (1f - age / 0.15f) * 0.8f), 26f * density * (age / 0.15f + 0.3f), center)
    for (k in 0 until n) {
        val a = k * 2f * PI.toFloat() / n + r.nextFloat() * 0.08f
        val sp = speed * (0.75f + 0.25f * ((k * 37) % 11) / 10f)
        val pos = center + Offset(cos(a) * sp * spread, sin(a) * sp * spread + 38f * density * age * age)
        val c = if (k % 3 == 0) second else color
        val twinkle = if (age > 1f) (0.6f + 0.4f * sin(age * 40f + k)) else 1f
        drawCircle(c.copy(alpha = fade * 0.22f), 9f * density * fade, pos)
        drawCircle(c.copy(alpha = fade * twinkle), 3.2f * density * (0.6f + fade * 0.6f), pos)
        drawCircle(Color.White.copy(alpha = fade * twinkle * 0.7f), 1.2f * density, pos)
    }
}
