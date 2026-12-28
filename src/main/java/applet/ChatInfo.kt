package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

fun App.info(talk: Talk) = open(TalkInfoScreen(talk))
fun App.info(path: String, name: String, avatar: String) { live?.chats?.talk(path)?.let { it.introduce(name, avatar); info(it) } }

/** Who a conversation is with, and X's settings for it. */
@Stable
class TalkInfoScreen(private val talk: Talk) : Screen {
    override val key = "${talk.path}/info"
    override val place = Place("${talk.path}/info")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Conversation info") { }
        if (!live.account.shown) return@Column
        if (live.chats.lock.isNotEmpty()) {
            Locked(app, live.chats.lock)
            return@Column
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavHeight + 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(talk.avatar, 84.dp, Modifier.padding(top = 12.dp))
            Label(talk.name, Modifier.padding(top = 10.dp, start = 24.dp, end = 24.dp).semantics { heading() }, 22, colors.strong, FontWeight.Bold, 2)
            if (talk.handle.isNotEmpty()) {
                Label("@${talk.handle}", size = 15, color = colors.quiet, lines = 1)
                Pill("View profile", Modifier.padding(top = 8.dp), quiet = true) { app.person(talk.handle) }
            }
            Spacer(Modifier.height(16.dp))
            for ((label, name) in listOf("mute" to "Mute notifications", "shield" to "Block screenshots")) {
                val on = talk.settings[label]
                // X leaves out what does not fit the conversation.
                if (on == null && talk.settings.isNotEmpty()) continue
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).then(if (on == null) Modifier else Modifier.toggleable(on, role = Role.Switch) { app.set(talk, label, name, it) }).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(name, Modifier.weight(1f), 16, colors.text)
                    if (on == null) Ring(size = 20.dp) else Knob(on)
                }
            }
            SettingRow("Calls on X", Icons.Globe, detail = "Open this chat to check voice or video availability") {
                app.reveal(talk.place, talk.name)
            }
            SettingRow("Search messages and attachments", Icons.Search, detail = "Search this chat or load older messages") { app.open(ChatSearch(talk)) }
            SettingRow("Photos", Icons.Search, detail = "Find a photo and show its message") { app.open(ChatSearch(talk, ChatFilter.MEDIA)) }
            for (name in listOf("Media, links and files on X", "Disappearing messages", "Safety number", "Nickname, search and archive", "Clear or delete conversation"))
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { app.reveal(place, talk.name) }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(name, Modifier.weight(1f), 16, colors.text)
                    Label("On X", size = 14, color = colors.quiet)
                    Icon(Icons.Right, colors.quiet, Modifier.padding(start = 6.dp), 16.dp)
                }
        }
    }
}

private fun App.set(talk: Talk, id: String, name: String, on: Boolean) {
    val live = live ?: return
    val place = Place("${talk.path}/info")
    live.actions.wish("chat ${talk.path} $id", on, {}, { talk.settings[id] = it }, { live.chats.write(place, "set", id, on = it) }) { result, held ->
        talk.settings[id] = held
        if (result == Outcome.FAILED) tell("Couldn’t change “$name”") else tell("Not confirmed by X", "Check on X") { reveal(place, talk.name) }
    }
}
