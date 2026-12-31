package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A search result belongs to one message in one conversation, even when different chats reuse a row key. */
internal data class MessageHit(val talk: Talk, val key: String, val name: String, val at: String, val text: String) {
    fun current(): Boolean {
        if (!talk.known) return false
        val item = talk.items.singleOrNull { it.key == key && talk.visible(it) } ?: return false
        return text == (talk.edited[key] ?: item.words.text)
    }
}

/** Restrict the snapshot to chats still listed in the regular inbox. Never read an unopened chat to answer a search. */
internal fun searchableMessages(inbox: List<Thread>, loaded: List<Talk>, requests: Set<String>): List<MessageHit> {
    val chats = loaded.associateBy { it.path }
    return buildList {
        for (thread in inbox.distinctBy { it.path }) {
            if (thread.path in requests) continue
            val talk = chats[thread.path]?.takeIf { it.known } ?: continue
            val seen = hashSetOf<String>()
            for (item in talk.items.asReversed()) {
                if (!talk.visible(item) || !seen.add(item.key)) continue
                val text = talk.edited[item.key] ?: item.words.text
                if (text.isNotBlank()) add(MessageHit(talk, item.key, thread.name, item.at, text))
            }
        }
    }
}

/** Keep the query in view even for a long message. Never cut a surrogate pair. */
internal fun messageExcerpt(text: String, query: String): String {
    val match = text.indexOf(query, ignoreCase = true)
    if (match < 0) return ""
    val start = (match - 48).coerceAtLeast(0).let { if (it > 0 && text[it].isLowSurrogate()) it - 1 else it }
    val excerpt = text.substring(start).points(160)
    return (if (start > 0) "…" else "") + excerpt + if (start + excerpt.length < text.length) "…" else ""
}

@Composable
internal fun loadedMatches(live: Live, words: String, enabled: Boolean): List<MessageHit>? {
    val chats = live.chats
    val proof = live.account.proof.collectAsState().value
    if (proof == 0L || !enabled || words.isEmpty() || !live.account.open || chats.lock.isNotEmpty()) return emptyList()
    val candidates by remember(chats, proof) {
        derivedStateOf {
            searchableMessages(chats.inbox.rows.filter { it.key !in chats.inbox.gone }, chats.loaded,
                chats.requests.rows.mapTo(hashSetOf()) { it.path })
        }
    }
    val snapshot = candidates
    if (snapshot.isEmpty()) return emptyList()
    var result by remember(chats, proof, words, snapshot) { mutableStateOf<List<MessageHit>?>(null) }
    LaunchedEffect(chats, proof, words, snapshot) {
        val found = withContext(Dispatchers.Default) {
            snapshot.filter { ensureActive(); it.text.contains(words, ignoreCase = true) }
        }
        if (live.account.proof.value == proof && live.account.open && chats.lock.isEmpty()) result = found
    }
    return result
}

@Composable
internal fun MessageMatch(hit: MessageHit, query: String, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Show in the chat", role = Role.Button, onClick = open)
        .padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(hit.name, Modifier.weight(1f), 14, colors.strong, FontWeight.Bold, 1)
            Label(hit.at, Modifier.padding(start = 8.dp), 12.5, colors.quiet, lines = 1)
        }
        Label(remember(hit, query) { messageExcerpt(hit.text, query) }, Modifier.padding(top = 4.dp), 15, lines = 4)
    }
    Divider()
}
