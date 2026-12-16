package fr.ardoise.app.ui.screens

import androidx.compose.ui.platform.LocalContext
import fr.ardoise.app.data.EasterEggs
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.data.*
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.components.*
import fr.ardoise.app.ui.formatNum
import fr.ardoise.app.ui.theme.NumberStyle
import fr.ardoise.app.ui.theme.gradeColor
import fr.ardoise.app.ui.theme.subjectColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradesScreen(vm: AppViewModel) {
    val state by vm.grades.collectAsStateWithLifecycle()
    val simulated by vm.simulated.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadGrades() }

    val data = state.data
    var periodCode by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var openSubject by remember { mutableStateOf<String?>(null) }
    var openGrade by remember { mutableStateOf<Grade?>(null) }

    val periods = data?.periods.orEmpty().ifEmpty {
        listOf(Period("ALL", "Année", true, null, null, false, emptyList(), null, null))
    }
    val period = periods.firstOrNull { it.code == periodCode } ?: data?.let { currentPeriod(it) } ?: periods.first()

    val allGrades = remember(data, simulated) { data?.grades.orEmpty() + simulated }
    val subjects = remember(period, allGrades) { Averages.buildSubjects(period, allGrades) }
    val hasSim = simulated.any { period.annual || it.periodCode == period.code }
    val general = if (!hasSim && period.officialGeneral != null) period.officialGeneral else Averages.generalOf(subjects)
    val computed = hasSim || period.officialGeneral == null
    val evolution = remember(period, allGrades) { Averages.evolution(period, allGrades) }

    Page(
        title = "Notes",
        subtitle = period.name.ifBlank { null },
        refreshing = state.loading,
        onRefresh = { vm.loadGrades(true) },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { StatusBanner(state.error, state.offline, state.updated) { vm.loadGrades(true) } }

            if (periods.size > 1) item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(periods, key = { it.code }) { p ->
                        FilterChip(
                            selected = p.code == period.code,
                            onClick = { periodCode = p.code },
                            label = { Text(p.name.ifBlank { p.code }) },
                            shape = RoundedCornerShape(12.dp),
                            leadingIcon = if (p.closed) {
                                { Icon(Icons.Rounded.Lock, null, Modifier.size(16.dp)) }
                            } else null,
                        )
                    }
                }
            }

            item {
                AverageHeader(
                    general = general,
                    classGeneral = period.classGeneral ?: Averages.general(subjects.map { it.classAvg to it.coef }),
                    computed = computed,
                    simulated = hasSim,
                    showClass = settings.showClassAverage,
                    evolution = evolution.map { it.second },
                    onResetSim = { vm.clearSimulated() },
                )
            }

            if (data == null && state.loading) {
                item { SkeletonList(5, 92.dp) }
            } else if (subjects.isEmpty()) {
                item {
                    EmptyState(Icons.Rounded.Insights, "Aucune note", "Les notes de cette période apparaîtront ici.")
                }
            } else {
                item {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        listOf("Par matière", "Chronologique").forEachIndexed { i, l ->
                            SegmentedButton(
                                selected = mode == i, onClick = { mode = i },
                                shape = SegmentedButtonDefaults.itemShape(i, 2),
                            ) { Text(l) }
                        }
                    }
                }
                if (mode == 0) {
                    items(subjects, key = { "s" + it.code }) { s ->
                        SubjectCard(s, settings.showClassAverage) { openSubject = s.code }
                    }
                } else {
                    val list = subjects.flatMap { it.grades }.sortedByDescending { it.date }
                    item {
                        AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            list.forEachIndexed { i, g ->
                                if (i > 0) HorizontalDivider(
                                    Modifier.padding(start = 64.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                                GradeRow(g, showSubject = true) { openGrade = g }
                            }
                        }
                    }
                }
            }
        }
    }

    val subject = subjects.firstOrNull { it.code == openSubject }
    if (subject != null) {
        SubjectSheet(
            subject = subject,
            showClass = settings.showClassAverage,
            onDismiss = { openSubject = null },
            onAddSim = { v, o, c -> vm.addSimulated(subject, period.code, v, o, c) },
            onRemoveSim = { vm.removeSimulated(it) },
        )
    }
    openGrade?.let { g -> GradeDialog(g) { openGrade = null } }
}

