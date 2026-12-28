package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

fun App.info(talk: Talk) = open(TalkInfoScreen(talk))

/** Who a chat is with, what was shared in it, and X's settings for it. */
@Stable
class TalkInfoScreen(private val talk: Talk) : Screen {
    override val key = "${talk.path}/info"
    override val place = Place("${talk.path}/info")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val group = several(talk.path)
        TopBar(app, if (group) "Group details" else "Chat details")
        if (!live.account.shown) return@Column
        if (live.chats.lock.isNotEmpty()) return@Column Locked(app, live.chats.lock, Modifier.weight(1f).padding(bottom = NavHeight))
        val onX = { app.reveal(place, talk.name) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = NavHeight + 24.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Face(talk.name, talk.avatar, 80.dp)
                Label(talk.name, Modifier.padding(top = 12.dp).semantics { heading() }, 20, colors.strong, FontWeight.Bold, 2, TextAlign.Center)
                if (talk.handle.isNotEmpty()) Label("@${talk.handle}", Modifier.padding(top = 2.dp), 13.5, colors.quiet, lines = 1)
                if (group) Say("Edit name, photo and people", Modifier.padding(top = 4.dp), action = onX)
            }
            if (!group && talk.handle.isNotEmpty()) { Line("View profile", glyph = Icons.Person, leads = false) { app.person(talk.handle) }; Divider() }
            Line("Photos, links and files", glyph = Icons.Photo, leads = false) { app.open(SharedScreen(talk)) }
            Divider()
            Line("Search this chat", glyph = Icons.Search, leads = false) { app.open(ChatSearch(talk)) }
            Divider()
            // X leaves out what does not fit the conversation.
            val mute = talk.settings["mute"]
            val known = talk.settings.isNotEmpty()
            if (mute != null || !known) {
                Line("Mute", value = when (mute) { null -> "…"; true -> "On"; false -> "Off" }, open = if (mute == null) null else { { app.show { MuteSheet(app, talk) } } })
                Divider()
            }
            Line("Disappearing messages", out = true, open = onX)
            Divider()
            val shield = talk.settings["shield"]
            if (shield != null) { Switched("Block screenshots", "Theirs too, where the phone allows it", shield) { app.set(talk, "shield", it) } }
            Line("Background", glyph = Icons.Colour, out = true, open = onX)
            Divider()
            val person = talk.person(live.account.self?.id)
            if (group) Line("Leave group", glyph = Icons.SignOut, tint = colors.danger, out = true, open = onX)
            else if (person != null) Line("Block @${person.handle}", glyph = Icons.Block, tint = colors.danger, leads = false) { app.block(person, true) }
            Divider()
            val row = live.chats.inbox.rows.find { it.path == talk.path }
            Line("Delete chat", glyph = Icons.Trash, tint = colors.danger, leads = false, out = row == null) { if (row == null) onX() else app.delete(live.chats.inbox, row) }
            Divider()
        }
    }
}

/** X's page has one switch for this, so no hours are offered. */
@Composable
private fun MuteSheet(app: App, talk: Talk) {
    val on = talk.settings["mute"] == true
    SheetTitle("Mute this chat")
    Option("Off", !on) { app.hide(); if (on) app.set(talk, "mute", false) }
    Option("Until I turn it back on", on) { app.hide(); if (!on) app.set(talk, "mute", true) }
}

/** Changes one of X's settings of a chat. It is right to ask for one that holds already. */
internal fun App.set(talk: Talk, id: String, on: Boolean) {
    val live = live ?: return
    val place = Place("${talk.path}/info")
    val before = talk.settings[id]
    val what = if (id == "mute") (if (on) "mute" else "unmute") + " this chat" else "change this"
    live.actions.wish("chat ${talk.path} $id", on, {}, { talk.settings[id] = it }, { live.chats.write(place, "set", id, on = it) }, done = {
        if (it == Outcome.DONE && id == "mute") tell(if (on) "Chat muted" else "Chat unmuted", glyph = if (on) Icons.BellOff else Icons.Bell)
    }) { result, held ->
        // What nobody had read yet is unknown again.
        if (before == null) talk.settings.remove(id) else talk.settings[id] = held
        if (result == Outcome.FAILED) tell("Couldn’t $what") else tell("Not confirmed by X", "Check on X") { reveal(place, talk.name) }
    }
}
