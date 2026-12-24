package fr.ardoise.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.CanteenCards
import fr.ardoise.app.data.CanteenCards.Card
import fr.ardoise.app.data.CanteenCards.Format
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun cardColor(c: Card) = Color(CanteenCards.Colors[c.color.coerceIn(0, CanteenCards.Colors.lastIndex)])

private fun cardBrush(base: Color) = Brush.linearGradient(listOf(base, lerpTo(base, Color.Black, 0.35f)))

private fun lerpTo(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f,
)

/** "20261142" → "2026 1142" so the number is easy to read out loud at the self. */
private fun spaced(n: String) = if (n.length in 6..24 && n.all(Char::isDigit)) n.chunked(4).joinToString(" ") else n

@Composable
private fun rememberBarcode(number: String, format: Format, width: Int, height: Int) = produceState<android.graphics.Bitmap?>(null, number, format, width, height) {
    value = withContext(Dispatchers.Default) {
        if (CanteenCards.problem(number, format) != null) null
        else runCatching { CanteenCards.encode(number, format, width, height) }.getOrNull()
    }
}

/** Barcode drawn at the exact pixel size it is shown at, so no bar is blurred or dropped by scaling. */
@Composable
private fun BarcodeImage(number: String, format: Format, modifier: Modifier, error: @Composable () -> Unit = {}) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val w = constraints.maxWidth.coerceAtLeast(1)
        val h = (if (constraints.hasBoundedHeight) constraints.maxHeight else w).coerceAtLeast(1)
        val side = minOf(w, h)
        val bmp by rememberBarcode(number, format, if (format.is2D) side else w, if (format.is2D) side else h)
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), "Code-barres", filterQuality = FilterQuality.None, contentScale = ContentScale.None)
        else if (number.isNotBlank()) error()
    }
}

// ======================= List =======================

