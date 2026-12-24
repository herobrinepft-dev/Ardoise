package fr.ardoise.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Legal
import fr.ardoise.app.data.Social
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFmt = DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH:mm", Locale.FRANCE)
fun formatMillis(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateFmt)

/**
 * Shown after login (first time, or when a new version needs a new consent): both documents
 * can be read in full, each has its own checkbox, and nothing else is reachable before accepting.
 */
@Composable
fun LegalConsentScreen(vm: AppViewModel, docs: List<Legal.Doc>) {
    val ctx = LocalContext.current
    val checked = remember(docs) { mutableStateMapOf<Legal.Kind, Boolean>() }
    var reading by remember { mutableStateOf<Legal.Doc?>(null) }
    var confirmDecline by remember { mutableStateOf(false) }
    val update = docs.all { Legal.isUpdate(ctx, it) }
    val allChecked = docs.all { checked[it.kind] == true }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(28.dp))
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(34.dp)) }
                Spacer(Modifier.height(18.dp))
                Text(
                    if (update) "Nos documents ont évolué" else "Avant de commencer",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (update) "Une nouvelle version demande ton accord pour continuer à utiliser Ardoise. Prends le temps de la lire."
                    else "Ardoise est une application non officielle. Lis et accepte ces deux documents pour l'utiliser : ils expliquent ce que fait l'application et ce qu'elle fait (et ne fait pas) de tes données.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                docs.forEach { d ->
                    AppCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (d.kind == Legal.Kind.CGU) Icons.Rounded.Gavel else Icons.Rounded.Shield, null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.kind.label, style = MaterialTheme.typography.titleMedium)
                                    Text("Version ${d.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (update && d.summary.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text("Ce qui change : ${d.summary}", style = MaterialTheme.typography.bodyMedium)
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { reading = d }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Description, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                Text("Lire le document en entier")
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable { checked[d.kind] = checked[d.kind] != true }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = checked[d.kind] == true, onCheckedChange = { checked[d.kind] = it })
                                Text(
                                    if (d.kind == Legal.Kind.CGU) "J'ai lu et j'accepte les conditions générales d'utilisation"
                                    else "J'ai lu et j'accepte la politique de confidentialité",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Moins de 15 ans ? Lis ces documents avec un parent ou ton responsable légal. " +
                        "La date et la version acceptées sont enregistrées ; tu peux les retrouver dans Mon compte › Confidentialité.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Button(
                    onClick = { vm.acceptLegal(docs) }, enabled = allChecked,
                    modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp),
                ) { Text("Accepter et continuer", style = MaterialTheme.typography.titleMedium) }
                TextButton(onClick = { confirmDecline = true }, modifier = Modifier.fillMaxWidth()) { Text("Refuser et me déconnecter") }
            }
        }
    }

    reading?.let { d ->
        LegalReader(d, onClose = { reading = null }, onAccept = { checked[d.kind] = true; reading = null })
    }
    if (confirmDecline) AlertDialog(
        onDismissRequest = { confirmDecline = false },
        icon = { Icon(Icons.Rounded.Logout, null) },
        title = { Text("Refuser ?") },
        text = { Text("Sans ton accord, Ardoise ne peut pas être utilisée. Tu vas être déconnecté·e ; tu pourras accepter plus tard en te reconnectant.") },
        confirmButton = { TextButton(onClick = { confirmDecline = false; vm.declineLegal() }) { Text("Me déconnecter") } },
        dismissButton = { TextButton(onClick = { confirmDecline = false }) { Text("Revenir") } },
    )
}

/** Full-screen reader for a legal document. */
@Composable
private fun LegalReader(d: Legal.Doc, onClose: () -> Unit, onAccept: (() -> Unit)? = null) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Fermer") }
                    Text(d.kind.short + " · v" + d.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    MarkdownText(d.content)
                    Spacer(Modifier.height(24.dp))
                }
                if (onAccept != null) Button(
                    onClick = onAccept,
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(50.dp), shape = RoundedCornerShape(16.dp),
                ) { Text("J'ai lu, cocher la case") }
            }
        }
    }
}

