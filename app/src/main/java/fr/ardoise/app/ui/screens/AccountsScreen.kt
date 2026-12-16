package fr.ardoise.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.Profiles
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*

/** Round picture of a saved account: its custom photo, or its initials. */
@Composable
fun ProfileBadge(p: Profiles.Profile, size: Dp, version: Int = 0) {
    val ctx = LocalContext.current
    val bmp = remember(p.id, version) {
        Profiles.photoFile(ctx, p.id).takeIf { it.exists() }?.let { runCatching { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }.getOrNull() }
    }
    if (bmp != null) {
        Image(bmp, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
    } else {
        val initials = p.title.split(" ", "-").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }
        Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Text(initials, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.36f).sp)
        }
    }
}

@Composable
fun AccountsScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val version by vm.profilesVersion.collectAsStateWithLifecycle()
    val profiles = remember(version) { Profiles.list(ctx) }
    val active = remember { Profiles.active(ctx) }
    var editing by remember { mutableStateOf<Profiles.Profile?>(null) }
    var removing by remember { mutableStateOf<Profiles.Profile?>(null) }

    Page(title = "Comptes", subtitle = "${profiles.size} compte${if (profiles.size > 1) "s" else ""} École Directe", onBack = nav.pop) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    profiles.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        val isActive = p.id == active
                        val canOpen = isActive || Profiles.hasLogin(ctx, p.id)
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProfileBadge(p, 48.dp, version)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.title, style = MaterialTheme.typography.titleMedium)
                                    if (isActive) {
                                        Spacer(Modifier.width(8.dp))
                                        Tag("Actif", MaterialTheme.colorScheme.primary)
                                    }
                                }
                                if (p.label.isNotBlank() && p.name.isNotBlank()) Text(p.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    if (!canOpen) "Identifiants non enregistrés" else p.detail.ifBlank { "—" },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { editing = p }) { Icon(Icons.Rounded.Edit, "Modifier") }
                            if (!isActive) FilledTonalButton(onClick = { vm.switchProfile(p.id) }, enabled = canOpen) { Text("Ouvrir") }
                        }
                    }
                }
            }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    ListRow(Icons.Rounded.PersonAdd, "Ajouter un compte", "Élève ou parent, sur un autre identifiant", onClick = { vm.addProfile() }, trailing = { ChevronRight() })
                }
            }
            item {
                Text(
                    "Chaque compte garde ses propres données, réglages, photo et conversations IA. " +
                        "Les identifiants sont chiffrés par le Keystore Android et ne quittent jamais le téléphone (sauf vers École Directe). " +
                        "Les notifications et le cours en direct suivent le compte actif.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }

    editing?.let { p ->
        var label by remember(p.id) { mutableStateOf(p.label) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) vm.setProfilePhoto(p.id, uri)
        }
        AlertDialog(
            onDismissRequest = { editing = null },
            icon = { ProfileBadge(p, 64.dp, version) },
            title = { Text("Personnaliser le compte") },
            text = {
                Column {
                    OutlinedTextField(
                        value = label, onValueChange = { label = it.take(30) }, singleLine = true,
                        label = { Text("Nom du profil") }, placeholder = { Text(p.name.ifBlank { "Ex. : Moi, Léo, Compte parent…" }) },
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Rounded.AddAPhoto, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Photo")
                        }
                        TextButton(onClick = { vm.setProfilePhoto(p.id, null) }) { Text("Retirer la photo") }
                    }
                    TextButton(
                        onClick = { removing = p; editing = null },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Supprimer ce compte de l'appareil") }
                }
            },
            confirmButton = { Button(onClick = { vm.renameProfile(p.id, label); editing = null }) { Text("Enregistrer") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Annuler") } },
        )
    }
    removing?.let { p ->
        AlertDialog(
            onDismissRequest = { removing = null },
            icon = { Icon(Icons.Rounded.DeleteOutline, null) },
            title = { Text("Supprimer « ${p.title} » ?") },
            text = { Text("Les identifiants, les données hors ligne et les réglages de ce compte seront effacés de ce téléphone.") },
            confirmButton = {
                Button(
                    onClick = { vm.removeProfile(p.id); removing = null },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Annuler") } },
        )
    }
}
