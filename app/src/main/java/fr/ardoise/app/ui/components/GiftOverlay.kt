package fr.ardoise.app.ui.components

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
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
import fr.ardoise.app.data.Gift
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private val GiftRed = Color(0xFFC8102E)
private val GiftRedDark = Color(0xFF8E0B21)
private val Ribbon = Color(0xFFF4C152)
private val RibbonDark = Color(0xFFC99528)

private val hints = listOf(
    "Touche le cadeau pour l'ouvrir",
    "Encore !",
    "Il a bougé…",
    "Le ruban se desserre",
    "Ça brille à l'intérieur !",
    "Presque…",
    "Un dernier coup !",
)

private class Spark(val angle: Float, val speed: Float, val size: Float, val color: Color, val born: Long)

/**
 * Full-screen present that drops in, wobbles, and opens after [Gift.TAPS] taps, each tap
 * shaking it harder. Then the lid flies off and what is inside is revealed.
 */
@Composable
fun GiftOverlay(visible: Boolean, onUsePalette: () -> Unit, onSnowGlobe: () -> Unit) {
    val ctx = LocalContext.current
    var stage by remember { mutableIntStateOf(0) } // 0 wrapped, 1 opening, 2 revealed
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(visible) { if (visible) { stage = 0; show = true } }
    if (!show) return
    BackHandler(enabled = stage < 2) { /* the gift has to be opened */ }

    val backdrop by animateFloatAsState(if (stage < 2 || show) 1f else 0f, tween(500), label = "bd")
    Box(
        Modifier.fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xF0182A4A), Color(0xF8060B16))))
            .graphicsLayer { alpha = backdrop }
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        FallingSparkles()
        AnimatedContent(stage == 2, transitionSpec = {
            (fadeIn(tween(600)) + scaleIn(tween(600), initialScale = 0.8f)) togetherWith fadeOut(tween(300))
        }, label = "gift") { revealed ->
            if (!revealed) WrappedGift(onOpening = { stage = 1 }, onOpened = {
                Gift.markOpened(ctx)
                EasterEggs.find(ctx, EasterEggs.Egg.PRESENT, celebrate = false)
                EasterEggs.fireConfetti()
                EasterEggs.fireGifts()
                stage = 2
            })
            else GiftContent(
                onUsePalette = { onUsePalette(); show = false },
                onSnowGlobe = { onSnowGlobe(); show = false },
                onClose = { show = false },
            )
        }
    }
}

