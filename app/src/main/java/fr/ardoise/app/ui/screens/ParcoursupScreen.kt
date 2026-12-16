package fr.ardoise.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Parcoursup
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.formatNum
import fr.ardoise.app.ui.theme.LocalGradeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Formations already loaded, so the detail page opens instantly. */
internal val formationCache = mutableMapOf<String, Parcoursup.Formation>()

@Composable
fun levelColor(l: Parcoursup.Level): Color {
    val g = LocalGradeColors.current
    return when (l) {
        Parcoursup.Level.SAFE -> g.excellent
        Parcoursup.Level.REALISTIC -> g.good
        Parcoursup.Level.AMBITIOUS -> g.average
        Parcoursup.Level.VERY_AMBITIOUS -> g.low
        Parcoursup.Level.UNKNOWN -> MaterialTheme.colorScheme.outline
    }
}

private enum class PsupTab(val label: String) { SEARCH("Rechercher"), WISHES("Mes vœux"), PROFILE("Mon dossier"), JOBS("Métiers") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParcoursupScreen(vm: AppViewModel, nav: Nav) {
    var tab by remember { mutableStateOf(PsupTab.SEARCH) }
    LaunchedEffect(Unit) { vm.reloadPsup(); vm.loadGrades() }
    Page(title = "Parcoursup", subtitle = "Statistiques officielles et analyse de ton dossier", onBack = nav.pop) {
        Column(Modifier.fillMaxSize()) {
            PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 16.dp, containerColor = Color.Transparent) {
                PsupTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) }) }
            }
            when (tab) {
                PsupTab.SEARCH -> SearchTab(vm, nav)
                PsupTab.WISHES -> WishesTab(vm, nav)
                PsupTab.PROFILE -> ProfileTab(vm)
                PsupTab.JOBS -> JobsTab()
            }
        }
    }
}

