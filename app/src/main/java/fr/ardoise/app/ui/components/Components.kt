package fr.ardoise.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.ardoise.app.ui.formatNum
import fr.ardoise.app.ui.theme.NumberStyle
import fr.ardoise.app.ui.theme.LocalGlass
import fr.ardoise.app.ui.theme.LocalIsDark
import fr.ardoise.app.ui.theme.gradeColor
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// ---------- Formatting ----------

val FR: Locale = Locale.FRANCE
private val dayLong = DateTimeFormatter.ofPattern("EEEE d MMMM", FR)
private val dayShort = DateTimeFormatter.ofPattern("EEE d MMM", FR)
private val time = DateTimeFormatter.ofPattern("HH:mm", FR)

fun String.cap() = replaceFirstChar { if (it.isLowerCase()) it.titlecase(FR) else it.toString() }
fun LocalDate.long(): String = format(dayLong).cap()
fun LocalDate.short(): String = format(dayShort).cap()
fun LocalDateTime.hm(): String = format(time)

fun LocalDate.relative(today: LocalDate = LocalDate.now()): String {
    val diff = ChronoUnit.DAYS.between(today, this)
    return when (diff) {
        0L -> "Aujourd'hui"
        1L -> "Demain"
        2L -> "Après-demain"
        -1L -> "Hier"
        else -> long()
    }
}

fun LocalDateTime.ago(now: LocalDateTime = LocalDateTime.now()): String {
    val d = toLocalDate()
    return when {
        d == now.toLocalDate() -> hm()
        d == now.toLocalDate().minusDays(1) -> "Hier"
        ChronoUnit.DAYS.between(d, now.toLocalDate()) < 7 -> d.format(DateTimeFormatter.ofPattern("EEEE", FR)).cap()
        else -> d.format(DateTimeFormatter.ofPattern("d MMM", FR))
    }
}

fun minutesLabel(minutes: Long): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0L -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${"%02d".format(minutes % 60)}"
}

// ---------- Page scaffold ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle != null && scroll.state.collapsedFraction < 0.5f) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.alpha(1f - scroll.state.collapsedFraction * 2),
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retour")
                    }
                },
                actions = actions,
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (onRefresh != null) {
                PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                    content()
                }
            } else content()
        }
    }
}

// ---------- Small building blocks ----------

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalGlass.current
    val shape = RoundedCornerShape(if (glass) 26.dp else 22.dp)
    val border = if (glass) glassBorder() else null
    if (onClick != null) {
        Card(
            onClick = onClick, modifier = modifier, shape = shape,
            colors = CardDefaults.cardColors(containerColor = color),
            border = border,
            content = content,
        )
    } else {
        Card(
            modifier = modifier, shape = shape,
            colors = CardDefaults.cardColors(containerColor = color),
            border = border,
            content = content,
        )
    }
}

/** Specular rim of a glass surface: bright on the top-left edge, fading towards the bottom-right. */
@Composable
fun glassBorder(width: Dp = 1.dp): androidx.compose.foundation.BorderStroke {
    val dark = LocalIsDark.current
    return androidx.compose.foundation.BorderStroke(
        width,
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.35f else 0.95f),
                Color.White.copy(alpha = if (dark) 0.06f else 0.25f),
                Color.White.copy(alpha = if (dark) 0.18f else 0.60f),
            )
        ),
    )
}

/** Glossy highlight laid over coloured hero cards in glass mode. */
fun Modifier.glassSheen(enabled: Boolean): Modifier = if (!enabled) this else this.then(
    Modifier.background(
        androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f), Color.Transparent)
        )
    )
)

@Composable
fun Avatar(initials: String, bitmap: android.graphics.Bitmap?, size: Dp = 44.dp, color: Color = MaterialTheme.colorScheme.primaryContainer) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap.asImageBitmap(), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                initials.ifBlank { "?" },
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.38f).sp,
            )
        }
    }
}

@Composable
fun GradePill(display: String, on20: Double?, outOf: Double? = null, simulated: Boolean = false, big: Boolean = false) {
    val c = gradeColor(on20)
    Surface(
        shape = RoundedCornerShape(if (big) 14.dp else 10.dp),
        color = c.copy(alpha = if (simulated) 0.08f else 0.14f),
        border = if (simulated) androidx.compose.foundation.BorderStroke(1.dp, c.copy(alpha = 0.6f)) else null,
    ) {
        Row(
            Modifier.padding(horizontal = if (big) 12.dp else 9.dp, vertical = if (big) 6.dp else 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                display, color = c, style = NumberStyle,
                fontSize = if (big) 20.sp else 15.sp,
            )
            if (outOf != null && outOf != 20.0) {
                Text(
                    "/${formatNum(outOf)}", color = c.copy(alpha = 0.75f),
                    fontSize = if (big) 12.sp else 10.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 1.dp, bottom = 1.dp),
                )
            }
        }
    }
}

@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(8.dp), color = color.copy(alpha = 0.15f), modifier = modifier) {
        Text(
            text, color = color, style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                subtitle, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun StatusBanner(error: String?, offline: Boolean, updated: Long, onRetry: () -> Unit) {
    when {
        error != null -> Banner(
            icon = Icons.Rounded.ErrorOutline,
            text = error,
            color = MaterialTheme.colorScheme.errorContainer,
            onColor = MaterialTheme.colorScheme.onErrorContainer,
            onRetry = onRetry,
        )
        offline -> {
            val ago = if (updated > 0) {
                val dt = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(updated), java.time.ZoneId.systemDefault())
                " (${dt.toLocalDate().short()} à ${dt.hm()})"
            } else ""
            Banner(
                icon = Icons.Rounded.CloudOff,
                text = "Hors ligne : données enregistrées$ago",
                color = MaterialTheme.colorScheme.secondaryContainer,
                onColor = MaterialTheme.colorScheme.onSecondaryContainer,
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun Banner(icon: ImageVector, text: String, color: Color, onColor: Color, onRetry: () -> Unit) {
    Surface(
        color = color, shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = onColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, color = onColor, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onRetry) { Icon(Icons.Rounded.Refresh, "Réessayer", tint = onColor) }
        }
    }
}

@Composable
fun SkeletonList(count: Int = 4, height: Dp = 76.dp) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val a by transition.animateFloat(
        0.35f, 0.75f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "alpha",
    )
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) {
            Box(
                Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = a))
            )
        }
    }
}

@Composable
fun HtmlText(html: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium) {
    val linkColor = MaterialTheme.colorScheme.primary
    val text = remember(html, linkColor) {
        val cleaned = html
            .replace(Regex("(?is)<style.*?</style>"), "")
            .replace(Regex("(?i)<p>\\s*(&nbsp;)?\\s*</p>"), "")
            .trim()
        runCatching {
            AnnotatedString.fromHtml(
                cleaned,
                linkStyles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
            )
        }.getOrElse { AnnotatedString(cleaned.replace(Regex("<[^>]+>"), "")) }
    }
    Text(
        text.trimmed(), modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis, style = style,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

private fun AnnotatedString.trimmed(): AnnotatedString {
    var start = 0
    var end = length
    while (start < end && text[start].isWhitespace()) start++
    while (end > start && text[end - 1].isWhitespace()) end--
    return subSequence(start, end)
}

@Composable
fun ListRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing?.invoke()
    }
}
