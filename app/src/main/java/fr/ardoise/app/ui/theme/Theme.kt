package fr.ardoise.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import fr.ardoise.app.data.AppSettings
import fr.ardoise.app.data.ThemeMode
import kotlin.math.abs

data class AccentPalette(val name: String, val seed: Color)

val Accents = fr.ardoise.app.data.Palettes.all.map { AccentPalette(it.name, Color(it.seed)) }

private fun hsl(c: Color): FloatArray = FloatArray(3).also { ColorUtils.colorToHSL(c.toArgb(), it) }

private fun tone(h: FloatArray, l: Float, sMul: Float = 1f, hueShift: Float = 0f): Color =
    Color(ColorUtils.HSLToColor(floatArrayOf((h[0] + hueShift + 360f) % 360f, (h[1] * sMul).coerceIn(0f, 1f), l.coerceIn(0f, 1f))))

fun schemeFrom(seed: Color, dark: Boolean): ColorScheme {
    val h = hsl(seed)
    return if (!dark) lightColorScheme(
        primary = tone(h, 0.46f),
        onPrimary = Color.White,
        primaryContainer = tone(h, 0.91f),
        onPrimaryContainer = tone(h, 0.18f),
        inversePrimary = tone(h, 0.80f),
        secondary = tone(h, 0.40f, 0.35f),
        onSecondary = Color.White,
        secondaryContainer = tone(h, 0.91f, 0.45f),
        onSecondaryContainer = tone(h, 0.16f, 0.4f),
        tertiary = tone(h, 0.42f, 0.8f, 55f),
        onTertiary = Color.White,
        tertiaryContainer = tone(h, 0.90f, 0.8f, 55f),
        onTertiaryContainer = tone(h, 0.16f, 0.8f, 55f),
        background = tone(h, 0.982f, 0.35f),
        onBackground = tone(h, 0.11f, 0.15f),
        surface = tone(h, 0.982f, 0.35f),
        onSurface = tone(h, 0.11f, 0.15f),
        surfaceVariant = tone(h, 0.92f, 0.22f),
        onSurfaceVariant = tone(h, 0.36f, 0.12f),
        surfaceTint = tone(h, 0.46f),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = tone(h, 0.968f, 0.35f),
        surfaceContainer = tone(h, 0.955f, 0.35f),
        surfaceContainerHigh = tone(h, 0.94f, 0.3f),
        surfaceContainerHighest = tone(h, 0.925f, 0.3f),
        outline = tone(h, 0.62f, 0.1f),
        outlineVariant = tone(h, 0.86f, 0.15f),
        error = Color(0xFFDC2626),
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF7F1D1D),
    ) else darkColorScheme(
        primary = tone(h, 0.76f),
        onPrimary = tone(h, 0.16f),
        primaryContainer = tone(h, 0.28f, 0.8f),
        onPrimaryContainer = tone(h, 0.90f),
        inversePrimary = tone(h, 0.46f),
        secondary = tone(h, 0.78f, 0.35f),
        onSecondary = tone(h, 0.16f, 0.3f),
        secondaryContainer = tone(h, 0.26f, 0.3f),
        onSecondaryContainer = tone(h, 0.90f, 0.4f),
        tertiary = tone(h, 0.76f, 0.7f, 55f),
        onTertiary = tone(h, 0.16f, 0.7f, 55f),
        tertiaryContainer = tone(h, 0.27f, 0.6f, 55f),
        onTertiaryContainer = tone(h, 0.90f, 0.7f, 55f),
        background = tone(h, 0.065f, 0.25f),
        onBackground = tone(h, 0.92f, 0.15f),
        surface = tone(h, 0.065f, 0.25f),
        onSurface = tone(h, 0.92f, 0.15f),
        surfaceVariant = tone(h, 0.22f, 0.15f),
        onSurfaceVariant = tone(h, 0.76f, 0.12f),
        surfaceTint = tone(h, 0.76f),
        surfaceContainerLowest = tone(h, 0.045f, 0.25f),
        surfaceContainerLow = tone(h, 0.09f, 0.22f),
        surfaceContainer = tone(h, 0.11f, 0.22f),
        surfaceContainerHigh = tone(h, 0.14f, 0.2f),
        surfaceContainerHighest = tone(h, 0.17f, 0.2f),
        outline = tone(h, 0.50f, 0.1f),
        outlineVariant = tone(h, 0.25f, 0.12f),
        error = Color(0xFFF87171),
        errorContainer = Color(0xFF5C1A1A),
        onErrorContainer = Color(0xFFFEE2E2),
    )
}