@Composable
fun LegalDocumentScreen(kindKey: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val d = remember(kindKey) { Legal.current(ctx, Legal.Kind.from(kindKey)) }
    val acc = remember(kindKey) { Legal.accepted(ctx, d.kind) }
    Page(title = d.kind.short, subtitle = "Version ${d.label}" + (acc?.let { " · acceptée le ${formatMillis(it.acceptedAt)}" } ?: ""), onBack = onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            MarkdownText(d.content)
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Mon compte › Confidentialité: documents, consent history, online account (recovery, deletion). */
@Composable
fun PrivacyScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val ui by vm.friendsUi.collectAsStateWithLifecycle()
    var history by remember { mutableStateOf<List<Legal.Acceptance>?>(null) }
    var showKey by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val hasAccount = ui.profile != null && Social.hasAccount(ctx)
    LaunchedEffect(hasAccount) { history = vm.consentHistory() }

    Page(title = "Confidentialité", subtitle = "Tes documents, tes accords, tes données", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            item { SectionTitle("Documents") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Legal.Kind.entries.forEach { k ->
                        val d = remember(k) { Legal.current(ctx, k) }
                        val a = remember(k, history) { Legal.accepted(ctx, k) }
                        ListRow(
                            if (k == Legal.Kind.CGU) Icons.Rounded.Gavel else Icons.Rounded.Shield, k.label,
                            "Version ${d.label}" + (a?.let { " · acceptée le ${formatMillis(it.acceptedAt)}" } ?: ""),
                            onClick = { nav.push("legal:${k.key}") },
                        )
                    }
                }
            }

            item { SectionTitle("Historique de mes accords") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    val h = history
                    when {
                        h == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
                        h.isEmpty() -> Text("Aucun accord enregistré.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> h.forEach { a ->
                            ListRow(
                                Icons.Rounded.TaskAlt, "${a.kind.short} · version ${a.version}",
                                formatMillis(a.acceptedAt) + if (a.synced) " · enregistré sur le serveur" else " · en attente d'envoi",
                            )
                        }
                    }
                }
            }

            item { SectionTitle("Compte Ardoise en ligne") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    if (!Social.configured) {
                        Text("Le serveur Ardoise n'est pas configuré dans cette version : rien n'est stocké en ligne.", Modifier.padding(16.dp))
                    } else if (vm.socialBlockedByDemo) {
                        Text("Mode démo : aucun compte en ligne n'est créé.", Modifier.padding(16.dp))
                    } else if (hasAccount) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                "Ton compte anonyme sert aux amis, à la sauvegarde de tes préférences et à l'historique de tes accords. " +
                                    "Il n'est relié ni à ton nom ni à ton identifiant École Directe.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        ListRow(Icons.Rounded.Key, "Clé de récupération", "Pour retrouver tes amis et préférences sur un autre téléphone", onClick = { showKey = true })
                        ListRow(Icons.Rounded.Restore, "Restaurer un autre compte", "Avec une clé de récupération", onClick = { restoring = true })
                        ListRow(
                            Icons.Rounded.DeleteForever, "Supprimer mon compte Ardoise", "Amis, partages, préférences et accords en ligne",
                            tint = MaterialTheme.colorScheme.error, onClick = { confirmDelete = true },
                        )
                    } else {
                        Column(Modifier.padding(16.dp)) {
                            Text("Aucun compte en ligne pour ce profil.", style = MaterialTheme.typography.bodyMedium)
                        }
                        ListRow(Icons.Rounded.Restore, "Restaurer un compte", "Avec une clé de récupération", onClick = { restoring = true })
                    }
                }
            }
            item {
                Text(
                    "Tes identifiants École Directe, tes notes et tes messages ne sont jamais envoyés au serveur Ardoise.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                )
            }
        }
    }

    if (showKey) {
        val key = remember { vm.recoveryKey() }
        AlertDialog(
            onDismissRequest = { showKey = false },
            icon = { Icon(Icons.Rounded.Key, null) },
            title = { Text("Clé de récupération") },
            text = {
                Column {
                    Text("⚠️ Cette clé donne accès à ton compte Ardoise (amis, emploi du temps partagé). Ne la montre à personne. Garde-la dans un endroit sûr.")
                    Spacer(Modifier.height(12.dp))
                    SelectionContainerText(key.orEmpty())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Clé Ardoise", key))
                    showKey = false
                }) { Text("Copier") }
            },
            dismissButton = { TextButton(onClick = { showKey = false }) { Text("Fermer") } },
        )
    }
    if (restoring) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { restoring = false },
            icon = { Icon(Icons.Rounded.Restore, null) },
            title = { Text("Restaurer un compte") },
            text = {
                Column {
                    Text("Colle la clé de récupération de ton ancien téléphone. Ce profil utilisera ce compte (amis et préférences).")
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(text, { text = it.trim() }, singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text("Clé de récupération") })
                }
            },
            confirmButton = { Button(onClick = { vm.restoreSocial(text) { history = null }; restoring = false }, enabled = text.length >= 30) { Text("Restaurer") } },
            dismissButton = { TextButton(onClick = { restoring = false }) { Text("Annuler") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        icon = { Icon(Icons.Rounded.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("Supprimer ton compte Ardoise ?") },
        text = {
            Text(
                "Tes amis, demandes, emploi du temps partagé, préférences sauvegardées et l'historique de tes accords seront effacés du serveur, définitivement. " +
                    "Tes données École Directe ne sont pas touchées. Un nouveau compte ne sera créé que si tu utilises à nouveau les amis."
            )
        },
        confirmButton = {
            Button(
                onClick = { confirmDelete = false; vm.deleteSocialAccount { } },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) { Text("Supprimer") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}

@Composable
private fun SelectionContainerText(text: String) {
    androidx.compose.foundation.text.selection.SelectionContainer {
        Text(
            text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp),
        )
    }
}