@Composable
private fun WrappedGift(onOpening: () -> Unit, onOpened: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var taps by remember { mutableIntStateOf(0) }
    var opening by remember { mutableStateOf(false) }
    val drop = remember { Animatable(-1400f) }
    val shake = remember { Animatable(0f) }
    val squash = remember { Animatable(1f) }
    val lidLift = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    val sparks = remember { mutableStateListOf<Spark>() }

    LaunchedEffect(Unit) {
        drop.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 140f))
    }
    // Idle wobble and an occasional little hop, as if something was moving inside.
    val idle = rememberInfiniteTransition(label = "idle")
    val wobble by idle.animateFloat(-2.5f, 2.5f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "w")
    val hop by idle.animateFloat(0f, 1f, infiniteRepeatable(keyframes {
        durationMillis = 2600
        0f at 0; 0f at 1900; 1f at 2150 using FastOutSlowInEasing; 0f at 2400 using FastOutLinearInEasing; 0f at 2600
    }), label = "h")
    val glowPulse by idle.animateFloat(0.85f, 1.15f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "g")
    val rays by idle.animateFloat(0f, 360f, infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "r")
    val frame by produceState(0L) { while (true) { withFrameMillis { value = it } } }

    val progress = taps / Gift.TAPS.toFloat()

    fun tap() {
        if (opening) return
        taps++
        haptic.performHapticFeedback(if (taps >= Gift.TAPS - 1) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
        val now = System.currentTimeMillis()
        repeat(10 + taps * 3) {
            sparks += Spark(
                Random.nextFloat() * 2f * PI.toFloat(), 260f + Random.nextFloat() * (220f + taps * 50f),
                3f + Random.nextFloat() * 5f, listOf(Ribbon, Color.White, Color(0xFFFFE08A), Color(0xFFFF8FA3)).random(), now,
            )
        }
        if (sparks.size > 220) sparks.removeRange(0, sparks.size - 220)
        scope.launch {
            squash.snapTo(0.82f)
            squash.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
        }
        scope.launch {
            val a = 5f + taps * 2.6f
            shake.animateTo(0f, keyframes {
                durationMillis = 420
                a at 60; -a at 140; a * 0.7f at 220; -a * 0.45f at 300; 0f at 420
            })
        }
        scope.launch { lidLift.animateTo(progress * 0.12f, spring(dampingRatio = 0.5f)) }
        if (taps >= Gift.TAPS) {
            opening = true
            onOpening()
            scope.launch {
                delay(250)
                launch { flash.animateTo(1f, tween(450)); flash.animateTo(0f, tween(700)) }
                lidLift.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
                delay(350)
                onOpened()
            }
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Un cadeau pour toi !",
            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color.White,
            modifier = Modifier.graphicsLayer { translationY = drop.value * 0.3f; alpha = 1f - (-drop.value / 1400f) },
        )
        Spacer(Modifier.height(4.dp))
        Text("Joyeux réveillon de Noël 🎄", style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.height(28.dp))
        Box(
            Modifier.size(300.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null) { tap() },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2, size.height * 0.58f + drop.value)
                // Glow grows with each tap.
                val glow = (0.35f + progress * 0.65f) * glowPulse
                drawCircle(
                    Brush.radialGradient(listOf(Color(0xFFFFD36B).copy(alpha = 0.55f * glow), Color.Transparent), c, size.minDimension * 0.6f),
                    size.minDimension * 0.6f, c,
                )
                if (progress >= 0.4f || lidLift.value > 0.3f) {
                    val a = ((progress - 0.3f) * 1.2f).coerceIn(0f, 0.6f) + flash.value * 0.4f
                    rotate(rays, c) {
                        for (i in 0 until 12) {
                            val ang = i * 30f * PI.toFloat() / 180f
                            val p = Path().apply {
                                moveTo(c.x, c.y)
                                lineTo(c.x + cos(ang - 0.09f) * size.width, c.y + sin(ang - 0.09f) * size.width)
                                lineTo(c.x + cos(ang + 0.09f) * size.width, c.y + sin(ang + 0.09f) * size.width)
                                close()
                            }
                            drawPath(p, Brush.radialGradient(listOf(Color(0xFFFFE6A0).copy(alpha = a), Color.Transparent), c, size.width * 0.7f))
                        }
                    }
                }
                // Sparks
                sparks.forEach { s ->
                    val t = (frame - s.born).coerceAtLeast(0) / 1000f
                    if (t < 0.9f) {
                        val d = s.speed * t
                        val pos = Offset(c.x + cos(s.angle) * d, c.y - 40f + sin(s.angle) * d + 200f * t * t)
                        drawCircle(s.color.copy(alpha = (1f - t / 0.9f)), s.size * (1f - t * 0.6f), pos)
                    }
                }
            }
            Canvas(
                Modifier.size(200.dp).graphicsLayer {
                    translationY = drop.value - hop * 26f
                    rotationZ = shake.value + if (opening) 0f else wobble
                    scaleY = squash.value
                    scaleX = 2f - squash.value
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                }
            ) { drawGift(lidLift.value, progress) }
            // White flash when it opens.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = flash.value }.background(
                Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)))
            ))
        }
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(Gift.TAPS) { i ->
                val on = i < taps
                val sz by animateDpAsState(if (on) 12.dp else 9.dp, spring(dampingRatio = 0.4f), label = "d")
                Box(Modifier.size(sz).clip(CircleShape).background(if (on) Ribbon else Color.White.copy(alpha = 0.25f)))
            }
        }
        Spacer(Modifier.height(14.dp))
        AnimatedContent(hints[taps.coerceIn(0, hints.lastIndex)], label = "hint", transitionSpec = {
            (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut())
        }) { h ->
            Text(h, style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The present itself, in a 200 dp box; [lid] 0 = closed, 1 = flown away. */
private fun DrawScope.drawGift(lid: Float, progress: Float) {
    val w = size.width
    val h = size.height
    val bodyTop = h * 0.42f
    val bodyLeft = w * 0.12f
    val bodyW = w * 0.76f
    val bodyH = h * 0.56f
    // Shadow
    drawOval(Color.Black.copy(alpha = 0.28f), Offset(w * 0.1f, h * 0.95f), Size(w * 0.8f, h * 0.07f))
    // Light escaping from inside
    if (lid > 0.02f || progress > 0.5f) {
        val a = (lid * 1.4f + (progress - 0.5f).coerceAtLeast(0f)).coerceIn(0f, 1f)
        drawOval(
            Brush.radialGradient(listOf(Color(0xFFFFF3C4).copy(alpha = a), Color.Transparent), Offset(w / 2, bodyTop), w * 0.5f),
            Offset(w * 0.05f, bodyTop - h * 0.25f), Size(w * 0.9f, h * 0.5f),
        )
    }
    // Body
    drawRoundRect(
        Brush.verticalGradient(listOf(GiftRed, GiftRedDark), bodyTop, bodyTop + bodyH),
        Offset(bodyLeft, bodyTop), Size(bodyW, bodyH), CornerRadius(w * 0.03f),
    )
    // Little polka dots
    for (i in 0 until 3) for (j in 0 until 3) {
        drawCircle(Color.White.copy(alpha = 0.12f), w * 0.022f, Offset(bodyLeft + bodyW * (0.17f + i * 0.33f), bodyTop + bodyH * (0.2f + j * 0.3f)))
    }
    // Vertical ribbon
    val rw = w * 0.13f
    drawRect(Brush.horizontalGradient(listOf(RibbonDark, Ribbon, RibbonDark), w / 2 - rw / 2, w / 2 + rw / 2), Offset(w / 2 - rw / 2, bodyTop), Size(rw, bodyH))

    // Lid (lifts, tilts and flies off)
    val lidH = h * 0.14f
    val lidW = w * 0.86f
    val lift = lid * h * 1.3f
    translate(left = lid * w * 0.35f, top = -lift) {
        rotate(lid * 38f, Offset(w / 2, bodyTop)) {
            val lidTop = bodyTop - lidH + h * 0.01f
            val a = (1f - (lid - 0.6f).coerceAtLeast(0f) * 2.5f).coerceIn(0f, 1f)
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFFE11D48), GiftRed), lidTop, lidTop + lidH),
                Offset(w / 2 - lidW / 2, lidTop), Size(lidW, lidH), CornerRadius(w * 0.03f), alpha = a,
            )
            drawRect(Ribbon, Offset(w / 2 - rw / 2, lidTop), Size(rw, lidH), alpha = a)
            // Bow: two loops and the knot; the loops loosen as you tap.
            val loose = progress * 0.25f
            val knot = Offset(w / 2, lidTop)
            for (side in listOf(-1f, 1f)) {
                val loop = Path().apply {
                    moveTo(knot.x, knot.y)
                    cubicTo(
                        knot.x + side * w * (0.32f + loose), knot.y - h * (0.30f - loose * 0.3f),
                        knot.x + side * w * (0.36f + loose), knot.y + h * 0.02f,
                        knot.x, knot.y,
                    )
                }
                drawPath(loop, Ribbon, alpha = a)
                drawPath(loop, RibbonDark, style = Stroke(w * 0.012f), alpha = a)
                val tail = Path().apply {
                    moveTo(knot.x, knot.y)
                    lineTo(knot.x + side * w * 0.12f, knot.y + h * (0.16f + loose * 0.2f))
                    lineTo(knot.x + side * w * 0.05f, knot.y + h * (0.13f + loose * 0.2f))
                    close()
                }
                drawPath(tail, RibbonDark, alpha = a)
            }
            drawCircle(Ribbon, w * 0.05f, knot, alpha = a)
            drawCircle(RibbonDark, w * 0.05f, knot, style = Stroke(w * 0.01f), alpha = a)
        }
    }
}

