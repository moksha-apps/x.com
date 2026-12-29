package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp

/** Opens Grok with [question] copied. The reader pastes it and sends it, so nothing is asked by itself. */
fun App.askGrok(question: String) { copyWords(question); onSite(Site.grok, "Grok", "Your question is copied. Paste it here and send it.") }

/**
 * Where a question for Grok starts. X's own page answers it, since only that page knows what the account may ask and
 * how much is left. The words stay in the field, so nothing typed is lost if X does not take them.
 */
@Stable
class GrokScreen : Screen {
    override val key = "grok"
    override val place: Place? = null
    private var field by mutableStateOf(TextFieldValue())
    private val words get() = field.text
    private val scroll = ScrollState(Int.MAX_VALUE)
    override suspend fun top(app: App) { scroll.animateScrollTo(0) }

    private fun ask(app: App, question: String) {
        val asked = question.trim()
        if (asked.isNotEmpty()) app.askGrok(asked)
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val focus = remember { FocusRequester() }
        MainBar("Grok", start = { MenuButton(app, live) }) {
            Tap(Icons.Clock, "Past chats, on X") { app.reveal(Site.grok, "Grok") }
            Tap(Icons.Edit, "New question") { field = TextFieldValue(); focus.requestFocus() }
        }
        Divider()
        // The question stands low, near the thumb and the field, and still scrolls when the text is large.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight).padding(16.dp), Arrangement.Bottom) {
                Icon(Icons.Grok, colors.accent, size = 40.dp)
                Label("What do you want to know?", Modifier.padding(top = 14.dp).semantics { heading() }, 25, colors.strong, FontWeight.Bold, height = 32f)
                Label("Grok answers on X’s own page, and can be wrong.", Modifier.padding(top = 4.dp, bottom = 12.dp), 13.5, colors.quiet)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (one in ideas(live)) Idea(one) { ask(app, one) }
                    // The post itself is still to come.
                    Idea("Help me shorten a post") { field = "Shorten this post: ".let { TextFieldValue(it, TextRange(it.length)) }; focus.requestFocus() }
                }
            }
        }
        Asking(app, focus)
    }

    /** Whole questions, one of them about what people post right now. */
    @Composable
    private fun ideas(live: Live): List<String> {
        val listing = remember(live) { live.feeds.follow(Site.explore.list) }
        val trend = listing.rows.firstNotNullOfOrNull { row -> row.data?.takeIf { row.kind == "trend" && it.optString("by").isEmpty() }?.optString("name")?.takeIf { it.length in 1..40 } }
        return listOf(if (trend == null) "What are people talking about today?" else "What are people saying about $trend?", "Explain the moon illusion simply")
    }

    @Composable
    private fun Idea(text: String, action: () -> Unit) =
        Box(Modifier.fillMaxWidth().clip(corner(24.dp)).border(1.dp, colors.strong.copy(alpha = .55f), corner(24.dp)).clickable(role = Role.Button, onClickLabel = "Copy and open Grok on X", onClick = action).heightIn(min = 46.dp).padding(horizontal = 20.dp, vertical = 10.dp), Alignment.CenterStart) {
            Label(text, size = 15, color = colors.strong, weight = FontWeight.Bold)
        }

    @Composable
    private fun Asking(app: App, focus: FocusRequester) {
        val source = remember { MutableInteractionSource() }
        val manager = LocalFocusManager.current
        val focused by source.collectIsFocusedAsState()
        val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NavHeight
        val keys = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
        val line = colors.divider
        val send = { manager.clearFocus(); ask(app, words) }
        Row(Modifier.fillMaxWidth().background(colors.field).drawBehind { drawRect(line, size = size.copy(height = 1.dp.toPx())) }.padding(bottom = maxOf(nav, keys)).padding(start = 8.dp, end = if (words.isBlank()) 16.dp else 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Plus, "Add a file or photo, in your browser") { app.inBrowser("Adding a file or photo", Site.grok) }
            BasicTextField(field, { if (it.text.length <= MAX) field = it }, Modifier.padding(start = 6.dp).weight(1f).focusRequester(focus).semantics { contentDescription = "Ask Grok" }, textStyle = style(15, colors.text, height = 21f), maxLines = 5,
                cursorBrush = SolidColor(colors.accent), interactionSource = source, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions { send() }) { inner ->
                Row(Modifier.background(colors.page, corner(22.dp)).border(1.dp, if (focused) colors.danger else colors.line, corner(22.dp)).heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    if (words.isEmpty()) Icon(Icons.Search, colors.quiet, size = 19.dp)
                    Box(Modifier.weight(1f).padding(vertical = 10.dp), Alignment.CenterStart) {
                        if (words.isEmpty()) Label("Ask Grok", Modifier.clearAndSetSemantics { }, 15, colors.quiet, lines = 1)
                        inner()
                    }
                }
            }
            if (words.isNotBlank()) Tap(Icons.Send, "Copy and open Grok on X", tint = colors.accent, action = send)
        }
    }

    /** The longest question the field takes. */
    private companion object { const val MAX = 1_000 }
}
