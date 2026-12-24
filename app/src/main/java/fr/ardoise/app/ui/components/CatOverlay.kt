package fr.ardoise.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.ardoise.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Easter egg: the house cat slowly rises from the bottom of the screen and stares at you.
 * Tap anywhere (or wait) and he goes back to his nap.
 */
@Composable
fun CatOverlay(trigger: Long) {
    if (trigger == 0L) return
    val rise = remember(trigger) { Animatable(0f) }
    var gone by remember(trigger) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun leave() = scope.launch { rise.animateTo(0f, tween(450)); gone = true }
    LaunchedEffect(trigger) {
        rise.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
        delay(9000)
        leave()
    }
    if (gone) return

    val wiggle by rememberInfiniteTransition(label = "cat").animateFloat(
        -2.5f, 2.5f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "tilt",
    )
    val p = rise.value
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f * p.coerceIn(0f, 1f)))
            .clickable(remember { MutableInteractionSource() }, null) { leave() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.padding(bottom = 36.dp).graphicsLayer {
                translationY = (1f - p) * size.height * 1.3f
                rotationZ = wiggle
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Miaou ! 🐾", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.padding(bottom = 14.dp),
            )
            Image(
                painterResource(R.drawable.egg_cat), "Le chat de la maison",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth(0.82f).aspectRatio(0.75f)
                    .shadow(24.dp, RoundedCornerShape(28.dp))
                    .clip(RoundedCornerShape(28.dp))
                    .border(4.dp, Color.White, RoundedCornerShape(28.dp)),
            )
            Text(
                "Touche l'écran pour le laisser retourner à sa sieste 😴",
                color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp,
                modifier = Modifier.padding(top = 14.dp),
            )
        }
    }
}