@Composable
private fun FallingSparkles() {
    val flakes = remember { List(40) { Triple(Random.nextFloat(), Random.nextFloat(), 0.4f + Random.nextFloat()) } }
    val t by rememberInfiniteTransition(label = "fs").animateFloat(0f, 1f, infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "t")
    Canvas(Modifier.fillMaxSize()) {
        flakes.forEach { (x, y, s) ->
            val yy = ((y + t * s) % 1f) * size.height
            val xx = x * size.width + sin((t * 6f + x * 10f) * PI.toFloat()) * 12f
            drawCircle(Color.White.copy(alpha = 0.25f + 0.35f * s), 1.5f + s * 2.5f, Offset(xx, yy))
        }
    }
}

// ---------- What is inside ----------

@Composable
private fun GiftContent(onUsePalette: () -> Unit, onSnowGlobe: () -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🎁", fontSize = 56.sp)
        Text(
            "Joyeux Noël !",
            style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, color = Color.White,
        )
        Spacer(Modifier.height(16.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = Color(0xFFFFFBF2)) {
            Text(
                "Merci d'utiliser Ardoise cette année ✨\n\n" +
                    "Entre les contrôles, les devoirs et les réveils difficiles, tu as tenu bon. " +
                    "Ce soir, on oublie les notes : profite de ta famille, de tes amis et des gâteaux.\n\n" +
                    "Pour te remercier, voici deux petites choses rien que pour toi.",
                style = MaterialTheme.typography.bodyLarge, color = Color(0xFF3B2F2F), textAlign = TextAlign.Center,
                modifier = Modifier.padding(20.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        GiftItem("🌌", "Palette exclusive « Aurore »", "Une nouvelle couleur pour toute l'application, et ta montre.", "L'utiliser", onUsePalette)
        Spacer(Modifier.height(10.dp))
        GiftItem("🔮", "Une boule à neige", "Secoue ton téléphone pour faire tomber la neige. Toujours là, dans Mon compte › Personnalisation.", "La secouer", onSnowGlobe)
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(containerColor = Ribbon, contentColor = Color(0xFF3B2A00)),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Merci ! 🎄", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun GiftItem(emoji: String, title: String, text: String, action: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = Color.White.copy(alpha = 0.1f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 34.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White)
                Text(text, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onClick) { Text(action) }
        }
    }
}

// ---------- Snow globe ----------

private class Flake(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float)

/** A snow globe: shake the phone (or swipe inside the glass) and the snow swirls, then settles. */
@Composable
fun SnowGlobeScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val flakes = remember { List(320) { Flake(Random.nextFloat(), 0.55f + Random.nextFloat() * 0.45f, 0f, 0f, 1.2f + Random.nextFloat() * 2.8f) } }
    var tick by remember { mutableLongStateOf(0L) }
    val gravity = remember { floatArrayOf(0f, 9.8f) }
    var shakes by remember { mutableIntStateOf(0) }
    val haptic = LocalHapticFeedback.current

    fun stir(power: Float, dirX: Float = 0f, dirY: Float = -1f) {
        flakes.forEach {
            it.vx += (dirX + (Random.nextFloat() - 0.5f) * 1.6f) * power
            it.vy += (dirY + (Random.nextFloat() - 0.5f) * 1.6f) * power
        }
    }

    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val acc = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var last = 0L
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                gravity[0] = gravity[0] * 0.85f + e.values[0] * 0.15f
                gravity[1] = gravity[1] * 0.85f + e.values[1] * 0.15f
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
                if (g > 1.6f && System.currentTimeMillis() - last > 250) {
                    last = System.currentTimeMillis()
                    stir(0.03f * g, -e.values[0] / 10f, e.values[1] / 10f - 1f)
                    shakes++
                }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (acc != null) sm.registerListener(l, acc, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm?.unregisterListener(l) }
    }

    LaunchedEffect(Unit) {
        delay(400); stir(0.045f)
        var prev = 0L
        while (true) {
            withFrameMillis { now ->
                val dt = if (prev == 0L) 0.016f else ((now - prev) / 1000f).coerceAtMost(0.05f)
                prev = now
                // Gravity follows the phone's tilt; water drag slows everything down.
                val gx = -gravity[0] / 9.8f * 0.05f
                val gy = gravity[1].coerceAtLeast(2f) / 9.8f * 0.05f
                flakes.forEach { f ->
                    f.vx = (f.vx + gx * dt) * (1f - 1.6f * dt)
                    f.vy = (f.vy + gy * dt / (f.r * 0.6f)) * (1f - 1.6f * dt)
                    f.x += f.vx * dt; f.y += f.vy * dt
                    // Keep the flakes inside the round glass.
                    val dx = f.x - 0.5f; val dy = f.y - 0.5f
                    val d = sqrt(dx * dx + dy * dy)
                    if (d > 0.46f) {
                        f.x = 0.5f + dx / d * 0.46f; f.y = 0.5f + dy / d * 0.46f
                        f.vx *= -0.3f; f.vy *= -0.3f
                    }
                    if (f.y > 0.86f) { f.y = 0.86f; f.vy = 0f; f.vx *= 0.8f }
                }
                tick = now
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0B1630), Color(0xFF1B2B4F))))) {
        Row(Modifier.statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Text("Boule à neige", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.fillMaxWidth(0.82f).aspectRatio(0.85f)
                    .pointerInput(Unit) {
                        detectDragGestures { _, drag ->
                            stir(0.0012f * sqrt(drag.x * drag.x + drag.y * drag.y), drag.x / 40f, drag.y / 40f)
                        }
                    }
                    .clickable(remember { MutableInteractionSource() }, indication = null) {
                        stir(0.05f); shakes++; haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
            ) {
                tick.let { }
                val d = size.width
                val r = d / 2
                val c = Offset(d / 2, d / 2)
                // Wooden base
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color(0xFF8B5A2B), Color(0xFF4E2F12)), d * 0.85f, size.height),
                    Offset(d * 0.14f, d * 0.86f), Size(d * 0.72f, size.height - d * 0.86f), CornerRadius(d * 0.05f),
                )
                drawRect(Ribbon, Offset(d * 0.14f, d * 0.93f), Size(d * 0.72f, d * 0.02f))
                // Glass water
                drawCircle(Brush.radialGradient(listOf(Color(0xFF2E5C9A), Color(0xFF10264A)), c, r), r, c)
                // Ground of snow and a little scene
                drawOval(Color(0xFFEFF6FF), Offset(d * 0.1f, d * 0.78f), Size(d * 0.8f, d * 0.16f))
                // House
                drawRect(Color(0xFF9F1239), Offset(d * 0.56f, d * 0.62f), Size(d * 0.2f, d * 0.18f))
                drawPath(Path().apply { moveTo(d * 0.53f, d * 0.63f); lineTo(d * 0.66f, d * 0.52f); lineTo(d * 0.79f, d * 0.63f); close() }, Color(0xFFF8FAFC))
                drawRect(Color(0xFFFDE68A), Offset(d * 0.6f, d * 0.67f), Size(d * 0.05f, d * 0.05f))
                drawRect(Color(0xFF5B3A1A), Offset(d * 0.68f, d * 0.7f), Size(d * 0.045f, d * 0.1f))
                // Tree
                for (i in 0 until 3) {
                    val top = d * (0.42f + i * 0.09f)
                    val half = d * (0.08f + i * 0.035f)
                    drawPath(Path().apply { moveTo(d * 0.34f, top); lineTo(d * 0.34f - half, top + d * 0.14f); lineTo(d * 0.34f + half, top + d * 0.14f); close() }, Color(0xFF15803D))
                }
                drawRect(Color(0xFF5B3A1A), Offset(d * 0.32f, d * 0.74f), Size(d * 0.04f, d * 0.06f))
                drawCircle(Ribbon, d * 0.02f, Offset(d * 0.34f, d * 0.41f))
                // Snow
                flakes.forEach { f -> drawCircle(Color.White.copy(alpha = 0.92f), f.r * d / 360f * 0.75f, Offset(f.x * d, f.y * d)) }
                // Glass reflection
                drawArc(Color.White.copy(alpha = 0.18f), 200f, 70f, false, Offset(d * 0.12f, d * 0.12f), Size(d * 0.76f, d * 0.76f), style = Stroke(d * 0.03f))
                drawCircle(Color.White.copy(alpha = 0.25f), r, c, style = Stroke(d * 0.008f))
            }
        }
        Text(
            if (shakes == 0) "Secoue ton téléphone, touche ou glisse dans la boule" else "❄️ $shakes tempête${if (shakes > 1) "s" else ""} de neige",
            style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f),
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp),
        )
    }
}
