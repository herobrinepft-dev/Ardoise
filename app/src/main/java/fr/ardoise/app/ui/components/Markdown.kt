package fr.ardoise.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Bullet(val text: String, val indent: Int) : MdBlock
    data class Numbered(val num: String, val text: String, val indent: Int) : MdBlock
    data class Code(val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Table(val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

private fun parseBlocks(src: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val lines = src.replace("\r", "").split("\n")
    var i = 0
    val para = StringBuilder()
    fun flush() {
        if (para.isNotBlank()) out += MdBlock.Paragraph(para.toString().trim())
        para.clear()
    }
    while (i < lines.size) {
        val line = lines[i]
        val t = line.trim()
        when {
            t.startsWith("```") -> {
                flush()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code.appendLine(lines[i]); i++
                }
                out += MdBlock.Code(code.toString().trimEnd())
            }
            t.isEmpty() -> flush()
            Regex("^#{1,6}\\s+").containsMatchIn(t) -> {
                flush()
                val level = t.takeWhile { it == '#' }.length
                out += MdBlock.Heading(level, t.drop(level).trim().trimEnd('#').trim())
            }
            t.matches(Regex("^(-{3,}|\\*{3,}|_{3,})$")) -> { flush(); out += MdBlock.Rule }
            t.startsWith("|") -> {
                flush()
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    val cells = lines[i].trim().trim('|').split("|").map { it.trim() }
                    if (!cells.all { it.matches(Regex("^:?-{2,}:?$")) }) rows += cells
                    i++
                }
                i--
                out += MdBlock.Table(rows)
            }
            t.startsWith(">") -> { flush(); out += MdBlock.Quote(t.removePrefix(">").trim()) }
            Regex("^\\s*[-*•+]\\s+").containsMatchIn(line) -> {
                flush()
                val indent = line.takeWhile { it == ' ' }.length / 2
                out += MdBlock.Bullet(line.trim().drop(1).trim(), indent)
            }
            Regex("^\\s*\\d+[.)]\\s+").containsMatchIn(line) -> {
                flush()
                val indent = line.takeWhile { it == ' ' }.length / 2
                val m = Regex("^\\s*(\\d+)[.)]\\s+(.*)$").find(line)!!
                out += MdBlock.Numbered(m.groupValues[1], m.groupValues[2], indent)
            }
            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(t)
            }
        }
        i++
    }
    flush()
    return out
}

/** Inline markdown: **bold**, *italic* / _italic_, `code`, ~~strike~~. */
fun inlineMarkdown(text: String, codeBg: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    val s = text
    while (i < s.length) {
        when {
            s.startsWith("**", i) || s.startsWith("__", i) -> {
                val mark = s.substring(i, i + 2)
                val end = s.indexOf(mark, i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inlineMarkdown(s.substring(i + 2, end), codeBg)) }
                    i = end + 2
                } else { append(mark); i += 2 }
            }
            s.startsWith("~~", i) -> {
                val end = s.indexOf("~~", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)) { append(s.substring(i + 2, end)) }
                    i = end + 2
                } else { append("~~"); i += 2 }
            }
            s[i] == '`' -> {
                val end = s.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, fontSize = 0.92.em())) {
                        append(" ${s.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else { append('`'); i++ }
            }
            (s[i] == '*' || s[i] == '_') && i + 1 < s.length && !s[i + 1].isWhitespace() -> {
                val c = s[i]
                val end = s.indexOf(c, i + 1)
                val wordBoundary = c == '*' || i == 0 || !s[i - 1].isLetterOrDigit()
                if (end > i + 1 && wordBoundary && !s[end - 1].isWhitespace()) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.substring(i + 1, end)) }
                    i = end + 1
                } else { append(c); i++ }
            }
            else -> { append(s[i]); i++ }
        }
    }
}

private fun Double.em() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Em)

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    val blocks = remember(text) { parseBlocks(text) }
    val cs = MaterialTheme.colorScheme
    val codeBg = cs.surfaceContainerHighest
    val body = MaterialTheme.typography.bodyLarge.copy(color = color, lineHeight = 24.sp)
    SelectionContainer(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            blocks.forEach { b ->
                when (b) {
                    is MdBlock.Heading -> Text(
                        inlineMarkdown(b.text, codeBg),
                        style = when (b.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        },
                        color = if (b.level <= 2) cs.primary else color,
                        modifier = Modifier.padding(top = if (b.level <= 2) 8.dp else 4.dp),
                    )
                    is MdBlock.Paragraph -> Text(inlineMarkdown(b.text, codeBg), style = body)
                    is MdBlock.Bullet -> Row(Modifier.padding(start = (b.indent * 16).dp)) {
                        Box(
                            Modifier.padding(top = 10.dp, end = 10.dp).size(6.dp).clip(CircleShape)
                                .background(if (b.indent == 0) cs.primary else cs.outline)
                        )
                        Text(inlineMarkdown(b.text, codeBg), style = body)
                    }
                    is MdBlock.Numbered -> Row(Modifier.padding(start = (b.indent * 16).dp)) {
                        Text(
                            "${b.num}.", style = body.copy(fontWeight = FontWeight.Bold, color = cs.primary),
                            modifier = Modifier.widthIn(min = 22.dp).padding(end = 6.dp),
                        )
                        Text(inlineMarkdown(b.text, codeBg), style = body)
                    }
                    is MdBlock.Code -> Surface(shape = RoundedCornerShape(12.dp), color = codeBg, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            b.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = color,
                            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
                        )
                    }
                    is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(cs.primary.copy(alpha = 0.6f)))
                        Text(
                            inlineMarkdown(b.text, codeBg), style = body.copy(fontStyle = FontStyle.Italic),
                            color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                    is MdBlock.Table -> Surface(
                        shape = RoundedCornerShape(12.dp), color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                            b.rows.forEachIndexed { r, row ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    row.forEach { cell ->
                                        Text(
                                            inlineMarkdown(cell, codeBg),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal, color = color,
                                            ),
                                            modifier = Modifier.width(130.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                                if (r == 0) HorizontalDivider(color = cs.outlineVariant)
                            }
                        }
                    }
                    MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 6.dp), color = cs.outlineVariant)
                }
            }
        }
    }
}
