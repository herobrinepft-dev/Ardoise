package fr.ardoise.app.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.DocCategory
import fr.ardoise.app.data.SchoolDoc
import fr.ardoise.app.data.SchoolDocs
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Load
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale

private val docDate = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE)

private fun DocCategory.icon() = when (this) {
    DocCategory.BULLETIN -> Icons.Rounded.Assessment
    DocCategory.VIE_SCOLAIRE -> Icons.Rounded.School
    DocCategory.ADMIN -> Icons.Rounded.Folder
    DocCategory.INSCRIPTION -> Icons.Rounded.HowToReg
    DocCategory.ENTREPRISE -> Icons.Rounded.Work
    DocCategory.FACTURE -> Icons.Rounded.ReceiptLong
}

@Composable
fun DocumentsScreen(vm: AppViewModel, nav: Nav) {
    val years = remember { vm.documentYears() }
    val docs by vm.documents.collectAsStateWithLifecycle()
    var year by rememberSaveable { mutableStateOf(years.firstOrNull().orEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    var opening by remember { mutableStateOf<String?>(null) }
    var openError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // Load every year in the background: the chips show how many documents each one holds.
    LaunchedEffect(years) { years.forEach { vm.loadDocuments(it) } }

    val state = docs[year] ?: Load()
    val total = years.sumOf { docs[it]?.data?.size ?: 0 }
    val withDocs = years.count { (docs[it]?.data?.size ?: 0) > 0 }

    fun open(d: SchoolDoc) {
        if (opening != null) return
        opening = d.key
        scope.launch {
            vm.openDocument(d)
                .onSuccess { nav.push("docview:" + d.key) }
                .onFailure { openError = it.message ?: "Le document n'a pas pu être ouvert." }
            opening = null
        }
    }

    Page(
        title = "Bulletins et documents",
        subtitle = if (total > 0) "$total document${if (total > 1) "s" else ""} · $withDocs année${if (withDocs > 1) "s" else ""}" else null,
        onBack = nav.pop,
        refreshing = state.loading && state.data != null,
        onRefresh = { vm.loadDocuments(year, force = true) },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text("Rechercher un document") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Effacer") } },
                    singleLine = true, shape = RoundedCornerShape(16.dp),
                )
            }
            if (query.isBlank()) {
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(years) { i, y ->
                            val n = docs[y]?.data?.size
                            FilterChip(
                                selected = y == year, onClick = { year = y },
                                label = {
                                    Text(
                                        (if (i == 0) "$y · en cours" else y) + (n?.let { " ($it)" } ?: ""),
                                        fontWeight = if (y == year) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                leadingIcon = if (i == 0) ({ Icon(Icons.Rounded.Today, null, Modifier.size(18.dp)) })
                                else ({ Icon(Icons.Rounded.Inventory2, null, Modifier.size(18.dp)) }),
                            )
                        }
                    }
                }
                if (year != years.firstOrNull()) item {
                    Text(
                        "🗄️ Archives $year : les documents d'une année passée, tels qu'École Directe les conserve.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                    )
                }
                item { StatusBanner(state.error, state.offline, state.updated) { vm.loadDocuments(year, force = true) } }
                val list = state.data
                when {
                    list == null && state.loading -> item { Column(Modifier.padding(top = 8.dp)) { SkeletonList(4, 68.dp) } }
                    list == null -> {}
                    list.isEmpty() -> item {
                        EmptyState(
                            Icons.Rounded.FolderOff, "Aucun document pour $year",
                            if (year == years.firstOrNull()) "Les bulletins apparaissent ici dès que l'établissement les publie."
                            else "École Directe ne conserve pas toujours les années les plus anciennes.",
                        )
                    }
                    else -> list.groupBy { it.category }.forEach { (cat, ds) ->
                        item(key = "h_${year}_${cat.key}") { SectionTitle("${cat.emoji} ${cat.label} · ${ds.size}") }
                        item(key = "c_${year}_${cat.key}") {
                            AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                ds.forEach { d -> DocRow(d, vm.isDocumentSaved(d), opening == d.key, showYear = false) { open(d) } }
                            }
                        }
                    }
                }
            } else {
                val q = query.trim().lowercase(Locale.FRANCE)
                val found = years.flatMap { y -> docs[y]?.data.orEmpty() }
                    .filter { q in it.title.lowercase(Locale.FRANCE) || q in it.category.label.lowercase(Locale.FRANCE) || q in it.year }
                if (found.isEmpty()) item { EmptyState(Icons.Rounded.SearchOff, "Aucun résultat", "Essaie « bulletin », « certificat » ou une année.") }
                else {
                    item { SectionTitle("${found.size} résultat${if (found.size > 1) "s" else ""}") }
                    item {
                        AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            found.forEach { d -> DocRow(d, vm.isDocumentSaved(d), opening == d.key, showYear = true) { open(d) } }
                        }
                    }
                }
            }
            item {
                Text(
                    "Les documents ouverts restent disponibles hors ligne sur ce téléphone. Ils sont effacés si tu te déconnectes.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
        }
    }
    openError?.let { msg ->
        AlertDialog(
            onDismissRequest = { openError = null },
            title = { Text("Impossible d'ouvrir le document") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { openError = null }) { Text("OK") } },
        )
    }
}

