package fr.ardoise.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// =====================================================================================
//  Welcome tour: shown once after the first login, and from Mon compte › Présentation.
// =====================================================================================

private class TourPage(
    val colors: List<Color>,
    val kicker: String,
    val title: String,
    val text: String,
    val art: @Composable (enter: State<Float>) -> Unit,
)

@Composable
fun WelcomeScreen(name: String, onDone: () -> Unit) {
    val pages = remember(name) { tourPages(name) }
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }

    // Background colours follow the swipe, blending from one page to the next.
    val pos = pager.currentPage + pager.currentPageOffsetFraction
    val i0 = pos.toInt().coerceIn(0, pages.lastIndex)
    val i1 = (i0 + 1).coerceAtMost(pages.lastIndex)
    val f = (pos - i0).coerceIn(0f, 1f)
    val colors = List(3) { k -> lerp(pages[i0].colors[k], pages[i1].colors[k], f) }

    Box(Modifier.fillMaxSize().background(Color(0xFF080A12))) {
        TourBackground(colors, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ARDOISE", color = Color.White, fontWeight = FontWeight.Black, letterSpacing = 3.sp, fontSize = 13.sp,
                    modifier = Modifier.padding(start = 12.dp).weight(1f))
                if (pager.currentPage < pages.lastIndex) TextButton(onClick = onDone) { Text("Passer", color = Color.White.copy(alpha = 0.85f)) }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
                TourPageView(pages[index], pager, index)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pages.indices.forEach { i ->
                        val sel = 1f - abs(pos - i).coerceIn(0f, 1f)
                        Box(Modifier.height(8.dp).width((8 + 18 * sel).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f + 0.65f * sel)))
                    }
                }
                val last = pager.currentPage == pages.lastIndex
                Button(
                    onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    shape = CircleShape, modifier = Modifier.height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF111827)),
                    contentPadding = PaddingValues(horizontal = 26.dp),
                ) {
                    AnimatedContent(last, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "cta") { l ->
                        Text(if (l) "C'est parti 🚀" else "Suivant", fontWeight = FontWeight.Black, fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TourPageView(page: TourPage, pager: PagerState, index: Int) {
    // Each page plays its entrance animation when it becomes the current one.
    val enter = remember { Animatable(0f) }
    val active = pager.settledPage == index
    LaunchedEffect(active) {
        if (active) enter.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) else if (abs(pager.settledPage - index) > 1) enter.snapTo(0f)
    }
    val offset = (pager.currentPage - index) + pager.currentPageOffsetFraction
    Column(
        Modifier.fillMaxSize().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.fillMaxWidth().weight(1f).graphicsLayer { translationX = offset * size.width * 0.45f; alpha = 1f - abs(offset).coerceIn(0f, 1f) * 0.6f },
            contentAlignment = Alignment.Center,
        ) {
            // Small screens: shrink the illustration as a whole instead of squashing it.
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val k = (maxHeight / 340.dp).coerceIn(0.5f, 1f)
                Box(Modifier.wrapContentSize(unbounded = true).graphicsLayer { scaleX = k; scaleY = k }, contentAlignment = Alignment.Center) {
                    page.art(enter.asState())
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).graphicsLayer {
                val p = enter.value; alpha = p * (1f - abs(offset).coerceIn(0f, 1f)); translationY = (1 - p) * 60f
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(page.kicker.uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 6.dp))
            Spacer(Modifier.height(14.dp))
            Text(page.title, color = Color.White, fontSize = 32.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(page.text, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun TourBackground(colors: List<Color>, modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "bg").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "t")
    Canvas(modifier) {
        val w = size.width; val h = size.height
        fun blob(c: Color, x: Float, y: Float, r: Float) =
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.8f), c.copy(alpha = 0.2f), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
        blob(colors[0], w * (0.2f + 0.15f * cos(t)), h * (0.2f + 0.08f * sin(2 * t)), w * 0.9f)
        blob(colors[1], w * (0.85f + 0.1f * sin(t)), h * (0.5f + 0.12f * cos(t)), w * 0.8f)
        blob(colors[2], w * (0.4f + 0.2f * sin(2 * t)), h * (0.95f + 0.05f * cos(t)), w * 0.8f)
        drawRect(Color.Black.copy(alpha = 0.15f))
    }
}

// ---------- Illustrations ----------

private fun Modifier.pop(s: State<Float>, delay: Float = 0f) = graphicsLayer {
    val p = ((s.value - delay) / (1f - delay)).coerceIn(0f, 1f)
    val e = 1f - (1f - p) * (1f - p) * (1f - p)
    alpha = p; scaleX = 0.6f + 0.4f * e; scaleY = 0.6f + 0.4f * e
}

@Composable
private fun floatY(period: Int = 2400, amp: Float = 10f): State<Float> =
    rememberInfiniteTransition(label = "float").animateFloat(-amp, amp, infiniteRepeatable(tween(period, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")

@Composable
private fun MiniCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.95f)).padding(horizontal = 16.dp, vertical = 12.dp),
        content = content,
    )
}

@Composable
private fun WelcomeArt(enter: State<Float>) {
    val spin by rememberInfiniteTransition(label = "orbit").animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "a")
    val y by floatY()
    Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
        listOf("✏️", "📐", "📝", "⭐", "🎒", "💡").forEachIndexed { i, e ->
            val a = Math.toRadians((spin + i * 60).toDouble())
            Text(e, fontSize = 30.sp, modifier = Modifier.pop(enter, 0.2f + i * 0.08f).graphicsLayer {
                translationX = (cos(a) * 115.dp.toPx()).toFloat(); translationY = (sin(a) * 115.dp.toPx()).toFloat()
            })
        }
        Box(
            Modifier.size(132.dp).pop(enter).graphicsLayer { translationY = y }.clip(RoundedCornerShape(36.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF1F2937), Color(0xFF111827))))
                .border(3.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(36.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("A", color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Black) }
    }
}

