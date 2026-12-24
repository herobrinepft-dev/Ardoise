package fr.ardoise.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.ardoise.app.data.EasterEggs
import fr.ardoise.app.data.Festive
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

object XmasColors {
    val Pine = Color(0xFF14532D)
    val PineLight = Color(0xFF1F7A4A)
    val Cranberry = Color(0xFFB91C3C)
    val Gold = Color(0xFFE7B84B)
    val Snow = Color(0xFFF8FAFC)
    val bulbs = listOf(Color(0xFFEF4444), Color(0xFFFBBF24), Color(0xFF22C55E), Color(0xFF60A5FA), Color(0xFFF472B6))
}

/**
 * Light garland hanging at the top of the home screen. Bulbs twinkle slowly; tapping it
 * five times in a row sends Santa's sleigh across the screen.
 */
@Composable
fun ChristmasGarland(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val t = rememberInfiniteTransition(label = "garland")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "p")
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    val wire = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    Canvas(
        modifier.fillMaxWidth().height(30.dp).clickable(remember { MutableInteractionSource() }, indication = null) {
            val now = System.currentTimeMillis()
            taps = if (now - lastTap < 1200) taps + 1 else 1
            lastTap = now
            if (taps >= 5) {
                taps = 0
                EasterEggs.fireSleigh()
                EasterEggs.find(ctx, EasterEggs.Egg.SANTA, celebrate = false)
            }
        },
    ) {
        val swags = 4
        val w = size.width / swags
        val sag = size.height * 0.55f
        val path = Path()
        for (i in 0 until swags) {
            val x0 = i * w
            path.moveTo(x0, 2f)
            path.quadraticTo(x0 + w / 2, 2f + sag * 2, x0 + w, 2f)
        }
        drawPath(path, wire, style = Stroke(width = 2.2f))
        val perSwag = 5
        for (i in 0 until swags) for (j in 1..perSwag) {
            val u = j / (perSwag + 1f)
            val x = i * w + u * w
            val y = 2f + sag * 2 * 2 * u * (1 - u) // quadratic bezier height
            val k = i * perSwag + j
            val c = XmasColors.bulbs[k % XmasColors.bulbs.size]
            val glow = 0.55f + 0.45f * ((sin(phase + k * 1.7f) + 1f) / 2f)
            drawCircle(c.copy(alpha = 0.25f * glow), 13f, Offset(x, y + 9f))
            drawCircle(c.copy(alpha = glow), 6.5f, Offset(x, y + 9f))
            drawRect(wire, Offset(x - 2.5f, y), androidx.compose.ui.geometry.Size(5f, 4f))
        }
    }
}

/** A small decorated fir tree; the star lights up (and grows) when [lit]. */
@Composable
fun ChristmasTree(lit: Boolean, modifier: Modifier = Modifier, onStar: () -> Unit = {}) {
    val t = rememberInfiniteTransition(label = "tree")
    val tw by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "tw")
    val starScale by animateFloatAsState(if (lit) 1.35f else 1f, spring(dampingRatio = 0.35f), label = "star")
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2
            // Trunk
            drawRect(Color(0xFF7C4A2D), Offset(cx - w * 0.07f, h * 0.82f), androidx.compose.ui.geometry.Size(w * 0.14f, h * 0.14f))
            // Three tiers
            val tiers = listOf(Triple(0.18f, 0.48f, 0.30f), Triple(0.34f, 0.68f, 0.40f), Triple(0.50f, 0.86f, 0.48f))
            tiers.forEachIndexed { i, (top, bottom, half) ->
                val p = Path().apply {
                    moveTo(cx, h * top); lineTo(cx + w * half, h * bottom); lineTo(cx - w * half, h * bottom); close()
                }
                drawPath(p, Brush.verticalGradient(listOf(XmasColors.PineLight, XmasColors.Pine), startY = h * top, endY = h * bottom))
                // Ornaments
                val n = 2 + i
                for (k in 0 until n) {
                    val u = (k + 1f) / (n + 1f)
                    val x = cx - w * half * 0.8f + u * w * half * 1.6f
                    val y = h * bottom - h * 0.05f
                    val c = XmasColors.bulbs[(i * 3 + k) % XmasColors.bulbs.size]
                    val a = 0.7f + 0.3f * ((sin(tw + i * 2f + k) + 1f) / 2f)
                    drawCircle(c.copy(alpha = a), w * 0.045f, Offset(x, y))
                }
            }
            // Star
            val r = w * 0.09f * starScale
            val sy = h * 0.14f
            if (lit) drawCircle(XmasColors.Gold.copy(alpha = 0.35f), r * 2.2f, Offset(cx, sy))
            val star = Path()
            for (k in 0 until 10) {
                val rad = if (k % 2 == 0) r else r * 0.45f
                val a = -PI / 2 + k * PI / 5
                val x = cx + (rad * kotlin.math.cos(a)).toFloat()
                val y = sy + (rad * sin(a)).toFloat()
                if (k == 0) star.moveTo(x, y) else star.lineTo(x, y)
            }
            star.close()
            drawPath(star, if (lit) XmasColors.Gold else XmasColors.Gold.copy(alpha = 0.75f))
        }
        // Tap target on the star.
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth(0.5f).fillMaxHeight(0.3f)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onStar),
        )
    }
}

