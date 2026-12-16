package fr.ardoise.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.ardoise.app.data.Changelog
import fr.ardoise.app.data.Release
import fr.ardoise.app.data.Updates
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import kotlinx.coroutines.launch
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale

private sealed interface UpdState {
    data object Idle : UpdState
    data object Checking : UpdState
    data object UpToDate : UpdState
    data class Available(val release: Release) : UpdState
    data class Downloading(val release: Release, val progress: Float) : UpdState
    data class Ready(val release: Release, val apk: File) : UpdState
    data class Error(val message: String) : UpdState
}

@Composable
fun UpdatesScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdState>(UpdState.Idle) }
    var remote by remember { mutableStateOf<List<Release>>(emptyList()) }
    var repo by remember { mutableStateOf(Updates.repo(ctx)) }
    var editRepo by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(Updates.autoCheck(ctx)) }
    var canInstall by remember { mutableStateOf(Updates.canInstall(ctx)) }

    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) canInstall = Updates.canInstall(ctx) }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }

    fun check() {
        if (repo.isBlank()) { state = UpdState.Error("Indique d'abord le dépôt GitHub où sont publiées les versions."); editRepo = true; return }
        state = UpdState.Checking
        scope.launch {
            state = try {
                val list = Updates.fetchReleases(ctx)
                remote = list
                val latest = list.firstOrNull { it.apkUrl != null }
                if (latest != null && Updates.isNewer(latest.version, Updates.current)) UpdState.Available(latest) else UpdState.UpToDate
            } catch (e: Exception) {
                UpdState.Error(e.message ?: "Vérification impossible")
            }
        }
    }

    fun download(r: Release) {
        scope.launch {
            state = UpdState.Downloading(r, 0f)
            state = try {
                val f = Updates.download(ctx, r) { p -> state = UpdState.Downloading(r, p) }
                UpdState.Ready(r, f)
            } catch (e: Exception) {
                UpdState.Error(e.message ?: "Téléchargement impossible")
            }
        }
    }

    LaunchedEffect(Unit) { if (repo.isNotBlank()) check() }

    // Newest first: GitHub releases, completed with the built-in changelog.
    val history = remember(remote) {
        (remote + Changelog.entries.filter { c -> remote.none { it.version == c.version } })
            .sortedWith { a, b -> if (Updates.isNewer(a.version, b.version)) -1 else if (a.version == b.version) 0 else 1 }
    }

    Page(title = "Mises à jour", subtitle = "Version installée : ${Updates.current}", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(18.dp)) {
                        when (val s = state) {
                            UpdState.Idle, UpdState.Checking -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (s == UpdState.Checking) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                    else Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Text(if (s == UpdState.Checking) "Recherche de mises à jour…" else "Ardoise ${Updates.current}", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                            UpdState.UpToDate -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = fr.ardoise.app.ui.theme.LocalGradeColors.current.excellent)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text("Ardoise est à jour", style = MaterialTheme.typography.titleMedium)
                                        Text("Version ${Updates.current}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            is UpdState.Error -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.width(12.dp))
                                    Text(s.message, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            is UpdState.Available, is UpdState.Downloading, is UpdState.Ready -> {
                                val r = when (s) { is UpdState.Available -> s.release; is UpdState.Downloading -> s.release; is UpdState.Ready -> s.release; else -> null }!!
                                Text("Nouvelle version", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Text("Ardoise ${r.version}", style = MaterialTheme.typography.headlineSmall)
                                if (r.title.isNotBlank() && r.title != "v${r.version}" && r.title != r.version) Text(r.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (r.apkSize > 0) Text("%.1f Mo".format(Locale.FRANCE, r.apkSize / 1_048_576.0), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(10.dp))
                                if (r.notes.isNotBlank()) MarkdownText(r.notes)
                                Spacer(Modifier.height(14.dp))
                                when (s) {
                                    is UpdState.Downloading -> {
                                        LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                                        Text("Téléchargement… ${(s.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                                    }
                                    is UpdState.Ready -> {
                                        if (!canInstall) {
                                            Text(
                                                "Autorise Ardoise à installer des applications pour terminer la mise à jour.",
                                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            OutlinedButton(onClick = { Updates.openInstallPermission(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Autoriser l'installation") }
                                        }
                                        Button(onClick = { Updates.install(ctx, s.apk) }, enabled = canInstall, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                                            Icon(Icons.Rounded.InstallMobile, null); Spacer(Modifier.width(8.dp)); Text("Installer la mise à jour")
                                        }
                                    }
                                    else -> Button(onClick = { download(r) }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                                        Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(8.dp)); Text("Télécharger et installer")
                                    }
                                }
                                if (r.wearApkUrl != null) Text(
                                    "Une version montre est aussi publiée : elle s'installe depuis un ordinateur (adb).",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                        if (state !is UpdState.Downloading && state != UpdState.Checking) {
                            TextButton(onClick = { check() }, modifier = Modifier.padding(top = 6.dp)) {
                                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Rechercher maintenant")
                            }
                        }
                    }
                }
            }
            item { SectionTitle("Réglages") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    ListRow(
                        Icons.Rounded.NotificationsActive, "Vérification automatique", "Notification quand une version sort",
                        trailing = { Switch(checked = auto, onCheckedChange = { auto = it; Updates.setAutoCheck(ctx, it) }) },
                        onClick = { auto = !auto; Updates.setAutoCheck(ctx, auto) },
                    )
                    ListRow(
                        Icons.Rounded.Code, "Source des mises à jour",
                        if (repo.isBlank()) "Non configurée" else "github.com/$repo",
                        onClick = { editRepo = true }, trailing = { ChevronRight() },
                    )
                }
            }
            item { SectionTitle("Nouveautés") }
            items(history, key = { it.version }) { r ->
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Version ${r.version}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (r.version == Updates.current) Tag("Installée", MaterialTheme.colorScheme.primary)
                            else if (Updates.isNewer(r.version, Updates.current)) Tag("Nouveau", fr.ardoise.app.ui.theme.LocalGradeColors.current.excellent)
                        }
                        Text(
                            listOfNotNull(r.title.takeIf { it.isNotBlank() && it.removePrefix("v") != r.version }, r.date?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE))).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        MarkdownText(r.notes.ifBlank { "—" })
                    }
                }
            }
        }
    }

    if (editRepo) {
        var text by remember { mutableStateOf(repo) }
        AlertDialog(
            onDismissRequest = { editRepo = false },
            icon = { Icon(Icons.Rounded.Code, null) },
            title = { Text("Dépôt GitHub") },
            text = {
                Column {
                    Text(
                        "Les versions sont lues dans les « Releases » de ce dépôt public (fichier .apk joint, notes de version).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true, placeholder = { Text("propriétaire/ardoise") },
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    Updates.setRepo(ctx, text); repo = Updates.repo(ctx); editRepo = false
                    Updates.schedule(ctx); check()
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { editRepo = false }) { Text("Annuler") } },
        )
    }
}