@Composable
private fun GradesArt(enter: State<Float>) {
    val y by floatY()
    val ring = remember { Animatable(0f) }
    LaunchedEffect(enter.value >= 1f) { if (enter.value >= 1f) ring.animateTo(0.79f, tween(1400, easing = FastOutSlowInEasing)) }
    Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(150.dp).pop(enter), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val st = 16.dp.toPx()
                drawCircle(Color.White.copy(alpha = 0.18f), size.minDimension / 2 - st / 2, style = Stroke(st))
                drawArc(Color.White, -90f, 360f * ring.value, false, style = Stroke(st, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                    topLeft = Offset(st / 2, st / 2), size = androidx.compose.ui.geometry.Size(size.width - st, size.height - st))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(String.format(java.util.Locale.FRANCE, "%.1f", 20 * ring.value), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black)
                Text("moyenne", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
            }
        }
        listOf(Triple("Maths", "17", -100f to -95f), Triple("Anglais", "15,5", 95f to -60f), Triple("SVT", "18", -80f to 100f)).forEachIndexed { i, (s, g, xy) ->
            MiniCard(Modifier.pop(enter, 0.25f + i * 0.15f).graphicsLayer {
                translationX = xy.first.dp.toPx(); translationY = xy.second.dp.toPx() + y * (if (i % 2 == 0) 1 else -1); rotationZ = if (i % 2 == 0) -6f else 5f
            }) {
                Text(s, color = Color(0xFF6B7280), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("$g/20", color = Color(0xFF111827), fontSize = 22.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun AgendaArt(enter: State<Float>) {
    val lessons = listOf(Triple("8 h", "Français", Color(0xFFE5484D)), Triple("9 h", "Mathématiques", Color(0xFF4F46E5)), Triple("11 h", "Anglais", Color(0xFFDB2777)), Triple("14 h", "SVT", Color(0xFF10B981)))
    val y by floatY(2800, 6f)
    Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.width(230.dp).graphicsLayer { translationY = y }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            lessons.forEachIndexed { i, (h, s, c) ->
                Row(
                    Modifier.fillMaxWidth().graphicsLayer {
                        val p = ((enter.value - i * 0.12f) / 0.64f).coerceIn(0f, 1f)
                        alpha = p; translationX = (1 - p) * 300f * (if (i % 2 == 0) -1 else 1)
                    }.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.95f)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = 6.dp, height = 30.dp).clip(CircleShape).background(c))
                    Spacer(Modifier.width(10.dp))
                    Text(h, color = Color(0xFF6B7280), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(38.dp))
                    Text(s, color = Color(0xFF111827), fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (i == 1) Text("📝", fontSize = 16.sp)
                }
            }
        }
        Text("✅ Devoir fait !", color = Color(0xFF14532D), fontWeight = FontWeight.Black, fontSize = 14.sp,
            modifier = Modifier.pop(enter, 0.75f).graphicsLayer { translationX = 70.dp.toPx(); translationY = (-130).dp.toPx(); rotationZ = 6f }
                .clip(CircleShape).background(Color(0xFFBBF7D0)).padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

@Composable
private fun StudyArt(enter: State<Float>) {
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(enter.value >= 1f) { if (enter.value >= 1f) for (i in 1..3) { delay(550); shown = i } }
    val y by floatY()
    Column(Modifier.width(290.dp).graphicsLayer { translationY = y }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val bubbles = listOf(
            true to "Tu m'aides à réviser les fractions ? 🙏",
            false to "Bien sûr ! On commence par un petit exercice 👇",
            true to "Go, je suis prêt·e ! 💪",
        )
        bubbles.forEachIndexed { i, (me, text) ->
            val visible = i == 0 && enter.value > 0.3f || shown >= i
            val a by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.6f), label = "b$i")
            Box(Modifier.fillMaxWidth(), contentAlignment = if (me) Alignment.CenterEnd else Alignment.CenterStart) {
                Text(text, color = if (me) Color.White else Color(0xFF111827), fontSize = 14.sp,
                    modifier = Modifier.graphicsLayer { alpha = a; scaleX = 0.7f + 0.3f * a; scaleY = 0.7f + 0.3f * a; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (me) 1f else 0f, 1f) }
                        .widthIn(max = 220.dp)
                        .clip(RoundedCornerShape(18.dp, 18.dp, if (me) 4.dp else 18.dp, if (me) 18.dp else 4.dp))
                        .background(if (me) Color(0xFF6366F1) else Color.White).padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.align(Alignment.CenterHorizontally).pop(enter, 0.5f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("⏱️ 25:00", "🎮 Jeux", "🎧 Wrapped").forEach {
                Text(it, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false,
                    modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 7.dp))
            }
        }
    }
}

@Composable
private fun DocumentsArt(enter: State<Float>) {
    val y by floatY(2600, 8f)
    Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
        listOf("Bulletin T3" to 14f, "Bulletin T2" to 0f, "Bulletin T1" to -14f).forEachIndexed { i, (label, angle) ->
            Column(
                Modifier.size(width = 150.dp, height = 196.dp).graphicsLayer {
                    val p = ((enter.value - i * 0.1f) / 0.8f).coerceIn(0f, 1f)
                    alpha = p; rotationZ = angle * p; translationX = angle * 4.5f * p; translationY = y + (1 - p) * 200f
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                }.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(14.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF6366F1)))
                Spacer(Modifier.height(8.dp))
                Text(label, color = Color(0xFF111827), fontSize = 13.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(8.dp))
                repeat(6) { k ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Color(0xFFE5E7EB)))
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.width((14 + (k * 7) % 12).dp).height(6.dp).clip(CircleShape).background(Color(0xFFC7D2FE)))
                    }
                }
            }
        }
        Text("🗄️", fontSize = 54.sp, modifier = Modifier.pop(enter, 0.7f).graphicsLayer { translationX = 105.dp.toPx(); translationY = 95.dp.toPx() })
    }
}