/** Seasonal card on the home screen: countdown, tree and advent calendar. */
@Composable
fun ChristmasCard(onAdvent: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    var opened by remember { mutableStateOf(Festive.openedDoors(ctx)) }
    val available = Festive.doors.count { Festive.canOpen(ctx, it.day, today) }
    val toOpen = Festive.doors.count { Festive.canOpen(ctx, it.day, today) && it.day !in opened }
    var starTaps by remember { mutableIntStateOf(0) }
    var lit by remember { mutableStateOf(EasterEggs.isFound(EasterEggs.Egg.STAR)) }
    LaunchedEffect(Unit) { opened = Festive.openedDoors(ctx) }
    Surface(
        onClick = onAdvent,
        shape = RoundedCornerShape(28.dp),
        color = Color.Transparent,
        modifier = modifier,
    ) {
        Box(
            Modifier.background(
                Brush.linearGradient(listOf(XmasColors.Pine, Color(0xFF0F3D24), XmasColors.Cranberry.copy(alpha = 0.92f))),
            ),
        ) {
            SnowOverlay(Modifier.matchParentSize(), Color.White.copy(alpha = 0.35f))
            Row(Modifier.padding(start = 20.dp, top = 16.dp, bottom = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Édition de Noël", style = MaterialTheme.typography.labelLarge, color = XmasColors.Gold)
                    Spacer(Modifier.height(2.dp))
                    Text(Festive.headline(today), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = XmasColors.Snow)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            available == 0 -> "Le calendrier de l'Avent ouvre le 1er décembre."
                            toOpen > 0 -> "🎁 $toOpen case${if (toOpen > 1) "s" else ""} à ouvrir dans ton calendrier de l'Avent"
                            else -> "Toutes les cases du jour sont ouvertes. À demain !"
                        },
                        style = MaterialTheme.typography.bodyMedium, color = XmasColors.Snow.copy(alpha = 0.85f),
                    )
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onAdvent,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = XmasColors.Gold, contentColor = Color(0xFF3B2A05)),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    ) { Text("Calendrier de l'Avent", fontWeight = FontWeight.SemiBold) }
                }
                ChristmasTree(lit, Modifier.size(width = 96.dp, height = 116.dp)) {
                    starTaps++
                    if (starTaps >= 3) {
                        starTaps = 0
                        lit = true
                        EasterEggs.fireGifts()
                        EasterEggs.find(ctx, EasterEggs.Egg.STAR, celebrate = false)
                    }
                }
            }
        }
    }
}

private class Falling(val x: Float, val delay: Float, val speed: Float, val sway: Float, val size: Float, val emoji: String)

