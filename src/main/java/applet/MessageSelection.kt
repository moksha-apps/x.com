package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Use only messages still visible in this conversation. A pending local bubble owns its row. */
internal fun Talk.visible(item: Item) = item.kind == "message" && item.key.isNotBlank() &&
    item.key !in gone && parcels.none { it.token == item.token }

private fun Item.sender() = if (mine) "You" else from.ifBlank { "Sender unavailable" }

internal fun Item.details() = listOf(
    "From" to sender(), "Time" to at, "Type" to label, "Status on X" to line,
    "Attachments" to parts.size.takeIf { it > 0 }?.toString().orEmpty(),
).filter { it.second.isNotBlank() }

internal fun Live.canRead(talk: Talk) = account.shown && account.proof.value > 0 &&
    account.self != null && chats.lock.isEmpty() && talk.known && chats.current(talk)

@Composable
internal fun currentMessage(app: App, talk: Talk, key: String): Item? {
    val live = app.live ?: return null
    val proof = live.account.proof.collectAsState().value
    if (proof == 0L || !live.canRead(talk)) return null
    return talk.items.singleOrNull { it.key == key && talk.visible(it) }
}

internal fun App.messageDetails(talk: Talk, key: String) = show {
    SheetTitle("Message details")
    val item = currentMessage(this@messageDetails, talk, key)
    if (item == null) {
        Label("Message unavailable", Modifier.padding(horizontal = 24.dp), color = colors.quiet)
    } else {
        for ((name, value) in item.details()) {
            Label(name, Modifier.padding(start = 24.dp, top = 10.dp), 13, colors.quiet)
            Label(value, Modifier.padding(horizontal = 24.dp), 16, colors.strong, FontWeight.Medium)
        }
        SheetRow("Open chat on X", Icons.Globe) { reveal(talk.place, talk.name) }
    }
}

internal fun Talk.selectedText(keys: Set<String>): String? {
    val selected = items.filter { it.key in keys && visible(it) }
    if (keys.isEmpty() || selected.size != keys.size || selected.map { it.key }.toSet() != keys) return null
    val words = selected.map { edited[it.key] ?: it.words.text }
    if (words.any { it.isBlank() } || words.sumOf { it.length } + words.size > 64_000) return null
    return words.joinToString("\n")
}

/** A separate list keeps links and attachment actions out of the way while selecting text. */
internal class MessageSelection(private val talk: Talk, private val start: String) : Screen {
    override val key = "select:${talk.path}"
    override val place = talk.place

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val proof = live.account.proof.collectAsState().value
        if (proof == 0L || !live.canRead(talk)) {
            TopBar(app, "Select messages")
            if (live.chats.lock.isNotEmpty()) Locked(app, live.chats.lock)
            else Label("Messages unavailable", Modifier.padding(16.dp))
            return@Column
        }
        val rows by remember(talk) { derivedStateOf { talk.items.filter { talk.visible(it) } } }
        val scroll = remember(talk) { LazyListState(rows.indexOfFirst { it.key == start }.coerceAtLeast(0)) }
        var keys by remember(talk, proof) { mutableStateOf(setOf(start)) }
        LaunchedEffect(rows, proof) { keys = keys.intersect(rows.map { it.key }.toSet()) }
        val canCopy by remember(talk, proof) { derivedStateOf { talk.selectedText(keys) != null } }
        TopBar(app, "${keys.size} selected") {
            if (canCopy) Tap(Icons.Copy, "Copy selected text") {
                if (app.visits.top === this@MessageSelection && proof == live.account.proof.value && live.canRead(talk)) {
                    talk.selectedText(keys)?.let { app.copyWords(it); app.back() }
                }
            }
        }
        Label(if (keys.isNotEmpty() && !canCopy) "Choose fewer messages with text to copy."
            else "Copy text in conversation order. Attachments stay in the chat.",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet)
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = BarHeight + 24.dp)) {
            items(rows, { it.key }) { item ->
                val checked = item.key in keys
                Row(Modifier.fillMaxWidth().background(if (checked) colors.unread else colors.page)
                    .toggleable(checked, role = Role.Checkbox) { keys = if (it) keys + item.key else keys - item.key }
                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).border(1.dp, colors.quiet, CircleShape), Alignment.Center) {
                        if (checked) Icon(Icons.Check, colors.strong, size = 18.dp)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Label(listOf(item.sender(), item.at).filter(String::isNotBlank).joinToString(" · "), size = 13, color = colors.quiet)
                        Label((talk.edited[item.key] ?: item.words.text).ifBlank { item.label.ifBlank { "Attachment" } })
                    }
                    Tap(Icons.Info, "Message details") { app.messageDetails(talk, item.key) }
                }
                Divider()
            }
        }
    }
}