/** Christmas palette: pine green, with cranberry and gold accents. */
fun festiveScheme(dark: Boolean): ColorScheme {
    val base = schemeFrom(Color(0xFF1B6B43), dark)
    return if (!dark) base.copy(
        primary = Color(0xFF1B6B43), surfaceTint = Color(0xFF1B6B43),
        secondary = Color(0xFF8A6A1F), onSecondary = Color.White,
        secondaryContainer = Color(0xFFF8E7B9), onSecondaryContainer = Color(0xFF3B2A05),
        tertiary = Color(0xFFB91C3C), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFDE2E7), onTertiaryContainer = Color(0xFF5C0A1C),
    ) else base.copy(
        secondary = Color(0xFFE7C873), onSecondary = Color(0xFF3B2A05),
        secondaryContainer = Color(0xFF5A4414), onSecondaryContainer = Color(0xFFF8E7B9),
        tertiary = Color(0xFFF59AAE), onTertiary = Color(0xFF5C0A1C),
        tertiaryContainer = Color(0xFF7A1530), onTertiaryContainer = Color(0xFFFDE2E7),
    )
}

/** Semantic colours for grades, adapted to the current brightness. */
@Immutable
data class GradeColors(val excellent: Color, val good: Color, val average: Color, val low: Color)

val LocalGradeColors = staticCompositionLocalOf {
    GradeColors(Color(0xFF16A34A), Color(0xFF0EA5E9), Color(0xFFF59E0B), Color(0xFFEF4444))
}
val LocalIsDark = staticCompositionLocalOf { false }

/** True when the "Liquid Glass" style is enabled (translucent surfaces over a fluid backdrop). */
val LocalGlass = staticCompositionLocalOf { false }

/** Turns the opaque surfaces into translucent "glass" layers; the backdrop shows through. */
fun glassify(s: ColorScheme, dark: Boolean): ColorScheme = if (dark) s.copy(
    background = Color.Transparent,
    surfaceContainerLowest = Color.White.copy(alpha = 0.07f),
    surfaceContainerLow = s.surfaceContainerLow.copy(alpha = 0.86f),
    surfaceContainer = Color.White.copy(alpha = 0.09f),
    surfaceContainerHigh = s.surfaceContainerHigh.copy(alpha = 0.96f),
    surfaceContainerHighest = Color.White.copy(alpha = 0.13f),
    surfaceVariant = Color.White.copy(alpha = 0.10f),
    outlineVariant = Color.White.copy(alpha = 0.14f),
) else s.copy(
    background = Color.Transparent,
    surfaceContainerLowest = Color.White.copy(alpha = 0.55f),
    surfaceContainerLow = s.surfaceContainerLow.copy(alpha = 0.90f),
    surfaceContainer = Color.White.copy(alpha = 0.50f),
    surfaceContainerHigh = s.surfaceContainerHigh.copy(alpha = 0.97f),
    surfaceContainerHighest = Color.White.copy(alpha = 0.62f),
    surfaceVariant = Color.White.copy(alpha = 0.45f),
    outlineVariant = Color.White.copy(alpha = 0.70f),
)