@Composable
private fun AverageHeader(
    general: Double?,
    classGeneral: Double?,
    computed: Boolean,
    simulated: Boolean,
    showClass: Boolean,
    evolution: List<Double>,
    onResetSim: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(cs.primary, cs.tertiary)))
            .glassSheen(fr.ardoise.app.ui.theme.LocalGlass.current)
            .padding(20.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (simulated) "Moyenne simulée" else "Moyenne générale",
                    color = cs.onPrimary.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                if (simulated) {
                    TextButton(
                        onClick = onResetSim,
                        colors = ButtonDefaults.textButtonColors(contentColor = cs.onPrimary),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("Réinitialiser") }
                } else if (computed && general != null) {
                    Text("calculée", color = cs.onPrimary.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatNum(general), color = cs.onPrimary, style = NumberStyle, fontSize = 48.sp)
                Text("/20", color = cs.onPrimary.copy(alpha = 0.7f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
                Spacer(Modifier.weight(1f))
                if (showClass && classGeneral != null) Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 8.dp)) {
                    Text("Classe", color = cs.onPrimary.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
                    Text(formatNum(classGeneral), color = cs.onPrimary, style = NumberStyle, fontSize = 20.sp)
                }
            }
            if (evolution.size >= 2) {
                Spacer(Modifier.height(8.dp))
                LineChart(evolution, cs.onPrimary, Modifier.fillMaxWidth().height(64.dp))
                Text(
                    "Évolution sur la période", color = cs.onPrimary.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
fun LineChart(values: List<Double>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = (values.min() - 1).coerceAtLeast(0.0)
        val max = (values.max() + 1).coerceAtMost(20.0)
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val stepX = size.width / (values.size - 1)
        val pts = values.mapIndexed { i, v ->
            Offset(i * stepX, (size.height - ((v - min) / range * size.height)).toFloat())
        }
        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val cx = (p0.x + p1.x) / 2
                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(pts.last().x, size.height)
            lineTo(pts.first().x, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.30f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(color, 4.dp.toPx(), pts.last())
    }
}

@Composable
private fun SubjectCard(s: SubjectView, showClass: Boolean, onClick: () -> Unit) {
    val color = subjectColor(s.code)
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), onClick = onClick) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(color))
            Column(Modifier.padding(start = 14.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name.lowercase().cap(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (s.teachers.isNotEmpty()) Text(
                            s.teachers.joinToString(", "), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatNum(s.shownAvg), style = NumberStyle, fontSize = 22.sp, color = gradeColor(s.shownAvg))
                        if (showClass && s.classAvg != null) Text(
                            "classe ${formatNum(s.classAvg)}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (s.grades.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        s.grades.forEach { g ->
                            GradePill(if (g.significant) g.display else "(${g.display})", g.on20, g.outOf, g.simulated)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeRow(g: Grade, showSubject: Boolean, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val color = subjectColor(g.subjectCode)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(color.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (g.simulated) Icons.Rounded.Science else Icons.AutoMirrored.Rounded.Assignment, null,
                tint = color, modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(g.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    if (showSubject) g.subjectName.lowercase().cap() else null,
                    g.date?.short(),
                    if (g.coef != 1.0) "coef ${formatNum(g.coef)}" else null,
                    if (!g.significant) "non significative" else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        GradePill(g.display, g.on20, g.outOf, g.simulated)
        trailing?.invoke()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubjectSheet(
    subject: SubjectView,
    showClass: Boolean,
    onDismiss: () -> Unit,
    onAddSim: (Double, Double, Double) -> Unit,
    onRemoveSim: (String) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var openGrade by remember { mutableStateOf<Grade?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(subjectColor(subject.code)))
                        Spacer(Modifier.width(10.dp))
                        Text(subject.name.lowercase().cap(), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    }
                    if (subject.teachers.isNotEmpty()) Text(
                        subject.teachers.joinToString(", "), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 22.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiniStat(Modifier.weight(1f), "Moyenne", formatNum(subject.shownAvg), gradeColor(subject.shownAvg))
                        if (showClass) MiniStat(Modifier.weight(1f), "Classe", formatNum(subject.classAvg))
                        MiniStat(Modifier.weight(1f), "Min", formatNum(subject.min))
                        MiniStat(Modifier.weight(1f), "Max", formatNum(subject.max))
                    }
                    Text(
                        "Coefficient ${formatNum(subject.coef)} · ${subject.grades.count { !it.simulated }} note(s)",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
            item { SectionTitle("Notes") }
            item {
                AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    if (subject.grades.isEmpty()) Text("Aucune note.", Modifier.padding(16.dp))
                    subject.grades.forEachIndexed { i, g ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        GradeRow(
                            g, showSubject = false,
                            trailing = if (g.simulated) {
                                { IconButton(onClick = { onRemoveSim(g.id) }) { Icon(Icons.Rounded.Close, "Supprimer") } }
                            } else null,
                        ) { if (!g.simulated) openGrade = g }
                    }
                }
            }
            item { SimulatorCard(onAddSim) }
        }
    }
    openGrade?.let { GradeDialog(it) { openGrade = null } }
}

@Composable
private fun MiniStat(modifier: Modifier, label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = NumberStyle, fontSize = 18.sp, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SimulatorCard(onAdd: (Double, Double, Double) -> Unit) {
    var value by remember { mutableStateOf("") }
    var outOf by remember { mutableStateOf("20") }
    var coef by remember { mutableStateOf("1") }
    val v = value.edDouble()
    val o = outOf.edDouble()
    val c = coef.edDouble()
    val valid = v != null && o != null && o > 0 && v in 0.0..o && c != null && c > 0
    SectionTitle("Simuler une note")
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Ajoutez une note fictive pour voir son effet sur vos moyennes. Rien n'est envoyé.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(value, { value = it }, "Note", Modifier.weight(1.2f))
                NumField(outOf, { outOf = it }, "Sur", Modifier.weight(1f))
                NumField(coef, { coef = it }, "Coef", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(
                onClick = { onAdd(v!!, o!!, c!!); value = "" },
                enabled = valid, modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Ajouter la note simulée")
            }
        }
    }
}

@Composable
private fun NumField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' }.take(6)) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun GradeDialog(g: Grade, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val perfect = (g.on20 ?: 0.0) >= 20.0 && !g.simulated
    LaunchedEffect(g.id) {
        if (perfect && !EasterEggs.find(ctx, EasterEggs.Egg.PERFECT)) EasterEggs.fireConfetti()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(g.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (perfect) Text("💯 Note parfaite, bravo !", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GradePill(g.display, g.on20, g.outOf, big = true)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(g.subjectName.lowercase().cap(), style = MaterialTheme.typography.titleSmall)
                        Text(
                            listOfNotNull(g.type.ifBlank { null }, g.date?.long()).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (g.outOf != 20.0 && g.on20 != null) DetailLine("Sur 20", formatNum(g.on20))
                DetailLine("Coefficient", formatNum(g.coef))
                DetailLine("Moyenne de la classe", formatNum(g.classAvg))
                DetailLine("Note la plus basse", formatNum(g.classMin))
                DetailLine("Note la plus haute", formatNum(g.classMax))
                if (!g.significant) DetailLine("Prise en compte", "Non")
                if (g.comment.isNotBlank()) {
                    Text("Commentaire", style = MaterialTheme.typography.labelLarge)
                    Text(g.comment, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}
