package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp

// The words of a post while they are typed: what is offered for a name or a topic, how they are coloured, and how many still fit.

@Composable
internal fun FieldLimit(part: Piece, modifier: Modifier = Modifier.padding(horizontal = 16.dp)) {
    if (part.tooLong || part.text.length > FIELD_MAX) {
        val warning = if (part.text.length > FIELD_MAX) "Shorten this draft." else "Edit skipped. Try a shorter edit."
        Label("$warning Each field holds 4,000 text units. Some emoji count twice.", modifier.padding(vertical = 4.dp), 13.5, colors.danger)
    }
}

/** What a name on X is made of. */
internal val Named = Regex("[A-Za-z0-9_]{1,15}")
internal val Topic = Regex("""#[\p{L}\p{M}\p{N}_]{1,49}""")
private val Marked = Regex("""(?<![\p{L}\p{M}\p{N}_@#/])(?:@[A-Za-z0-9_]{1,15}|#[\p{L}\p{M}\p{N}_]{0,49})""")

internal fun topicSuggestions(word: String, spans: Sequence<Span>): List<String> =
    spans.filter { it.kind == "tag" && it.to.startsWith(word, true) && Topic.matches(it.to) }
        .map { it.to }.distinctBy { it.lowercase() }.take(8).toList()

/** Only offer a replacement at the end of a token, outside email addresses and links. */
internal fun Piece.word(): String {
    val end = field.selection.end
    if (!field.selection.collapsed || end == 0 || text.getOrNull(end)?.let { it.isLetterOrDigit() || it == '_' } == true) return ""
    val before = text.take(end)
    val token = before.takeLastWhile { !it.isWhitespace() }
    if ("://" in token || token.startsWith("www.", true)) return ""
    return Marked.findAll(token).lastOrNull()?.takeIf { it.range.last == token.lastIndex }?.value.orEmpty()
}

internal fun Piece.complete(expected: String, value: String) {
    if (expected.isEmpty() || word() != expected || expected.first() != value.firstOrNull()) return
    val end = field.selection.end
    val start = end - expected.length
    val insert = if (end == text.length) "$value " else value
    edit(TextFieldValue(text.replaceRange(start, end, insert), TextRange(start + insert.length)))
}

/** Colours names, tags and links while they are typed, and marks what is too much. */
class Paint(private val accent: Color, private val over: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val words = text.text
        val shown = AnnotatedString.Builder(words).apply {
            for (range in Marked.findAll(words).map { it.range } + words.links()) addStyle(SpanStyle(accent, fontWeight = FontWeight.Medium), range.first, range.last + 1)
            if (words.length > POST_MAX / 2 && words.weight() > POST_MAX) addStyle(SpanStyle(background = over), words.limit(), words.length)
        }.toAnnotatedString()
        return TransformedText(shown, OffsetMapping.Identity)
    }
    override fun equals(other: Any?) = other is Paint && other.accent == accent && other.over == over
    override fun hashCode() = accent.hashCode()
}

/** The ring that fills while typing. Near the end it says how much is left. */
@Composable
fun Counter(text: String) {
    val used = remember(text) { text.weight() }
    val left = POST_MAX - used
    val rest = colors.bones
    val fill = animateColorAsState(if (left < 0) colors.danger else if (left <= 20) colors.warning else colors.accent, Motion.quick(), label = "ring")
    val part = animateFloatAsState((used.toFloat() / POST_MAX).coerceIn(0f, 1f), Motion.quick(), label = "used")
    Row(Modifier.heightIn(min = 44.dp).semantics { contentDescription = if (left >= 0) "$left characters left" else "${-left} characters too many" }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Spacer(Modifier.size(24.dp).drawBehind {
            val stroke = Stroke(2.6f.dp.toPx())
            drawCircle(rest, size.minDimension / 2 - stroke.width / 2, style = stroke)
            drawArc(fill.value, -90f, 360f * part.value, false, Offset(stroke.width / 2, stroke.width / 2), Size(size.width - stroke.width, size.height - stroke.width), style = stroke)
        })
        if (left <= 20) Label("$left", Modifier.clearAndSetSemantics { }, 13, if (left < 0) colors.danger else colors.warning, FontWeight.Medium, 1)
    }
}
