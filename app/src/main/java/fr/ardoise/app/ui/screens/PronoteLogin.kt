package fr.ardoise.app.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import fr.ardoise.app.data.CanteenCards
import fr.ardoise.app.ui.LoginUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Pronote green, close to the official one. */
private val PronoteGreen = Color(0xFF1F9D55)

/**
 * Pronote login, full screen: QR code of "Application mobile" (works with every account,
 * ENT included) or the address of the Pronote space with an identifier and a password.
 */
@Composable
fun PronoteLoginDialog(
    ui: LoginUi,
    onDismiss: () -> Unit,
    onPassword: (url: String, user: String, pass: String, remember: Boolean, pin: String?) -> Unit,
    onQr: (qr: String, code: String, remember: Boolean, pin: String?) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            PronoteLoginContent(ui, onDismiss, onPassword, onQr)
        }
    }
}

@Composable
private fun PronoteLoginContent(
    ui: LoginUi,
    onDismiss: () -> Unit,
    onPassword: (String, String, String, Boolean, String?) -> Unit,
    onQr: (String, String, Boolean, String?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var remember by rememberSaveable { mutableStateOf(true) }
    var pin by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") }
            Spacer(Modifier.weight(1f))
        }
        Box(
            Modifier.size(64.dp).background(PronoteGreen, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("P", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black) }
        Spacer(Modifier.height(14.dp))
        Text("Se connecter avec Pronote", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Tes notes, ton emploi du temps et tes devoirs Pronote dans Ardoise.",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(18.dp))
        SegmentedButtonRow(tab) { tab = it }
        Spacer(Modifier.height(18.dp))

        if (tab == 0) QrTab(ui, remember, pin, onQr) else PasswordTab(ui, remember, pin, onPassword)

        if (ui.pronotePin) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                pin, { pin = it.filter(Char::isDigit).take(8) }, label = { Text("Code PIN de ton compte Pronote") },
                supportingText = { Text("Ton compte est protégé par la double authentification de Pronote.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }

        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(remember, { remember = it })
            Text("Rester connecté", style = MaterialTheme.typography.bodyMedium)
        }

        if (ui.error != null) {
            Surface(color = cs.errorContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = cs.onErrorContainer)
                    Spacer(Modifier.width(10.dp))
                    Text(ui.error, color = cs.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Surface(color = cs.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("Ce qui marche avec Pronote", style = MaterialTheme.typography.titleSmall)
                Text(
                    "✅ Notes et moyennes · ✅ Emploi du temps · ✅ Devoirs (et les cocher)\n" +
                        "⏳ Pas encore : messagerie, vie scolaire, documents, comptes parents.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    "Tes identifiants ne sont envoyés qu'au serveur Pronote de ton établissement. Pronote est une marque d'Index Éducation : Ardoise est indépendante et non officielle.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun SegmentedButtonRow(selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("QR code" to Icons.Rounded.QrCode2, "Identifiants" to Icons.Rounded.Password).forEachIndexed { i, (label, icon) ->
            SegmentedButton(
                selected = selected == i, onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                icon = { SegmentedButtonDefaults.Icon(selected == i) { Icon(icon, null, Modifier.size(18.dp)) } },
            ) { Text(label) }
        }
    }
}

@Composable
private fun QrTab(ui: LoginUi, remember: Boolean, pin: String, onQr: (String, String, Boolean, String?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var qr by rememberSaveable { mutableStateOf<String?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    var scanError by remember { mutableStateOf<String?>(null) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }

    fun read(uri: Uri) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }?.let { CanteenCards.decode(it)?.number }
                }.getOrNull()
            }
            if (text != null && text.trimStart().startsWith("{") && "jeton" in text) { qr = text; scanError = null }
            else scanError = if (text == null) "Aucun QR code trouvé sur l'image. Cadre bien le QR code, bien net." else "Ce QR code ne vient pas de Pronote."
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photoUri?.let(::read) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::read) }

    Text("1. Dans Pronote, sur un ordinateur", style = MaterialTheme.typography.titleSmall)
    Text(
        "Connecte-toi comme d'habitude (avec l'ENT si besoin), touche l'icône QR code en haut de la page (« Accéder à l'application mobile »), choisis un code à 4 chiffres et affiche le QR code.",
        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
    )
    Text("2. Scanne-le avec ton téléphone", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton(
            onClick = {
                val dir = File(ctx.cacheDir, "scan").apply { mkdirs() }
                val f = File(dir, "pronote.jpg")
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                photoUri = uri
                runCatching { camera.launch(uri) }.onFailure { scanError = "Impossible d'ouvrir l'appareil photo." }
            },
            modifier = Modifier.weight(1f),
        ) { Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Photo") }
        OutlinedButton(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            modifier = Modifier.weight(1f),
        ) { Icon(Icons.Rounded.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Image") }
    }
    when {
        qr != null -> Text("✅ QR code Pronote lu", color = PronoteGreen, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        scanError != null -> Text(scanError!!, color = cs.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
    Spacer(Modifier.height(14.dp))
    Text("3. Entre le code à 4 chiffres", style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(
        code, { code = it.filter(Char::isDigit).take(4) }, label = { Text("Code de confirmation") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        supportingText = { Text("Le QR code est valable 10 minutes.") },
    )
    Button(
        onClick = { qr?.let { onQr(it, code, remember, pin) } },
        enabled = qr != null && code.length == 4 && !ui.loading,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = PronoteGreen, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().height(54.dp).padding(top = 4.dp),
    ) { if (ui.loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Color.White) else Text("Se connecter") }
}

@Composable
private fun PasswordTab(ui: LoginUi, remember: Boolean, pin: String, onPassword: (String, String, String, Boolean, String?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(false) }

    OutlinedTextField(
        url, { url = it.trim() }, label = { Text("Adresse de Pronote") }, placeholder = { Text("https://0000000a.index-education.net/pronote/") },
        leadingIcon = { Icon(Icons.Rounded.Link, null) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
        supportingText = { Text("Copie l'adresse de la page de connexion Pronote de ton établissement.") },
    )
    OutlinedTextField(
        user, { user = it }, label = { Text("Identifiant") }, leadingIcon = { Icon(Icons.Rounded.Person, null) },
        singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
    OutlinedTextField(
        pass, { pass = it }, label = { Text("Mot de passe") }, leadingIcon = { Icon(Icons.Rounded.Lock, null) },
        trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) } },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
    Text(
        "Tu te connectes à Pronote par un ENT (Mon Bureau Numérique, Toutatice, ENT 77…) ? Utilise plutôt l'onglet QR code.",
        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
    )
    Button(
        onClick = { onPassword(url, user, pass, remember, pin) },
        enabled = !ui.loading,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = PronoteGreen, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().height(54.dp).padding(top = 10.dp),
    ) { if (ui.loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Color.White) else Text("Se connecter") }
    TextButton(
        onClick = { onPassword("https://demo.index-education.net/pronote/eleve.html", "demonstration", "pronotevs", false, null) },
        enabled = !ui.loading, modifier = Modifier.fillMaxWidth(),
    ) { Text("Essayer avec le serveur de démonstration de Pronote") }
}