@Composable
private fun SocialArt(enter: State<Float>) {
    val spin by rememberInfiniteTransition(label = "pal").animateFloat(0f, 360f, infiniteRepeatable(tween(20000, easing = LinearEasing)), label = "s")
    val y by floatY()
    Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
        val palette = listOf(0xFF4F46E5, 0xFFDB2777, 0xFF10B981, 0xFFF59E0B, 0xFF0EA5E9, 0xFFA21CAF, 0xFFE5484D, 0xFF14B8A6)
        palette.forEachIndexed { i, c ->
            val a = Math.toRadians((spin + i * 45).toDouble())
            Box(Modifier.size(26.dp).pop(enter, 0.3f + i * 0.05f).graphicsLayer {
                translationX = (cos(a) * 128.dp.toPx()).toFloat(); translationY = (sin(a) * 128.dp.toPx()).toFloat()
            }.clip(CircleShape).background(Color(c)).border(2.dp, Color.White, CircleShape))
        }
        Row(Modifier.graphicsLayer { translationY = y }, horizontalArrangement = Arrangement.spacedBy((-14).dp)) {
            listOf("🐱" to Color(0xFFFDE68A), "🦊" to Color(0xFFBFDBFE), "🐼" to Color(0xFFFBCFE8)).forEachIndexed { i, (e, bg) ->
                Box(Modifier.size(78.dp).pop(enter, i * 0.12f).clip(CircleShape).background(bg).border(3.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    Text(e, fontSize = 38.sp)
                }
            }
        }
        Text("K7P2-9QXM", color = Color(0xFF111827), fontWeight = FontWeight.Black, letterSpacing = 2.sp, fontSize = 15.sp,
            modifier = Modifier.pop(enter, 0.6f).graphicsLayer { translationY = 70.dp.toPx() }.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 8.dp))
        Text("🥚", fontSize = 34.sp, modifier = Modifier.pop(enter, 0.8f).graphicsLayer { translationX = 92.dp.toPx(); translationY = (-88).dp.toPx(); rotationZ = 18f })
    }
}