/** Soft, slowly moving colour blobs drawn behind the whole app in glass mode. */
@Composable
fun GlassBackdrop(base: ColorScheme, dark: Boolean, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "glass")
    val phase by t.animateFloat(
        0f, (2 * Math.PI).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(28_000, easing = androidx.compose.animation.core.LinearEasing),
        ),
        label = "phase",
    )
    val bg = if (dark) Color(ColorUtils.blendARGB(base.background.toArgb(), 0xFF000000.toInt(), 0.35f)) else base.background
    val strength = if (dark) 0.55f else 0.65f
    val blobs = listOf(base.primary, base.tertiary, base.secondary, base.primary)
    androidx.compose.foundation.Canvas(modifier) {
        drawRect(bg)
        val w = size.width
        val h = size.height
        val centers = listOf(
            androidx.compose.ui.geometry.Offset(w * (0.15f + 0.10f * kotlin.math.sin(phase)), h * (0.12f + 0.05f * kotlin.math.cos(phase))),
            androidx.compose.ui.geometry.Offset(w * (0.90f + 0.08f * kotlin.math.cos(phase * 1.3f)), h * (0.35f + 0.08f * kotlin.math.sin(phase))),
            androidx.compose.ui.geometry.Offset(w * (0.20f + 0.12f * kotlin.math.cos(phase * 0.7f)), h * (0.72f + 0.06f * kotlin.math.sin(phase * 1.1f))),
            androidx.compose.ui.geometry.Offset(w * (0.80f + 0.10f * kotlin.math.sin(phase * 0.9f)), h * (0.95f + 0.04f * kotlin.math.cos(phase))),
        )
        val radii = listOf(0.75f, 0.65f, 0.70f, 0.60f)
        centers.forEachIndexed { i, c ->
            val r = w * radii[i]
            drawCircle(
                androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(blobs[i].copy(alpha = strength), blobs[i].copy(alpha = 0f)), center = c, radius = r,
                ),
                radius = r, center = c,
            )
        }
        // Light veil so text stays readable.
        drawRect(if (dark) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.30f))
    }
}

val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun ArdoiseTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { fr.ardoise.app.data.Festive.refresh(ctx) }
    val festive by fr.ardoise.app.data.Festive.active.collectAsState()
    val festiveColors by fr.ardoise.app.data.Festive.colors.collectAsState()
    val scheme = if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (festive && festiveColors) festiveScheme(dark)
    else schemeFrom(Accents[settings.accent.coerceIn(0, Accents.lastIndex)].seed, dark)

    val gradeColors = if (dark) GradeColors(Color(0xFF4ADE80), Color(0xFF38BDF8), Color(0xFFFBBF24), Color(0xFFF87171))
    else GradeColors(Color(0xFF16A34A), Color(0xFF0284C7), Color(0xFFD97706), Color(0xFFDC2626))

    val glass = settings.liquidGlass
    androidx.compose.runtime.CompositionLocalProvider(
        LocalGradeColors provides gradeColors,
        LocalIsDark provides dark,
        LocalGlass provides glass,
    ) {
        if (glass) {
            androidx.compose.foundation.layout.Box {
                GlassBackdrop(scheme, dark, androidx.compose.ui.Modifier.matchParentSize())
                MaterialTheme(colorScheme = glassify(scheme, dark), typography = AppTypography, content = content)
            }
        } else {
            MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
        }
    }
}

/** Stable, pleasant colour for a subject (uses EcoleDirecte's colour when available). */
private val SubjectPalette = listOf(
    0xFF6366F1, 0xFF0EA5E9, 0xFF10B981, 0xFFF59E0B, 0xFFEF4444, 0xFFEC4899,
    0xFF8B5CF6, 0xFF14B8A6, 0xFFF97316, 0xFF84CC16, 0xFF06B6D4, 0xFFA855F7,
).map { Color(it) }

fun subjectColor(key: String, edColor: String = ""): Color {
    if (edColor.length == 7 && edColor.startsWith("#")) {
        runCatching { return Color(android.graphics.Color.parseColor(edColor)) }
    }
    if (key.isBlank()) return SubjectPalette[0]
    return SubjectPalette[abs(key.uppercase().hashCode()) % SubjectPalette.size]
}

@Composable
fun gradeColor(on20: Double?): Color {
    val c = LocalGradeColors.current
    return when {
        on20 == null -> MaterialTheme.colorScheme.onSurfaceVariant
        on20 >= 16 -> c.excellent
        on20 >= 12 -> c.good
        on20 >= 10 -> c.average
        else -> c.low
    }
}

val NumberStyle = TextStyle(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