// ---------------- Search ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTab(vm: AppViewModel, nav: Nav) {
    var filters by rememberSaveableFilters()
    var results by remember { mutableStateOf<List<Parcoursup.Formation>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var facets by remember { mutableStateOf<Parcoursup.Facets?>(null) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val favs by vm.psupFavorites.collectAsStateWithLifecycle()
    val avg = remember { vm.currentAverage() }
    val profile = remember { vm.psupProfile() }

    LaunchedEffect(filters) {
        delay(350)
        loading = true; error = null
        try {
            val (t, list) = Parcoursup.search(filters)
            total = t; results = list
            list.forEach { formationCache[it.code] = it }
            facets = runCatching { Parcoursup.facets(filters) }.getOrNull() ?: facets
            listState.scrollToItem(0)
        } catch (e: Exception) { error = e.message ?: "Erreur réseau" }
        loading = false
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            OutlinedTextField(
                value = filters.query, onValueChange = { filters = filters.copy(query = it) },
                placeholder = { Text("Formation, école, ville… ex. « BUT informatique Lyon »") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (filters.query.isNotEmpty()) IconButton(onClick = { filters = filters.copy(query = "") }) { Icon(Icons.Rounded.Close, "Effacer") } },
                singleLine = true, shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = filters.filiere != null, onClick = { sheet = "fili" }, label = { Text(filters.filiere ?: "Filière") }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) }) }
                item { FilterChip(selected = filters.academy != null, onClick = { sheet = "aca" }, label = { Text(filters.academy ?: "Académie") }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) }) }
                item { FilterChip(selected = filters.diploma != null, onClick = { sheet = "dip" }, label = { Text(filters.diploma?.take(28) ?: "Type de diplôme") }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) }) }
                item { FilterChip(selected = filters.selective == false, onClick = { filters = filters.copy(selective = if (filters.selective == false) null else false) }, label = { Text("Non sélective") }) }
                item { FilterChip(selected = filters.selective == true, onClick = { filters = filters.copy(selective = if (filters.selective == true) null else true) }, label = { Text("Sélective") }) }
                item { FilterChip(selected = filters.publicOnly, onClick = { filters = filters.copy(publicOnly = !filters.publicOnly) }, label = { Text("Public") }) }
                item { FilterChip(selected = filters.minAccess != null, onClick = { filters = filters.copy(minAccess = if (filters.minAccess == null) 50 else null) }, label = { Text("Accès ≥ 50 %") }) }
                if (filters != Parcoursup.Filters()) item { AssistChip(onClick = { filters = Parcoursup.Filters() }, label = { Text("Réinitialiser") }, leadingIcon = { Icon(Icons.Rounded.RestartAlt, null) }) }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (loading) "Recherche…" else "$total formation${if (total > 1) "s" else ""} · session ${Parcoursup.SESSION}",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }
        error?.let { e -> item { StatusBanner(e, false, 0) { filters = filters.copy() } } }
        items(results, key = { it.code }) { f ->
            FormationCard(f, Parcoursup.estimate(f, avg, profile), favs.any { it.code == f.code }, onFav = { vm.toggleFavorite(f) }) { nav.push("psup:${f.code}") }
        }
        if (results.size < total && !loading) item {
            TextButton(
                onClick = {
                    scope.launch {
                        loading = true
                        runCatching { Parcoursup.search(filters, offset = results.size) }.onSuccess { (_, more) ->
                            more.forEach { formationCache[it.code] = it }; results = results + more
                        }.onFailure { error = it.message }
                        loading = false
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text("Afficher plus de formations") }
        }
        item { SourceNote() }
    }

    sheet?.let { which ->
        val options = when (which) { "fili" -> facets?.filieres; "aca" -> facets?.academies; else -> facets?.diplomas }.orEmpty()
        ModalBottomSheet(onDismissRequest = { sheet = null }) {
            Text(
                when (which) { "fili" -> "Filière"; "aca" -> "Académie"; else -> "Type de diplôme" },
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                item {
                    ListItem(headlineContent = { Text("Toutes") }, modifier = Modifier.clickable {
                        filters = when (which) { "fili" -> filters.copy(filiere = null); "aca" -> filters.copy(academy = null); else -> filters.copy(diploma = null) }
                        sheet = null
                    })
                }
                items(options) { (v, n) ->
                    ListItem(
                        headlineContent = { Text(v) }, trailingContent = { Text("$n", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.clickable {
                            filters = when (which) { "fili" -> filters.copy(filiere = v); "aca" -> filters.copy(academy = v); else -> filters.copy(diploma = v) }
                            sheet = null
                        },
                    )
                }
                if (options.isEmpty()) item { Text("Chargement…", modifier = Modifier.padding(24.dp)) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun rememberSaveableFilters(): MutableState<Parcoursup.Filters> = remember { searchFilters }
private val searchFilters = mutableStateOf(Parcoursup.Filters())

@Composable
fun FormationCard(f: Parcoursup.Formation, est: Parcoursup.Estimate, fav: Boolean, onFav: () -> Unit, onClick: () -> Unit) {
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
        Row(Modifier.clickable(onClick = onClick).padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 6.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tag(f.filiere, MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text("${est.level.emoji} ${est.level.label}", style = MaterialTheme.typography.labelMedium, color = levelColor(est.level))
                }
                Spacer(Modifier.height(6.dp))
                Text(f.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${f.school} · ${f.city}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Stat("${f.accessRate ?: "—"} %", "accès")
                    Stat("${f.capacity ?: "—"}", "places")
                    Stat(f.wishes?.let { if (it >= 1000) "${it / 1000},${(it % 1000) / 100} k" else "$it" } ?: "—", "vœux")
                }
            }
            IconButton(onClick = onFav) {
                Icon(if (fav) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (fav) "Retirer de mes vœux" else "Ajouter à mes vœux", tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SourceNote() {
    Text(
        "${Parcoursup.SOURCE}. Les niveaux (sécurisé, réaliste…) sont des estimations indicatives calculées à partir de statistiques globales : ce ne sont pas des probabilités d'admission.",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
    )
}

// ---------------- Wishes ----------------

@Composable
private fun WishesTab(vm: AppViewModel, nav: Nav) {
    val favs by vm.psupFavorites.collectAsStateWithLifecycle()
    val runs by vm.psupRuns.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val avg = remember { vm.currentAverage() }
    val profile = remember { vm.psupProfile() }
    val estimates = remember(favs) { favs.associate { it.code to Parcoursup.estimate(it, avg, profile) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (favs.isEmpty()) item {
            EmptyState(Icons.Rounded.BookmarkBorder, "Aucun vœu enregistré", "Ajoute des formations avec le signet depuis la recherche pour construire ta liste.")
        } else {
            item {
                AppCard(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Équilibre de ta liste", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        val counts = Parcoursup.Level.entries.associateWith { l -> estimates.values.count { it.level == l } }
                        Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                            Parcoursup.Level.entries.forEach { l ->
                                val c = counts[l] ?: 0
                                if (c > 0) Box(Modifier.weight(c.toFloat()).fillMaxHeight().background(levelColor(l)))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Parcoursup.Level.entries.filter { (counts[it] ?: 0) > 0 }.forEach { l ->
                            Text("${l.emoji} ${counts[l]} ${l.label.lowercase()}", style = MaterialTheme.typography.bodyMedium)
                        }
                        val safe = (counts[Parcoursup.Level.SAFE] ?: 0) + (counts[Parcoursup.Level.REALISTIC] ?: 0)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            when {
                                safe == 0 -> "⚠️ Ajoute au moins 2 ou 3 vœux sécurisés ou réalistes pour être sûr d'avoir une proposition."
                                (counts[Parcoursup.Level.SAFE] ?: 0) == 0 -> "Pense à ajouter au moins un vœu sécurisé."
                                favs.size < 5 -> "Tu peux formuler jusqu'à 10 vœux (et des sous-vœux) : n'hésite pas à élargir."
                                else -> "Ta liste semble équilibrée. Vérifie les attendus de chaque formation."
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        AiConsentGate(vm, s.aiConsent) {
                            Button(onClick = { vm.buildWishList() }, enabled = runs["wishlist"]?.running != true, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                Text(if (runs["wishlist"]?.text.isNullOrBlank()) "Construire ma liste avec l'IA" else "Relancer l'analyse de ma liste")
                            }
                        }
                    }
                }
            }
            runs["wishlist"]?.let { r -> item { AiResultCard("Conseils pour ta liste de vœux", r) { vm.stopPsup("wishlist") } } }
            item { SectionTitle("${favs.size} formation${if (favs.size > 1) "s" else ""}") }
            items(favs, key = { it.code }) { f ->
                FormationCard(f, estimates[f.code]!!, true, onFav = { vm.toggleFavorite(f) }) { formationCache[f.code] = f; nav.push("psup:${f.code}") }
            }
        }
        item { SourceNote() }
    }
}

// ---------------- Profile ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileTab(vm: AppViewModel) {
    var p by remember { mutableStateOf(vm.psupProfile().let { if (it.specialties.isEmpty()) it.copy(specialties = vm.guessedSpecialties()) else it }) }
    fun save(np: Parcoursup.Profile) { p = np; vm.savePsupProfile(np) }
    val avg = vm.currentAverage()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Text(formatNum(avg), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Moyenne générale actuelle", style = MaterialTheme.typography.titleMedium)
                        Text("Mention estimée : ${Parcoursup.mentionFor(avg)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        Text("Calculée depuis École Directe · notes, bulletins et appréciations sont utilisés pour l'analyse IA", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { SectionTitle("Type de bac", Modifier.padding(top = 8.dp)) }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Parcoursup.BacType.entries.forEachIndexed { i, b ->
                    SegmentedButton(selected = p.bac == b, onClick = { save(p.copy(bac = b)) }, shape = SegmentedButtonDefaults.itemShape(i, 3)) {
                        Text(b.label.removePrefix("Bac ").replaceFirstChar { it.uppercase() })
                    }
                }
            }
        }
        if (p.bac == Parcoursup.BacType.GENERAL) {
            item { SectionTitle("Spécialités (${p.specialties.size}/3)", Modifier.padding(top = 8.dp)) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Parcoursup.Specialties.forEach { sp ->
                        val sel = sp in p.specialties
                        FilterChip(
                            selected = sel,
                            onClick = { save(p.copy(specialties = if (sel) p.specialties - sp else (p.specialties + sp).takeLast(3))) },
                            label = { Text(sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = p.options, onValueChange = { save(p.copy(options = it.take(120))) },
                label = { Text("Options (ex. Maths expertes, latin, section euro…)") }, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
        }
        item {
            OutlinedTextField(
                value = p.academy, onValueChange = { save(p.copy(academy = it.take(40))) },
                label = { Text("Ton académie (ex. Lyon)") }, singleLine = true, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Je suis boursier·e", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = p.scholarship, onCheckedChange = { save(p.copy(scholarship = it)) })
            }
        }
        item {
            Text(
                "Ces informations restent sur ton téléphone. Pour l'analyse IA, seul un résumé anonyme (moyennes, notes, appréciations, spécialités) est envoyé au serveur IA, sans nom ni établissement.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

// ---------------- Jobs (Onisep) ----------------

@Composable
private fun JobsTab() {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var jobs by remember { mutableStateOf<List<Parcoursup.Job>>(emptyList()) }
    var forms by remember { mutableStateOf<List<Parcoursup.OnisepFormation>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.length < 3) { jobs = emptyList(); forms = emptyList(); return@LaunchedEffect }
        delay(400); loading = true
        jobs = Parcoursup.jobs(query); forms = Parcoursup.onisepFormations(query)
        loading = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, placeholder = { Text("Un métier, un domaine… ex. « vétérinaire »") },
                leadingIcon = { Icon(Icons.Rounded.Work, null) }, singleLine = true, shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
        if (query.length < 3) item { EmptyState(Icons.Rounded.Explore, "Explore les métiers", "Fiches métiers et formations de l'Onisep, pour trouver ta voie.") }
        if (jobs.isNotEmpty()) item { SectionTitle("Métiers") }
        items(jobs) { j ->
            AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                ListRow(Icons.Rounded.Work, j.title, j.domain.substringBefore("|").trim().ifBlank { null }, onClick = {
                    if (j.url.isNotBlank()) ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(j.url)))
                }, trailing = { Icon(Icons.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
            }
        }
        if (forms.isNotEmpty()) item { SectionTitle("Formations (Onisep)") }
        items(forms) { f ->
            AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                ListRow(Icons.Rounded.School, f.title, listOf(f.type, f.duration, f.level).filter { it.isNotBlank() }.joinToString(" · "), onClick = {
                    if (f.url.isNotBlank()) ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(f.url)))
                }, trailing = { Icon(Icons.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
            }
        }
        item { Text("Source : Onisep (data.onisep.fr), Licence Ouverte.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp)) }
    }
}

// ---------------- Shared AI pieces ----------------

@Composable
fun AiConsentGate(vm: AppViewModel, consent: Boolean, content: @Composable () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    if (consent) content() else {
        OutlinedButton(onClick = { ask = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Activer l'analyse IA")
        }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        icon = { Icon(Icons.Rounded.Shield, null) },
        title = { Text("Utiliser l'assistant IA ?") },
        text = { Text("Un résumé anonyme de ton dossier (moyennes, notes, appréciations, spécialités — sans nom, identifiant ni établissement) sera envoyé au serveur IA configuré dans les réglages pour produire l'analyse.") },
        confirmButton = { Button(onClick = { vm.updateSettings { it.copy(aiConsent = true) }; ask = false }) { Text("J'accepte") } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Annuler") } },
    )
}

@Composable
fun AiResultCard(title: String, run: AppViewModel.AiRun, onStop: () -> Unit) {
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).animateContentSize()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (run.running) TextButton(onClick = onStop) { Text("Arrêter") }
            }
            if (run.running && run.text.isBlank()) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("L'IA étudie ton dossier et les statistiques…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
            if (run.text.isNotBlank()) { Spacer(Modifier.height(8.dp)); MarkdownText(run.text) }
            run.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            if (!run.running && run.text.isNotBlank()) Text(
                "Estimation indicative générée par IA — ce n'est pas une probabilité d'admission.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

// ---------------- Formation detail ----------------

@Composable
fun FormationScreen(vm: AppViewModel, nav: Nav, code: String) {
    val ctx = LocalContext.current
    var f by remember { mutableStateOf(formationCache[code]) }
    var history by remember { mutableStateOf<List<Parcoursup.YearStat>>(emptyList()) }
    var specs by remember { mutableStateOf<List<Parcoursup.SpecialtyStat>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    val favs by vm.psupFavorites.collectAsStateWithLifecycle()
    val runs by vm.psupRuns.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val profile = remember { vm.psupProfile() }

    LaunchedEffect(code) {
        if (f == null) f = runCatching { Parcoursup.formation(code) }.onFailure { error = it.message }.getOrNull()
        f?.let { ff -> formationCache[code] = ff; history = runCatching { Parcoursup.history(ff) }.getOrDefault(emptyList()); specs = Parcoursup.specialties(ff) }
    }
    val form = f
    Page(
        title = form?.filiere ?: "Formation", subtitle = form?.school, onBack = nav.pop,
        actions = {
            if (form != null) IconButton(onClick = { vm.toggleFavorite(form) }) {
                val fav = favs.any { it.code == code }
                Icon(if (fav) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, "Mes vœux", tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        },
    ) {
        if (form == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { if (error != null) Text(error!!) else CircularProgressIndicator() }
            return@Page
        }
        val est = remember(form) { Parcoursup.estimate(form, vm.currentAverage(), profile) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text(form.name, style = MaterialTheme.typography.titleLarge)
                    Text("${form.school} · ${form.city} (${form.department}) · académie de ${form.academy}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tag(if (form.selective) "Sélective" else "Non sélective", MaterialTheme.colorScheme.secondary)
                        Tag(form.status, MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
            item {
                AppCard(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Ton estimation", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${est.level.emoji} ${est.level.label}", style = MaterialTheme.typography.headlineSmall, color = levelColor(est.level), fontWeight = FontWeight.Bold)
                        Text("Mention estimée d'après ta moyenne : ${est.mentionBand}", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        est.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text("Estimation indicative, pas une probabilité d'admission.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigStat("${form.accessRate ?: "—"} %", "taux d'accès", Modifier.weight(1f))
                    BigStat("${form.capacity ?: "—"}", "places", Modifier.weight(1f))
                    BigStat("${form.wishes ?: "—"}", "vœux", Modifier.weight(1f))
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigStat("${form.lastRanked ?: "—"}", "rang du dernier appelé", Modifier.weight(1f))
                    BigStat("${form.admitted ?: "—"}", "admis", Modifier.weight(1f))
                    BigStat(form.selectivity?.let { "${it.toInt()}" } ?: "—", "vœux / place", Modifier.weight(1f))
                }
            }
            item { SectionTitle("Mentions au bac des admis") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        val g = LocalGradeColors.current
                        Bar("Sans mention", form.pctNoMention, g.low, est.mentionBand == "Sans mention")
                        Bar("Assez bien", form.pctAB, g.average, est.mentionBand == "AB")
                        Bar("Bien", form.pctB, g.good, est.mentionBand == "B")
                        Bar("Très bien", form.pctTB, g.excellent, est.mentionBand == "TB")
                        Bar("TB félicitations", form.pctTBF, MaterialTheme.colorScheme.primary, est.mentionBand == "TB félicitations")
                        Text("▸ = la mention correspondant à ta moyenne", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item { SectionTitle("Profil des admis") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Bar("Bac général", form.pctGeneral, MaterialTheme.colorScheme.primary, profile.bac == Parcoursup.BacType.GENERAL)
                        Bar("Bac techno", form.pctTechno, MaterialTheme.colorScheme.secondary, profile.bac == Parcoursup.BacType.TECHNO)
                        Bar("Bac pro", form.pctPro, MaterialTheme.colorScheme.tertiary, profile.bac == Parcoursup.BacType.PRO)
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Bar("Boursiers", form.pctScholarship, MaterialTheme.colorScheme.outline, false)
                        Bar("Même académie", form.pctSameAcademy, MaterialTheme.colorScheme.outline, false)
                        Bar("Filles", form.pctGirls, MaterialTheme.colorScheme.outline, false)
                        Bar("Admis dès l'ouverture", form.pctAdmittedStartPhase, MaterialTheme.colorScheme.outline, false)
                    }
                }
            }
            if (history.size > 1) {
                item { SectionTitle("Évolution du taux d'accès") }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            HistoryChart(history)
                            history.forEach { h ->
                                Text("${h.session} · accès ${h.accessRate ?: "—"} % · ${h.wishes ?: "—"} vœux · ${h.capacity ?: "—"} places", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (specs.isNotEmpty()) {
                item { SectionTitle("Spécialités des admis (bac général)") }
                item {
                    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Type de formation : ${specs.first().formation}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            specs.sortedByDescending { it.accepted }.take(6).forEach { sp ->
                                val mine = profile.specialties.size >= 2 && sp.doublette.all { d -> profile.specialties.any { it.take(8).equals(d.take(8), true) } }
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        (if (mine) "★ " else "") + sp.doublette.joinToString(" + "),
                                        style = MaterialTheme.typography.bodySmall, fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f), maxLines = 2,
                                    )
                                    Text("${sp.accepted} admis · ${sp.rate?.toInt() ?: "—"} %", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Text("% = propositions / vœux pour cette doublette. ★ = tes spécialités.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            item { SectionTitle("Analyse de ton dossier par l'IA") }
            item {
                val run = runs[code]
                Column(Modifier.padding(horizontal = 16.dp)) {
                    AiConsentGate(vm, s.aiConsent) {
                        Button(onClick = { vm.analyzeFormation(form, history, specs) }, enabled = run?.running != true, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, null); Spacer(Modifier.width(8.dp))
                            Text(if (run?.text.isNullOrBlank()) "Analyser ma compatibilité" else "Relancer l'analyse")
                        }
                    }
                }
            }
            runs[code]?.let { r -> item { AiResultCard("Compatibilité avec ton dossier", r) { vm.stopPsup(code) } } }
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (form.url.isNotBlank()) OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(form.url))) }) {
                        Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Fiche Parcoursup")
                    }
                    if (form.lat != null && form.lon != null) OutlinedButton(onClick = {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${form.lat},${form.lon}?q=${form.lat},${form.lon}(${Uri.encode(form.school)})")))
                    }) { Icon(Icons.Rounded.Map, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Carte") }
                }
            }
            item { SourceNote() }
        }
    }
}

@Composable
private fun BigStat(value: String, label: String, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

@Composable
private fun Bar(label: String, pct: Double?, color: Color, highlight: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((if (highlight) "▸ " else "") + label, style = MaterialTheme.typography.bodySmall, fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.width(132.dp), maxLines = 1)
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(color.copy(alpha = 0.15f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(((pct ?: 0.0) / 100).toFloat().coerceIn(0f, 1f)).clip(RoundedCornerShape(5.dp)).background(color))
        }
        Text(pct?.let { "${it.toInt()} %" } ?: "—", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
    }
}

@Composable
private fun HistoryChart(h: List<Parcoursup.YearStat>) {
    val pts = h.mapNotNull { y -> y.accessRate?.let { y.session to it } }
    if (pts.size < 2) return
    val c = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(120.dp).padding(vertical = 8.dp)) {
        val w = size.width; val hh = size.height
        listOf(0, 50, 100).forEach { v -> val y = hh - hh * v / 100f; drawLine(grid, Offset(0f, y), Offset(w, y), 1f) }
        val step = w / (pts.size - 1)
        val path = Path()
        pts.forEachIndexed { i, (_, v) ->
            val x = i * step; val y = hh - hh * v / 100f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, c, style = Stroke(6f, cap = StrokeCap.Round))
        pts.forEachIndexed { i, (_, v) -> drawCircle(c, 9f, Offset(i * step, hh - hh * v / 100f)) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        pts.forEach { (s, v) -> Text("$s\n$v %", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center) }
    }
}