@Composable
private fun FinalArt(enter: State<Float>) {
    val y by floatY(1600, 14f)
    val sparks by rememberInfiniteTransition(label = "sp").animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "k")
    Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            for (i in 0 until 14) {
                val a = (i / 14f) * 2 * PI.toFloat()
                val d = size.minDimension * (0.2f + 0.3f * ((sparks + i * 0.07f) % 1f))
                drawCircle(listOf(Color(0xFFFDE047), Color.White, Color(0xFFF9A8D4))[i % 3].copy(alpha = 1f - ((sparks + i * 0.07f) % 1f)),
                    5.dp.toPx(), Offset(center.x + cos(a) * d, center.y + sin(a) * d))
            }
        }
        Text("🚀", fontSize = 110.sp, modifier = Modifier.pop(enter).graphicsLayer { translationY = y; rotationZ = -12f })
    }
}

private fun tourPages(name: String) = listOf(
    TourPage(listOf(Color(0xFF4F46E5), Color(0xFFEC4899), Color(0xFF0EA5E9)), "Bienvenue",
        if (name.isNotBlank()) "Salut $name ! 👋" else "Bienvenue ! 👋",
        "Ardoise, c'est ton École Directe en plus beau, plus rapide et plus fun. Petit tour en 30 secondes ?") { WelcomeArt(it) },
    TourPage(listOf(Color(0xFF0EA5E9), Color(0xFF6366F1), Color(0xFF22D3EE)), "Notes",
        "Tes notes, en un coup d'œil",
        "Moyennes calculées, évolution, simulateur de notes et notification dès qu'une nouvelle note tombe.") { GradesArt(it) },
    TourPage(listOf(Color(0xFF10B981), Color(0xFF2563EB), Color(0xFF84CC16)), "Agenda et devoirs",
        "Ta semaine, bien rangée",
        "Emploi du temps, cours en direct, devoirs à cocher et tes propres tâches. Même sur ta montre.") { AgendaArt(it) },
    TourPage(listOf(Color(0xFF8B5CF6), Color(0xFFF43F5E), Color(0xFF6366F1)), "Réviser",
        "Un coup de main pour réviser",
        "Un assistant IA (avec ton accord), un mode révision chronométré, des jeux et ton Wrapped de l'année.") { StudyArt(it) },
    TourPage(listOf(Color(0xFFF59E0B), Color(0xFF6366F1), Color(0xFFEF4444)), "Bulletins",
        "Tous tes documents, archivés",
        "Bulletins et documents classés par année, avec les archives des années passées, même hors ligne.") { DocumentsArt(it) },
    TourPage(listOf(Color(0xFFDB2777), Color(0xFF0891B2), Color(0xFFA21CAF)), "Amis et style",
        "À ta façon",
        "Ajoute tes potes avec leur code, choisis tes couleurs et ton icône… et cherche les easter eggs cachés. 🥚") { SocialArt(it) },
    TourPage(listOf(Color(0xFF6366F1), Color(0xFFEC4899), Color(0xFF14B8A6)), "Prêt ?",
        "C'est parti !",
        "Ardoise est indépendante d'École Directe et respecte ta vie privée. Tu peux revoir cette présentation dans Mon compte.") { FinalArt(it) },
)
