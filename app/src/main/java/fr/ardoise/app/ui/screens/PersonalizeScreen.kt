package fr.ardoise.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.AppIcons
import fr.ardoise.app.data.Palettes
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.theme.AppTypography
import fr.ardoise.app.ui.theme.LocalIsDark
import fr.ardoise.app.ui.theme.schemeFrom

@Composable
fun rememberAppIcon(index: Int, size: Dp = 64.dp): ImageBitmap? {
    val ctx = LocalContext.current
    return remember(index) {
        runCatching {
            val px = (size.value * ctx.resources.displayMetrics.density).toInt()
            ContextCompat.getDrawable(ctx, AppIcons.mipmap(ctx, index))!!.toBitmap(px, px).asImageBitmap()
        }.getOrNull()
    }
}

@Composable
fun PersonalizeScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    var palette by remember { mutableIntStateOf(s.accent.coerceIn(0, Palettes.all.lastIndex)) }
    var icon by remember { mutableIntStateOf(AppIcons.current(ctx)) }
    var previewDark by remember { mutableStateOf<Boolean?>(null) }
    val dark = previewDark ?: LocalIsDark.current
    val changed = palette != s.accent || icon != AppIcons.current(ctx) || s.dynamicColor && palette != s.accent

    Page(title = "Personnalisation", subtitle = "Couleurs et icône de l'application", onBack = nav.pop) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
                item { SectionTitle("Aperçu") }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !dark, onClick = { previewDark = false }, label = { Text("Clair") }, leadingIcon = { Icon(Icons.Rounded.LightMode, null, Modifier.size(18.dp)) })
                        FilterChip(selected = dark, onClick = { previewDark = true }, label = { Text("Sombre") }, leadingIcon = { Icon(Icons.Rounded.DarkMode, null, Modifier.size(18.dp)) })
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MiniApp(palette, dark, Modifier.weight(1f))
                        HomeScreenPreview(icon, palette, Modifier.width(120.dp))
                    }
                }
                item { SectionTitle("Palette · ${Palettes.all[palette].name}") }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        if (s.dynamicColor) {
                            Text(
                                "Les couleurs dynamiques (fond d'écran) sont activées : choisir une palette les désactivera.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                            )
                        }
                        val giftUnlocked by fr.ardoise.app.data.Gift.unlocked.collectAsStateWithLifecycle()
                        FlowGrid(if (giftUnlocked || palette == Palettes.all.lastIndex) Palettes.all.size else Palettes.all.size - 1, columns = 4) { i ->
                            val p = Palettes.all[i]
                            val sel = palette == i
                            val scale by animateFloatAsState(if (sel) 1.08f else 1f, label = "s")
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { palette = i }.padding(vertical = 8.dp),
                            ) {
                                val sch = remember(i, dark) { schemeFrom(Color(p.seed), dark) }
                                Box(
                                    Modifier.size(50.dp).scale(scale).clip(CircleShape)
                                        .background(Brush.sweepGradient(listOf(sch.primary, sch.tertiary, sch.secondaryContainer, sch.primary)))
                                        .then(if (sel) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.size(26.dp).clip(CircleShape).background(sch.primary), contentAlignment = Alignment.Center) {
                                        if (sel) Icon(Icons.Rounded.Check, null, tint = sch.onPrimary, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Text(p.name, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
                            }
                        }
                    }
                }
                item { SectionTitle("Édition de Noël 🎄") }
                item { FestiveSettings(vm, nav) }
                item { SectionTitle("Icône · ${AppIcons.names[icon]}") }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        FlowGrid(AppIcons.names.size, columns = 5) { i ->
                            val sel = icon == i
                            val bmp = rememberAppIcon(i, 52.dp)
                            val border by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, label = "b")
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { icon = i }.padding(vertical = 8.dp),
                            ) {
                                Box(Modifier.size(58.dp).border(3.dp, border, RoundedCornerShape(18.dp)).padding(3.dp)) {
                                    if (bmp != null) Image(bmp, AppIcons.names[i], Modifier.fillMaxSize().clip(RoundedCornerShape(15.dp)))
                                }
                                Text(AppIcons.names[i], style = MaterialTheme.typography.labelSmall, maxLines = 1, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                        Text(
                            "L'icône change aussi sur ta montre Wear OS. Certains lanceurs mettent quelques secondes à l'afficher.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        )
                    }
                }
            }
            // Apply bar
            Surface(
                tonalElevation = 3.dp, shadowElevation = 8.dp, shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (changed) "Modifications non appliquées" else "Thème actuel",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = changed, onClick = { palette = s.accent; icon = AppIcons.current(ctx) }) { Text("Annuler") }
                    Button(enabled = changed, onClick = { vm.applyPersonalization(palette, icon) }) {
                        Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Appliquer")
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowGrid(count: Int, columns: Int, cell: @Composable (Int) -> Unit) {
    Column(Modifier.padding(8.dp)) {
        (0 until count).chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { i -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cell(i) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A tiny rendering of the home screen with the chosen palette. */
@Composable
private fun MiniApp(palette: Int, dark: Boolean, modifier: Modifier) {
    val scheme = remember(palette, dark) { schemeFrom(Color(Palettes.all[palette].seed), dark) }
    MaterialTheme(colorScheme = scheme, typography = AppTypography) {
        Surface(
            color = scheme.background, shape = RoundedCornerShape(22.dp),
            modifier = modifier.border(1.dp, scheme.outlineVariant, RoundedCornerShape(22.dp)),
        ) {
            Column(Modifier.padding(12.dp)) {
                Text("Bonjour 👋", style = MaterialTheme.typography.titleMedium, color = scheme.onBackground)
                Text("Mardi 16 décembre", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Surface(color = scheme.primaryContainer, shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Text("EN COURS · 32 min", style = MaterialTheme.typography.labelSmall, color = scheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                        Text("Histoire-Géo", style = MaterialTheme.typography.titleSmall, color = scheme.onPrimaryContainer)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(progress = { 0.45f }, modifier = Modifier.fillMaxWidth(), color = scheme.primary, trackColor = scheme.primary.copy(alpha = 0.2f))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Moyenne" to "15,4", "Devoirs" to "3").forEach { (l, v) ->
                        Surface(color = scheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                            Column(Modifier.padding(8.dp)) {
                                Text(v, style = MaterialTheme.typography.titleMedium, color = scheme.primary, fontWeight = FontWeight.Bold)
                                Text(l, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {}, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.height(32.dp)) { Text("Bouton", fontSize = 12.sp) }
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = true, onCheckedChange = null, modifier = Modifier.scale(0.7f))
                }
            }
        }
    }
}

@Composable
private fun HomeScreenPreview(icon: Int, palette: Int, modifier: Modifier) {
    val bmp = rememberAppIcon(icon, 56.dp)
    val seed = Color(Palettes.all[palette].seed)
    Box(
        modifier.height(230.dp).clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(seed.copy(alpha = 0.85f), Color(0xFF0F172A)))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("12:30", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(20.dp))
            if (bmp != null) Image(bmp, null, Modifier.size(56.dp).clip(CircleShape))
            Text("Ardoise", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp), textAlign = TextAlign.Center)
        }
    }
}


@Composable
private fun FestiveSettings(vm: AppViewModel, nav: Nav? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var mode by remember { mutableStateOf(fr.ardoise.app.data.Festive.mode(ctx)) }
    val colors by fr.ardoise.app.data.Festive.colors.collectAsStateWithLifecycle()
    val active by fr.ardoise.app.data.Festive.active.collectAsStateWithLifecycle()
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Guirlande, neige, sapin, calendrier de l'Avent et quelques surprises cachées.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            val modes = fr.ardoise.app.data.Festive.Mode.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m, onClick = { mode = m; vm.setFestiveMode(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    ) { Text(m.label, maxLines = 1) }
                }
            }
            Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Couleurs de Noël", style = MaterialTheme.typography.bodyLarge)
                    Text("Vert sapin, rouge canneberge et or, à la place de ta palette", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = colors, enabled = mode != fr.ardoise.app.data.Festive.Mode.OFF, onCheckedChange = { vm.setFestiveColors(it) })
            }
            if (!active && mode == fr.ardoise.app.data.Festive.Mode.AUTO) Text(
                "Les décorations apparaîtront le 1er décembre.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
            val giftUnlocked by fr.ardoise.app.data.Gift.unlocked.collectAsStateWithLifecycle()
            if (giftUnlocked && nav != null) {
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = { nav.push("snowglobe") }, modifier = Modifier.fillMaxWidth()) { Text("🔮  Ma boule à neige") }
            }
        }
    }
}
