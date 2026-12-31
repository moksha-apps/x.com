package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** What readers added to a post, and where notes come from. Rating one needs X's own questions, so that stays on its page. */
@Stable
class NoteScreen(private val note: Note) : Screen {
    override val key = "note:${note.id}"
    override val place: Place? = null

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar(app, "Community note")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            NoteCard(app, note, Modifier.padding(16.dp), opens = false)
            Label("Notes are written by other people on X and show only when people who usually disagree both find them helpful.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), 14.5, colors.quiet)
            Divider()
            Line("Rate this note", detail = "Say whether it helped, on X’s own page", out = true) { app.reveal(Site.note(note.id), "Community note") }
        }
    }
}

/** Grok answers on its own page, once the reader has linked their account to it there. */
@Composable
fun GrokSheet(open: () -> Unit) {
    SheetTitle("Grok on this post")
    Label("Grok explains what a post is about and where that comes from. It answers on X’s own page.", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), 15.5, colors.text, height = 23f)
    Label("Grok can be wrong. Check anything important.", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp), 13.5, colors.quiet)
    Wide("Carry on in Grok", Modifier.padding(horizontal = 16.dp), quiet = true, action = open)
}
