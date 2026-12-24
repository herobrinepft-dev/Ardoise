package fr.ardoise.app.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.*
import fr.ardoise.app.ui.AiStatus
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.Nav
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.theme.subjectColor
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private fun AiAction.icon(): ImageVector = when (this) {
    AiAction.ANALYZE -> Icons.Rounded.QueryStats
    AiAction.STRENGTHS -> Icons.Rounded.Psychology
    AiAction.SHEET -> Icons.Rounded.Description
    AiAction.EXERCISES -> Icons.Rounded.EditNote
    AiAction.REVIEW -> Icons.Rounded.Quiz
    AiAction.ASK -> Icons.Rounded.QuestionAnswer
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(vm: AppViewModel, nav: Nav) {
    val conv by vm.conversation.collectAsStateWithLifecycle()
    val busy by vm.aiBusy.collectAsStateWithLifecycle()
    val status by vm.aiStatus.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var pickerFor by remember { mutableStateOf<AiAction?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }

    LaunchedEffect(Unit) {
        vm.checkAi()
        // Make sure the data the AI relies on is loaded.
        vm.loadGrades(); vm.loadHomework(); vm.loadSchoolLife()
    }

    fun send(text: String, display: String = "") {
        if (text.isBlank()) return
        if (!settings.aiConsent) {
            pending = text to display; return
        }
        vm.sendAi(text, display)
    }

    fun runAction(a: AiAction) {
        when {
            a == AiAction.ASK -> runCatching { focus.requestFocus() }
            a.needsSubject -> pickerFor = a
            else -> send(a.prompt(), a.title)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AiBadge(36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Assistant IA", style = MaterialTheme.typography.titleLarge)
                            StatusLine(status) { vm.checkAi(force = true) }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { vm.loadConversations(); showHistory = true }) {
                        Icon(Icons.Rounded.History, "Historique")
                    }
                    IconButton(onClick = { vm.newConversation(); input = "" }, enabled = conv.messages.isNotEmpty()) {
                        Icon(Icons.Rounded.AddComment, "Nouvelle conversation")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (conv.messages.isEmpty()) {
                    EmptyAssistant(
                        withData = conv.withData && settings.aiIncludeData,
                        onToggleData = { v -> vm.conversation.value = conv.copy(withData = v) },
                        dataAllowed = settings.aiIncludeData,
                        onAction = ::runAction,
                        onSuggestion = { send(it) },
                    )
                } else {
                    ChatList(
                        messages = conv.messages,
                        busy = busy,
                        onRegenerate = { vm.regenerate() },
                        onFollowUp = { send(it) },
                    )
                }
            }
            InputBar(
                value = input,
                onValueChange = { input = it },
                busy = busy,
                focus = focus,
                onSend = { send(input); input = "" },
                onStop = { vm.stopAi() },
            )
        }
    }

    pickerFor?.let { action ->
        SubjectPickerSheet(vm, action, onDismiss = { pickerFor = null }) { subject, topic, count ->
            pickerFor = null
            send(
                action.prompt(subject, topic, count),
                "${action.title} · ${subject.lowercase().cap()}${if (topic.isNotBlank()) " — $topic" else ""}",
            )
        }
    }

    if (showHistory) HistorySheet(vm, currentId = conv.id, onDismiss = { showHistory = false })

    pending?.let { (text, display) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            icon = { Icon(Icons.Rounded.PrivacyTip, null) },
            title = { Text("Avant de commencer") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("L'assistant fonctionne grâce à un modèle d'IA hébergé sur un serveur externe :")
                    Text(settings.aiUrl, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "• Vos questions et, si vous l'activez, un résumé de vos données scolaires (classe, notes, moyennes, devoirs, contenus de cours) y sont envoyés.\n" +
                            "• Votre nom, votre identifiant et votre établissement ne sont jamais envoyés.\n" +
                            (if (settings.aiUrl.startsWith("https://")) "• La connexion est chiffrée (HTTPS) jusqu'au site d'Ardoise, qui transmet ensuite ta demande au serveur d'IA.\n"
                            else "• La connexion à ce serveur n'est pas chiffrée (HTTP).\n") +
                            "• L'IA peut se tromper : vérifiez les informations importantes.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Vous pourrez désactiver le partage des données scolaires dans les paramètres.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.updateSettings { it.copy(aiConsent = true) }
                    pending = null
                    vm.sendAi(text, display)
                }) { Text("J'accepte") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Annuler") } },
        )
    }
}

@Composable
fun AiBadge(size: androidx.compose.ui.unit.Dp) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(cs.primary, cs.tertiary))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
private fun StatusLine(status: AiStatus, onRetry: () -> Unit) {
    val (color, text) = when (status) {
        is AiStatus.Online -> Color(0xFF22C55E) to "En ligne"
        is AiStatus.Offline -> MaterialTheme.colorScheme.error to status.message
        AiStatus.Checking -> MaterialTheme.colorScheme.outline to "Connexion…"
        AiStatus.Unknown -> MaterialTheme.colorScheme.outline to "—"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = status is AiStatus.Offline, onClick = onRetry),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(
            text + if (status is AiStatus.Offline) " · réessayer" else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyAssistant(
    withData: Boolean,
    dataAllowed: Boolean,
    onToggleData: (Boolean) -> Unit,
    onAction: (AiAction) -> Unit,
    onSuggestion: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            AiBadge(64.dp)
            Spacer(Modifier.height(14.dp))
            Text("Comment puis-je t'aider ?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                "J'analyse tes résultats, je prépare des fiches et des exercices, et je t'explique tes cours.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        AiAction.entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { a -> ActionCard(a, Modifier.weight(1f)) { onAction(a) } }
            }
        }
        if (dataAllowed) {
            Surface(
                shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Dataset, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Utiliser mes données scolaires", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "Notes, devoirs et cours, sans nom ni identifiant",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = withData, onCheckedChange = onToggleData)
                }
            }
        }
        Text("Suggestions", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
        listOf(
            "Comment m'organiser pour réviser mes prochains contrôles ?",
            "Quelle matière dois-je travailler en priorité cette semaine ?",
            "Donne-moi une méthode efficace pour apprendre une leçon.",
            "Explique-moi comment est calculée ma moyenne générale.",
        ).forEach { s ->
            Surface(
                onClick = { onSuggestion(s) }, shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lightbulb, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(10.dp))
                    Text(s, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ActionCard(a: AiAction, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tint = when (a.ordinal % 3) {
        0 -> cs.primary
        1 -> cs.tertiary
        else -> cs.secondary
    }
    AppCard(modifier.height(118.dp), onClick = onClick) {
        Column(Modifier.padding(14.dp).fillMaxSize()) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { Icon(a.icon(), null, tint = tint, modifier = Modifier.size(21.dp)) }
            Spacer(Modifier.weight(1f))
            Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                a.subtitle, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChatList(
    messages: List<AiMessage>,
    busy: Boolean,
    onRegenerate: () -> Unit,
    onFollowUp: (String) -> Unit,
) {
    val state = rememberLazyListState()
    val reversed = messages.asReversed()
    val lastAssistant = messages.lastOrNull { it.role == "assistant" }
    LazyColumn(
        state = state, reverseLayout = true, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!busy && lastAssistant != null && lastAssistant.error == null && messages.last() == lastAssistant) {
            item(key = "followups") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            "Explique plus simplement",
                            "Donne-moi un exemple",
                            "Pose-moi une question pour vérifier",
                            "Fais-en une fiche résumée",
                            "Encore des exercices",
                        )
                    ) { f ->
                        SuggestionChip(onClick = { onFollowUp(f) }, label = { Text(f) }, shape = RoundedCornerShape(12.dp))
                    }
                }
            }
        }
        items(reversed, key = { it.id }) { m ->
            if (m.role == "user") UserBubble(m) else AssistantBubble(m, isLast = m == lastAssistant && !busy, onRegenerate = onRegenerate)
        }
    }
}

@Composable
private fun UserBubble(m: AiMessage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (m.display.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f))
                        Spacer(Modifier.width(6.dp))
                        Text(m.display, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                } else {
                    Text(m.text, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun AssistantBubble(m: AiMessage, isLast: Boolean, onRegenerate: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var showThinking by rememberSaveable(m.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth()) {
        AiBadge(30.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (m.thinking.isNotBlank()) {
                Surface(
                    onClick = { showThinking = !showThinking },
                    shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.padding(bottom = 6.dp),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).animateContentSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Psychology, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (m.streaming && m.text.isBlank()) "Réflexion en cours…" else "Raisonnement",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                if (showThinking) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                                Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (showThinking) Text(
                            m.thinking, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            when {
                m.error != null -> Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(m.error, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (isLast) TextButton(onClick = onRegenerate) { Text("Réessayer") }
                    }
                }
                m.text.isBlank() && m.streaming -> TypingDots()
                else -> MarkdownText(m.text)
            }
            if (!m.streaming && m.error == null && m.text.isNotBlank()) {
                Row(Modifier.padding(top = 2.dp)) {
                    IconButton(onClick = { clipboard.setText(AnnotatedString(m.text)) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.ContentCopy, "Copier", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (isLast) IconButton(onClick = onRegenerate, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, "Régénérer", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun TypingDots() {
    val t = rememberInfiniteTransition(label = "dots")
    Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(3) { i ->
            val a by t.animateFloat(
                0.25f, 1f,
                infiniteRepeatable(tween(500, delayMillis = i * 160), RepeatMode.Reverse), label = "d$i",
            )
            Box(Modifier.size(8.dp).alpha(a).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        }
    }
}

@Composable
private fun InputBar(
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    focus: androidx.compose.ui.focus.FocusRequester,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
            TextField(
                value = value, onValueChange = onValueChange,
                placeholder = { Text("Pose ta question…") },
                maxLines = 5,
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            Spacer(Modifier.width(8.dp))
            AnimatedContent(busy, label = "send") { isBusy ->
                if (isBusy) {
                    FilledTonalIconButton(onClick = onStop, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Rounded.Stop, "Arrêter")
                    }
                } else {
                    FilledIconButton(onClick = onSend, enabled = value.isNotBlank(), modifier = Modifier.size(52.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Envoyer")
                    }
                }
            }
        }
    }
}


// ---------- Subject / topic picker ----------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SubjectPickerSheet(
    vm: AppViewModel,
    action: AiAction,
    onDismiss: () -> Unit,
    onStart: (String, String, Int) -> Unit,
) {
    val grades by vm.grades.collectAsStateWithLifecycle()
    val homework by vm.homework.collectAsStateWithLifecycle()
    val subjects = remember(grades, homework) {
        val fromGrades = grades.data?.let { d -> currentPeriod(d)?.let { p -> Averages.buildSubjects(p, d.grades) } }.orEmpty()
            .map { Triple(it.code, it.name, it.shownAvg) }
        val fromHw = homework.data.orEmpty().map { Triple(it.subjectCode, it.subject, null as Double?) }
        (fromGrades + fromHw).distinctBy { it.second.uppercase() }.filter { it.second.isNotBlank() }
    }
    var subject by remember { mutableStateOf(subjects.minByOrNull { it.third ?: 99.0 }?.second.orEmpty()) }
    var topic by remember { mutableStateOf("") }
    var count by remember { mutableIntStateOf(5) }
    val suggestions = remember(subject, homework) {
        homework.data.orEmpty().filter { it.subject.equals(subject, true) }
            .flatMap { listOf(it.sessionHtml, it.html) }
            .map { AiContext.stripHtml(it).lineSequence().firstOrNull { l -> l.isNotBlank() }.orEmpty().trim() }
            .filter { it.length in 4..90 }.distinct().take(5)
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(action.icon(), null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(action.title, style = MaterialTheme.typography.headlineSmall)
            }
            Text(action.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

            Text("Matière", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            if (subjects.isEmpty()) {
                OutlinedTextField(subject, { subject = it }, label = { Text("Matière") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    subjects.forEach { (code, name, avg) ->
                        FilterChip(
                            selected = subject == name, onClick = { subject = name },
                            label = { Text(name.lowercase().cap() + (avg?.let { " · ${fr.ardoise.app.ui.formatNum(it, 1)}" } ?: "")) },
                            leadingIcon = { Box(Modifier.size(9.dp).clip(CircleShape).background(subjectColor(code))) },
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                }
            }

            Text("Thème ou chapitre (facultatif)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            OutlinedTextField(
                topic, { topic = it }, placeholder = { Text("Ex. : les fractions, la Révolution française…") },
                singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
            )
            if (suggestions.isNotEmpty()) {
                Text(
                    "D'après tes derniers cours :", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { s ->
                        SuggestionChip(onClick = { topic = s }, label = { Text(s, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                    }
                }
            }

            if (action == AiAction.EXERCISES) {
                Text("Nombre d'exercices", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(3, 5, 8, 10).forEachIndexed { i, n ->
                        SegmentedButton(
                            selected = count == n, onClick = { count = n },
                            shape = SegmentedButtonDefaults.itemShape(i, 4),
                        ) { Text("$n") }
                    }
                }
            }

            Button(
                onClick = { onStart(subject.trim(), topic.trim(), count) },
                enabled = subject.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp).height(52.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, null)
                Spacer(Modifier.width(8.dp))
                Text("Lancer", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

// ---------- History ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(vm: AppViewModel, currentId: Long, onDismiss: () -> Unit) {
    val list by vm.conversations.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text("Historique", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
        if (list.isEmpty()) {
            EmptyState(Icons.Rounded.History, "Aucune conversation", "Tes échanges avec l'IA apparaîtront ici.")
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp, top = 8.dp)) {
                items(list, key = { it.id }) { c ->
                    val date = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.updated), ZoneId.systemDefault())
                    ListItem(
                        headlineContent = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (c.id == currentId) FontWeight.Bold else FontWeight.Normal) },
                        supportingContent = { Text("${date.ago()} · ${c.messages.count { it.role == "user" }} message(s)") },
                        leadingContent = { Icon(Icons.Rounded.ChatBubbleOutline, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = {
                            IconButton(onClick = { vm.deleteConversation(c.id) }) { Icon(Icons.Rounded.DeleteOutline, "Supprimer") }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { vm.openConversation(c); onDismiss() },
                    )
                }
            }
        }
    }
}