@Composable
fun CanteenScreen(vm: AppViewModel, nav: Nav) {
    val ctx = LocalContext.current
    val cards by CanteenCards.list.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        CanteenCards.load(ctx)
        vm.student?.let { CanteenCards.syncSchoolBadge(ctx, it) }
    }
    var editing by remember { mutableStateOf<Card?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Card?>(null) }

    Page(
        title = "Cartes de cantine", onBack = nav.pop,
        subtitle = when (cards.size) { 0 -> "Ton self, sans carte dans la poche"; 1 -> "1 carte"; else -> "${cards.size} cartes" },
    ) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp)) {
                item { TurboSelfBanner { nav.push("turboself") } }
                if (cards.isEmpty()) {
                    item {
                        EmptyState(
                            Icons.Rounded.CreditCard, "Aucune carte pour l'instant",
                            "Ajoute ta carte de self en recopiant son numéro ou depuis une photo du code-barres. Tu pourras ensuite la présenter au lecteur directement avec ton téléphone.",
                        )
                    }
                } else {
                    item {
                        Text(
                            "Touche une carte pour l'afficher en grand : l'écran passe en luminosité maximale pour le lecteur du self.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 14.dp),
                        )
                    }
                    items(cards, key = { it.id }) { c ->
                        WalletCard(
                            c, onOpen = { nav.push("canteen:${c.id}") },
                            onEdit = { editing = c }, onFavorite = { CanteenCards.setFavorite(ctx, c.id) }, onDelete = { deleting = c },
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    item {
                        Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Tes cartes restent sur ce téléphone, rien n'est envoyé.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Ajouter une carte") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            )
        }
    }

    if (creating || editing != null) {
        CardEditorSheet(initial = editing, holder = vm.student?.fullName.orEmpty(), isFirst = cards.isEmpty()) {
            creating = false; editing = null
        }
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            icon = { Icon(Icons.Rounded.DeleteOutline, null) },
            title = { Text("Supprimer « ${c.name} » ?") },
            text = {
                Text(
                    if (c.fromSchool) "Cette carte vient d'École Directe : elle ne sera pas ajoutée à nouveau. Tu pourras toujours la recréer à la main."
                    else "La carte sera retirée de ce téléphone. Ta vraie carte, elle, continue de fonctionner.",
                )
            },
            confirmButton = { TextButton(onClick = { CanteenCards.remove(ctx, c.id); deleting = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun TurboSelfBanner(onClick: () -> Unit) {
    val ctx = LocalContext.current
    val ts by fr.ardoise.app.data.TurboSelf.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { fr.ardoise.app.data.TurboSelf.attach(ctx) }
    val snap = (ts as? fr.ardoise.app.data.TurboSelf.State.Ready)?.data
    val connected = ts != fr.ardoise.app.data.TurboSelf.State.Disconnected
    AppCard(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        ListRow(
            Icons.Rounded.Restaurant,
            "TurboSelf",
            when {
                snap?.mainBalance != null -> "Solde : ${fr.ardoise.app.data.TurboSelf.euros(snap.mainBalance!!.cents)} · réservations et historique"
                connected -> "Solde, réservations et historique"
                else -> "Connecte ton compte pour voir ton solde et réserver tes repas"
            },
            onClick = onClick, trailing = { ChevronRight() },
        )
    }
}

@Composable
private fun WalletCard(c: Card, onOpen: () -> Unit, onEdit: () -> Unit, onFavorite: () -> Unit, onDelete: () -> Unit) {
    val base = cardColor(c)
    var menu by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().shadow(10.dp, RoundedCornerShape(26.dp), ambientColor = base, spotColor = base)
            .clip(RoundedCornerShape(26.dp)).background(cardBrush(base)).clickable(onClick = onOpen),
    ) {
        // Soft shine in the corner, like a plastic card
        Box(Modifier.size(220.dp).offset(x = 200.dp, y = (-110).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)))
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Restaurant, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.9f))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (c.holder.isNotBlank()) Text(c.holder, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (c.favorite) Icon(Icons.Rounded.Star, "Carte principale", Modifier.size(20.dp), tint = Color(0xFFFDE68A))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Options", tint = Color.White) }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Modifier") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(
                            text = { Text(if (c.favorite) "Retirer des favoris" else "Carte principale") },
                            leadingIcon = { Icon(if (c.favorite) Icons.Rounded.StarOutline else Icons.Rounded.Star, null) },
                            onClick = { menu = false; onFavorite() },
                        )
                        DropdownMenuItem(text = { Text("Supprimer") }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarcodeImage(c.number, c.format, if (c.format.is2D) Modifier.size(64.dp) else Modifier.weight(1f).height(54.dp)) {
                    Text("Code illisible", color = Color(0xFFB91C1C))
                }
                if (c.format.is2D) {
                    Spacer(Modifier.width(14.dp))
                    Text(spaced(c.number), color = Color.Black, fontFamily = FontFamily.Monospace, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!c.format.is2D) Text(
                    spaced(c.number), color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 15.sp, letterSpacing = 1.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                ) else Spacer(Modifier.weight(1f))
                if (c.balance.isNotBlank()) Text(
                    c.balance, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

// ======================= Editor =======================

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CardEditorSheet(initial: Card?, holder: String, isFirst: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name ?: "Carte de cantine") }
    var number by remember { mutableStateOf(initial?.number.orEmpty()) }
    var format by remember { mutableStateOf(initial?.format ?: Format.CODE_128) }
    var color by remember { mutableIntStateOf(initial?.color ?: 0) }
    var owner by remember { mutableStateOf(initial?.holder ?: holder) }
    var balance by remember { mutableStateOf(initial?.balance.orEmpty()) }
    var note by remember { mutableStateOf(initial?.note.orEmpty()) }
    var scanMsg by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    val problem = if (number.isBlank()) null else CanteenCards.problem(number, format)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scanning = true; scanMsg = null
        scope.launch {
            val scan = withContext(Dispatchers.Default) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }?.let(CanteenCards::decode)
                }.getOrNull()
            }
            scanning = false
            if (scan != null) {
                number = scan.number; format = scan.format
                scanMsg = "✅ Code-barres trouvé sur la photo (${scan.format.label})."
            } else scanMsg = "Aucun code-barres trouvé. Prends une photo nette, bien à plat et bien éclairée, ou recopie le numéro."
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(if (initial == null) "Nouvelle carte" else "Modifier la carte", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))

            // Live preview
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardBrush(Color(CanteenCards.Colors[color]))).padding(16.dp),
            ) {
                Column {
                    Text(name.ifBlank { "Carte de cantine" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (number.isBlank()) Text("Le code-barres apparaîtra ici", color = Color.Gray, fontSize = 13.sp)
                        else BarcodeImage(number, format, Modifier.fillMaxSize()) {
                            Text("Code impossible à dessiner", color = Color(0xFFB91C1C), fontSize = 13.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !scanning, modifier = Modifier.fillMaxWidth(),
            ) {
                if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.AddPhotoAlternate, null)
                Spacer(Modifier.width(8.dp))
                Text(if (scanning) "Lecture du code…" else "Lire le code sur une photo de la carte")
            }
            scanMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                number, { number = it.replace("\n", "") }, label = { Text("Numéro de la carte") },
                isError = problem != null, supportingText = { Text(problem ?: "Le numéro écrit sous le code-barres.") },
                singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Type de code", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Format.entries.forEach { f -> FilterChip(selected = f == format, onClick = { format = f }, label = { Text(f.label) }) }
            }
            Text(format.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Spacer(Modifier.height(14.dp))
            OutlinedTextField(name, { name = it }, label = { Text("Nom de la carte") }, placeholder = { Text("Cantine, CDI, bus…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(owner, { owner = it }, label = { Text("Titulaire (facultatif)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                balance, { balance = it }, label = { Text("Solde (facultatif)") }, placeholder = { Text("12,40 € ou 8 repas") },
                supportingText = { Text("Pour garder un œil sur ton porte-monnaie. Tu le mets à jour toi-même.") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(note, { note = it }, label = { Text("Note (facultatif)") }, modifier = Modifier.fillMaxWidth())

            Text("Couleur", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CanteenCards.Colors.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(Color(c))
                            .then(if (i == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .clickable { color = i },
                        contentAlignment = Alignment.Center,
                    ) { if (i == color) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                }
            }

            Spacer(Modifier.height(22.dp))
            Button(
                onClick = {
                    CanteenCards.upsert(
                        ctx,
                        (initial ?: Card(CanteenCards.newId(), "", "", format, color, favorite = isFirst)).copy(
                            name = name, number = number, format = format, color = color, holder = owner, balance = balance, note = note,
                        ),
                    )
                    onDismiss()
                },
                enabled = number.isNotBlank() && problem == null, modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(if (initial == null) "Ajouter la carte" else "Enregistrer") }
        }
    }
}

// ======================= Full screen (show to the reader) =======================

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@Composable
fun CanteenCardScreen(nav: Nav, id: String) {
    val ctx = LocalContext.current
    val cards by CanteenCards.list.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { CanteenCards.load(ctx) }
    val card = cards.firstOrNull { it.id == id }
    var editing by remember { mutableStateOf(false) }

    // Full brightness and screen kept on while the card is shown, restored when leaving.
    DisposableEffect(Unit) {
        val window = ctx.activity()?.window
        val before = window?.attributes?.screenBrightness
        window?.let {
            it.attributes = it.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
            it.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.let {
                it.attributes = it.attributes.apply { screenBrightness = before ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
                it.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    if (card == null) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(Icons.Rounded.CreditCardOff, "Carte introuvable", "Elle a peut-être été supprimée.")
                TextButton(onClick = nav.pop) { Text("Retour") }
            }
        }
        return
    }
    val base = cardColor(card)

    Box(Modifier.fillMaxSize().background(cardBrush(base))) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.pop) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { CanteenCards.setFavorite(ctx, card.id) }) {
                    Icon(if (card.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline, "Carte principale", tint = if (card.favorite) Color(0xFFFDE68A) else Color.White)
                }
                IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, "Modifier", tint = Color.White) }
            }
            Spacer(Modifier.weight(0.6f))
            Icon(Icons.Rounded.Restaurant, null, Modifier.size(34.dp), tint = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(card.name, color = Color.White, fontWeight = FontWeight.Black, fontSize = 28.sp, textAlign = TextAlign.Center)
            if (card.holder.isNotBlank()) Text(card.holder, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(26.dp))
            Column(
                Modifier.fillMaxWidth().shadow(20.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(Color.White)
                    .padding(horizontal = 18.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BarcodeImage(
                    card.number, card.format,
                    if (card.format.is2D) Modifier.fillMaxWidth(0.8f).aspectRatio(1f) else Modifier.fillMaxWidth().height(150.dp),
                ) { Text("Ce code ne peut pas être dessiné. Modifie la carte pour corriger le numéro ou le type de code.", color = Color(0xFFB91C1C), textAlign = TextAlign.Center) }
                Spacer(Modifier.height(16.dp))
                Text(spaced(card.number), color = Color.Black, fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(18.dp))
            if (card.balance.isNotBlank()) {
                Text(
                    "Solde : ${card.balance}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 14.dp, vertical = 6.dp),
                )
                Spacer(Modifier.height(10.dp))
            }
            if (card.note.isNotBlank()) Text(card.note, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 20.dp)) {
                Icon(Icons.Rounded.LightMode, null, Modifier.size(16.dp), tint = Color.White.copy(alpha = 0.8f))
                Spacer(Modifier.width(6.dp))
                Text("Luminosité au maximum · présente le code au lecteur", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
            }
        }
    }

    if (editing) CardEditorSheet(initial = card, holder = card.holder, isFirst = false) { editing = false }
}