/** Gifts, stars and snowflakes falling over the whole screen each time [trigger] changes. */
@Composable
fun GiftRainOverlay(trigger: Long, modifier: Modifier = Modifier) {
    if (trigger == 0L) return
    val progress = remember(trigger) { Animatable(0f) }
    val items = remember(trigger) {
        val emojis = listOf("🎁", "🎁", "⭐", "❄️", "🎄", "🍬", "🔔")
        List(42) { Falling(Random.nextFloat(), Random.nextFloat() * 0.4f, 0.75f + Random.nextFloat() * 0.5f, (Random.nextFloat() - 0.5f) * 0.12f, 22f + Random.nextFloat() * 26f, emojis.random()) }
    }
    LaunchedEffect(trigger) { progress.animateTo(1f, tween(3800, easing = LinearEasing)) }
    if (progress.value >= 1f) return
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER } }
    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        drawIntoCanvas { canvas ->
            items.forEach { it ->
                val t = ((p - it.delay) / (1f - it.delay)).coerceIn(0f, 1f) * it.speed
                if (t <= 0f) return@forEach
                val y = -60f + t * (size.height + 120f)
                val x = (it.x + sin(t * 8f + it.x * 12f) * it.sway) * size.width
                paint.textSize = it.size * density
                paint.alpha = ((if (p > 0.85f) (1f - p) / 0.15f else 1f) * 255).toInt()
                canvas.nativeCanvas.drawText(it.emoji, x, y, paint)
            }
        }
    }
}

/** Santa's sleigh crossing the screen from right to left, each time [trigger] changes. */
@Composable
fun SleighOverlay(trigger: Long, modifier: Modifier = Modifier) {
    if (trigger == 0L) return
    val progress = remember(trigger) { Animatable(0f) }
    LaunchedEffect(trigger) { progress.animateTo(1f, tween(4800, easing = LinearEasing)) }
    if (progress.value >= 1f) return
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        paint.textSize = 34 * density
        val text = "🦌🦌🛷🎅"
        val tw = paint.measureText(text)
        val x = size.width + 20f - p * (size.width + tw + 80f)
        val y = size.height * 0.18f + sin(p * 12f) * 18f * density
        // Sparkle trail
        for (k in 1..14) {
            val tx = x + tw + k * 14f * density
            val ty = y - 10f * density + sin(p * 12f + k * 0.6f) * 10f * density
            drawCircle(XmasColors.Gold.copy(alpha = (1f - k / 15f) * 0.8f), (5f - k * 0.3f).coerceAtLeast(1f) * density / 2, Offset(tx, ty))
        }
        drawIntoCanvas { it.nativeCanvas.drawText(text, x, y, paint) }
    }
}

/** Advent calendar: 24 doors, one per day of December. */
@Composable
fun AdventScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    var opened by remember { mutableStateOf(Festive.openedDoors(ctx)) }
    var showing by remember { mutableStateOf<Festive.Door?>(null) }
    Page(title = "Calendrier de l'Avent", subtitle = Festive.headline(today), onBack = onBack) {
        LazyVerticalGrid(
            GridCells.Fixed(4), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(4) }) {
                Text(
                    "Une case par jour, du 1er au 24 décembre. Les cases déjà passées restent ouvrables jusqu'à l'Épiphanie.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            items(Festive.doors, key = { it.day }) { d ->
                val isOpen = d.day in opened
                val can = Festive.canOpen(ctx, d.day, today)
                val isToday = today.monthValue == 12 && today.dayOfMonth == d.day
                Surface(
                    onClick = {
                        if (!can) return@Surface
                        if (Festive.open(ctx, d.day)) {
                            opened = Festive.openedDoors(ctx)
                            EasterEggs.find(ctx, EasterEggs.Egg.ADVENT, celebrate = false)
                            if (d.day == 24) EasterEggs.fireGifts()
                        }
                        showing = d
                    },
                    shape = RoundedCornerShape(18.dp),
                    color = when {
                        isOpen -> MaterialTheme.colorScheme.surfaceContainerHigh
                        d.day % 3 == 0 -> XmasColors.Cranberry
                        d.day % 3 == 1 -> XmasColors.Pine
                        else -> Color(0xFF8A6A1F)
                    },
                    border = if (isToday && !isOpen) androidx.compose.foundation.BorderStroke(2.dp, XmasColors.Gold) else null,
                    modifier = Modifier.aspectRatio(0.85f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isOpen) Text(d.emoji, fontSize = 30.sp)
                        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${d.day}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
                            if (!can) Icon(Icons.Rounded.Lock, "Pas encore", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
    showing?.let { d ->
        AlertDialog(
            onDismissRequest = { showing = null },
            icon = { Text(d.emoji, fontSize = 40.sp) },
            title = { Text("${d.day} décembre · ${d.title}", textAlign = TextAlign.Center) },
            text = { Text(d.text, style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { showing = null }) { Text("Merci !") } },
        )
    }
}