@Composable
private fun DocRow(d: SchoolDoc, saved: Boolean, loading: Boolean, showYear: Boolean, onClick: () -> Unit) {
    ListRow(
        d.category.icon(), d.title,
        listOfNotNull(if (showYear) d.year else null, d.date?.format(docDate), if (d.signatureRequested) "signature demandée" else null).joinToString(" · ").ifBlank { null },
        tint = if (d.category == DocCategory.BULLETIN) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
        onClick = onClick,
        trailing = {
            when {
                loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                saved -> Icon(Icons.Rounded.OfflinePin, "Disponible hors ligne", tint = MaterialTheme.colorScheme.primary)
                else -> Icon(Icons.Rounded.CloudDownload, "Télécharger", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

// ---------- Viewer ----------

/** Copies the document to the shared cache so another app can open it (only that file is exposed). */
private fun shareable(ctx: Context, doc: SchoolDoc, file: File): android.net.Uri {
    val safe = (doc.title + " " + doc.year).replace(Regex("[^\\p{L}0-9 _-]"), "").trim().replace(' ', '_').take(60).ifBlank { "document" }
    val out = File(ctx.cacheDir, "share").apply { mkdirs() }.resolve("$safe.${file.extension}")
    file.copyTo(out, overwrite = true)
    return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", out)
}

private fun mimeOf(file: File) = when (file.extension) { "pdf" -> "application/pdf"; "png" -> "image/png"; "jpg" -> "image/jpeg"; else -> "*/*" }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(vm: AppViewModel, nav: Nav, key: String) {
    val ctx = LocalContext.current
    val doc = remember(key) { vm.findDocument(key) }
    var file by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(doc) {
        if (doc == null) { error = "Document introuvable."; return@LaunchedEffect }
        vm.openDocument(doc).onSuccess { file = it }.onFailure { error = it.message }
    }
    val pages = remember { mutableStateListOf<Bitmap>() }
    var pageCount by remember { mutableIntStateOf(0) }
    val width = ctx.resources.displayMetrics.widthPixels.coerceAtMost(1600)
    LaunchedEffect(file) {
        val f = file ?: return@LaunchedEffect
        pages.clear()
        runCatching {
            withContext(Dispatchers.IO) {
                when (f.extension) {
                    "pdf" -> ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                        PdfRenderer(fd).use { r ->
                            pageCount = r.pageCount
                            for (i in 0 until r.pageCount) {
                                r.openPage(i).use { p ->
                                    val w = (width * 1.5f).toInt()
                                    val h = (w.toFloat() * p.height / p.width).toInt()
                                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(android.graphics.Color.WHITE)
                                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    withContext(Dispatchers.Main) { pages.add(bmp) }
                                }
                            }
                        }
                    }
                    "png", "jpg" -> BitmapFactory.decodeFile(f.path)?.let { b -> pageCount = 1; withContext(Dispatchers.Main) { pages.add(b) } }
                    else -> Unit
                }
            }
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            error = "Ce document ne peut pas être affiché ici. Ouvre-le avec une autre application."
        }
    }

    fun share(view: Boolean) {
        val d = doc ?: return; val f = file ?: return
        val uri = shareable(ctx, d, f)
        val intent = if (view) Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(f))
        else Intent(Intent.ACTION_SEND).setType(mimeOf(f)).putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, d.title)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { ctx.startActivity(Intent.createChooser(intent, if (view) "Ouvrir avec" else "Partager le document")) }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 4f)
        offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan
    }
    val shownScale by animateFloatAsState(scale, label = "zoom")

    Scaffold(
        containerColor = Color(0xFF1F2937),
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(doc?.title ?: "Document", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(listOfNotNull(doc?.year, if (pageCount > 0) "$pageCount page${if (pageCount > 1) "s" else ""}" else null).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = nav.pop) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
                actions = {
                    IconButton(onClick = { share(view = false) }, enabled = file != null) { Icon(Icons.Rounded.Share, "Partager") }
                    IconButton(onClick = { share(view = true) }, enabled = file != null) { Icon(Icons.Rounded.OpenInNew, "Ouvrir avec") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                error != null -> Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Description, null, Modifier.size(56.dp), tint = Color.White.copy(alpha = 0.7f))
                    Spacer(Modifier.height(12.dp))
                    Text(error!!, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (file != null) { Spacer(Modifier.height(16.dp)); Button(onClick = { share(view = true) }) { Text("Ouvrir avec…") } }
                }
                pages.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                else -> LazyColumn(
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; if (scale == 1f) offset = androidx.compose.ui.geometry.Offset.Zero }) }
                        .transformable(transform)
                        .graphicsLayer { scaleX = shownScale; scaleY = shownScale; translationX = offset.x; translationY = offset.y },
                    contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    userScrollEnabled = scale == 1f,
                ) {
                    items(pages.size) { i ->
                        Image(pages[i].asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color.White), contentScale = ContentScale.FillWidth)
                    }
                    if (pageCount > pages.size) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) } }
                }
            }
            AnimatedVisibility(scale > 1f, Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                Text("Double-touche pour revenir", color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }
}
