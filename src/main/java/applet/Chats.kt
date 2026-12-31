package applet

import android.util.Base64
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.drop
import org.json.JSONArray
import org.json.JSONObject

/** One conversation in the inbox, as X writes it there. */
@Immutable
data class Thread(val key: String, val path: String, val name: String, val avatar: String, val time: String, val line: String, val unread: Boolean, val pinned: Boolean)

/** Someone X offers to write to, or found. [path] is empty when X gives no address with them. */
@Immutable
class Contact(val id: String, val name: String, val detail: String, val avatar: String, val path: String)

/** The inbox, or the requests, which X lists in the same way. */
@Stable
class Inbox(val place: Place) {
    var rows by mutableStateOf<List<Thread>>(emptyList())
    /** X's name for the choice that holds, such as "All". */
    var filter by mutableStateOf("")
    var suggested by mutableStateOf<List<Contact>>(emptyList())
    var known by mutableStateOf(false)
    /** X says that there is nothing. */
    var empty by mutableStateOf(false)
    /** It could not be read, though it is still tried. */
    var failed by mutableStateOf(false)
    /** What the reader just marked as unread or read, until X says the same. */
    val marked = mutableStateMapOf<String, Boolean>()
    /** Those being deleted. */
    val gone = mutableStateMapOf<String, Boolean>()
    val scroll = androidx.compose.foundation.lazy.LazyListState()
}

/** What X found for [words]. */
@Immutable
class Results(val words: String, val people: List<Contact>, val attempt: String = "")

/** Something with a message that is not text. [kind] is "picture", "link", "post" or "other". */
@Immutable
class Attachment(val kind: String, val id: String, val to: String, val name: String, val text: String, val image: String, val avatar: String, val ratio: Float, val video: Boolean)

@Immutable
class Reaction(val emoji: String, val count: Int, val mine: Boolean)

/** One row of a conversation. [kind] is "message", "date", "note" or "head". */
@Immutable
class Item(val key: String, val kind: String, val words: Words, val mine: Boolean, val from: String, val avatar: String, val at: String, val label: String,
           /** "pending", "sent", or anything else for a message X could not send. */
           val state: String, val line: String, val quoteName: String, val quoteText: String, val reactions: List<Reaction>, val parts: List<Attachment>,
           /** Which of the applet's own messages it came from. */
           val token: String, internal val raw: String)

/** A message on its way, until X shows it itself. [UNSURE] may have gone out, so it is never sent again. */
enum class Going { SENDING, FAILED, UNSURE }

@Stable
class Parcel(val text: String, val answers: Item?, val shots: List<Upload>, /** The [WebPage.visits] its files were chosen in. */ val visit: Int) {
    val token: String = UUID.randomUUID().toString()
    var state by mutableStateOf(Going.SENDING)
    /** Its bubble has risen from the field already. */
    internal var risen = false
}

/** One conversation, for as long as the applet may remember it. What is typed stays when the rest is forgotten, with the message it answers or changes. */
@Stable
class Talk(val path: String) {
    val place = Place(path)
    var name by mutableStateOf("")
    var avatar by mutableStateOf("")
    var handle by mutableStateOf("")
    /** Oldest first. */
    var items by mutableStateOf<List<Item>>(emptyList())
    var known by mutableStateOf(false)
    /** The beginning is here, so nothing older follows. */
    var whole by mutableStateOf(false)
    /** X says that nothing was written here yet, which is not the same as rows that are still missing. */
    var empty by mutableStateOf(false)
    /** X lets the reader write here. */
    var open by mutableStateOf(true)
    /** X's page shows the newest message too. */
    internal var low = true
    var older by mutableStateOf("")
    val parcels = mutableStateListOf<Parcel>()
    /** What the reader changed and X has not shown yet, by message. */
    val edited = mutableStateMapOf<String, String>()
    val gone = mutableStateMapOf<String, Boolean>()

    /** X's switches for it, once its details were open: "mute" and "shield". */
    val settings = mutableStateMapOf<String, Boolean>()

    internal var savedDraft by mutableStateOf<ChatDraft?>(null)
    internal var draftReady by mutableStateOf(false)
    internal var draftChange by mutableIntStateOf(0)
    var field by mutableStateOf(TextFieldValue())
    /** The photos and GIFs X's page holds for the next message. */
    val shots = mutableStateListOf<Upload>()
    var answers by mutableStateOf<Item?>(null)
    /** Something here was typed or chosen and is nowhere else. */
    internal val unsaved get() = field.text.isNotBlank() && field.text != savedDraft?.text || answers != null || shots.isNotEmpty() || parcels.isNotEmpty()

    fun introduce(name: String, avatar: String) { if (this.name.isEmpty()) { this.name = name; this.avatar = avatar } }

    internal fun forget() {
        items = emptyList()
        known = false; whole = false; empty = false; low = true; older = ""
        savedDraft = null; draftReady = false
        edited.clear(); gone.clear(); settings.clear()
    }
}

/**
 * Chat as X's own page shows it. X's page decrypts the messages and nothing else can, so they come from what it draws.
 * They stay in memory only, and go when the account is no longer proven, unless the applet itself moved the page.
 */
@Stable
class Chats(private val account: Account, val web: WebPage, private val feeds: Feeds, val actions: Actions) {
    val scope get() = account.scope
    val inbox = Inbox(Site.chat)
    val requests = Inbox(Site.requests)
    /** The page X shows in place of Chat: "recovery" asks for the passcode, any other sets Chat up. */
    var lock by mutableStateOf("")
        private set
    var results by mutableStateOf<Results?>(null)
    var people by mutableStateOf<Results?>(null)
    /** X's page stopped telling about conversations, so what stands here may be old. */
    var stale by mutableStateOf(false)
        private set
    /** A review can span several visits to X. Only its original owner may resume it. */
    internal var sharing by mutableStateOf<ShareDraft?>(null)
    private val talks = LinkedHashMap<String, Talk>(16, .75f, true)
    private var follow: Job? = null

    private val shots = object : LinkedHashMap<String, ByteArray>(16, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, ByteArray>) = size > SHOTS
    }
    /** Counts the pictures that came, so a place that waits for one looks again. */
    private var came by mutableIntStateOf(0)

    fun start() {
        if (follow != null) return
        follow = scope.launch {
            launch { feeds.watch("chat:page") { lock = it.optString("lock") } }
            launch { feeds.watch("chat:inbox", { inbox.failed = true; requests.failed = true }, ::take) }
            launch { feeds.watch("chat:people") { people = Results(it.optString("asked"), contacts(it, "people"), it.optString("attempt")) } }
            // They are read one after another, since each is joined with those before it. Of many at once only the last few count.
            val told = Channel<JSONObject>(8, BufferOverflow.DROP_OLDEST)
            launch { feeds.watch("chat:talk", { stale = true }) { stale = false; told.trySend(it) } }
            launch { for (value in told) read(value) }
            launch { feeds.watch("chat:info") { value -> value.optString("at").ifEmpty { null }?.let { at -> for (id in listOf("mute", "shield")) if (value.has(id)) talk(at).settings[id] = value.getBoolean(id) } } }
            launch { feeds.watch("chat:picture", take = ::picture) }
            // On the website the reader can put other files in their place, and nothing here would show that.
            launch { snapshotFlow { web.visits }.drop(1).collect { talks.values.forEach { it.shots.clear() } } }
            launch { snapshotFlow { account.covered }.collect { if (it) clear() } }
        }
    }

    /** The addresses of every chat that was seen in this run. */
    internal val paths get() = (inbox.rows.map { it.path } + requests.rows.map { it.path } + talks.keys).filter { it.isNotBlank() }.toSet()

    internal val loaded get() = talks.values.toList()
    internal fun current(talk: Talk) = talks[talk.path] === talk

    fun talk(path: String): Talk = talks.getOrPut(path) { Talk(path) }.also {
        // One with something unsaved in it stays, however many there are.
        while (talks.size > TALKS) talks.remove(talks.entries.firstOrNull { it.key != path && !it.value.unsaved }?.key ?: break)
    }

    /** The conversation is gone for good, with what was being written in it. */
    fun evict(path: String) { talks.remove(path)?.forget() }

    private fun take(value: JSONObject) {
        inbox.failed = false; requests.failed = false
        val box = when (value.optString("at")) { "" -> return; Site.requests.path -> requests; else -> inbox }
        box.rows = value.optJSONArray("rows").items { Thread(it.optString("k"), it.optString("path"), it.optString("name"), it.optString("avatar"), it.optString("time"), it.optString("line"), it.optBoolean("unread"), it.optBoolean("pinned")) }
        for (row in box.rows) if (box.marked[row.key] == row.unread) box.marked.remove(row.key)
        box.filter = value.optString("filter")
        box.suggested = contacts(value, "suggested")
        box.empty = value.optBoolean("empty")
        box.known = true
        val words = value.optString("searching")
        results = if (words.isEmpty()) null else Results(words, contacts(value, "found"), value.optString("attempt"))
    }

    private fun contacts(value: JSONObject, name: String) = value.optJSONArray(name).items { Contact(it.optString("id"), it.optString("name"), it.optString("detail"), it.optString("avatar"), it.optString("path")) }

    private suspend fun read(value: JSONObject) {
        val talk = talk(value.optString("at").ifEmpty { return })
        val held = talk.items
        val items = withContext(Dispatchers.Default) {
            val old = held.associateBy { it.key }
            val run = value.optJSONArray("items").items { json -> val raw = json.toString(); old[json.optString("k")]?.takeIf { it.raw == raw } ?: item(json, raw) }
            // X says that nothing is there, which is more than a list that has not come yet.
            if (run.isEmpty() && value.optBoolean("empty")) emptyList() else join(held, run, value.optBoolean("first"), value.optBoolean("last"))
        }
        // It was forgotten meanwhile.
        if (talk.items !== held || account.covered) return
        talk.items = items
        talk.name = value.optString("name").ifEmpty { talk.name }
        talk.avatar = value.optString("avatar").ifEmpty { talk.avatar }
        talk.handle = value.optString("handle").ifEmpty { talk.handle }
        talk.whole = items.firstOrNull()?.kind == "head"
        talk.low = value.optBoolean("last")
        talk.open = value.optBoolean("writes")
        talk.empty = items.isEmpty() && value.optBoolean("empty")
        if (talk.empty) { talk.known = true; talk.whole = true } else if (items.isNotEmpty()) talk.known = true
        for (item in items) if (talk.edited[item.key]?.trim() == item.words.text.trim()) talk.edited.remove(item.key)
        // Until X says that it was sent, the applet's own bubble stays, which knows what to do if it was not.
        if (talk.parcels.isNotEmpty()) { val made = items.filter { it.state == "sent" }.mapTo(HashSet()) { it.token }; talk.parcels.removeAll { it.token in made } }
    }

    /** X shows one unbroken run of rows, so what it left out in between is gone. The page's own part does the same. */
    private fun join(held: List<Item>, run: List<Item>, first: Boolean, last: Boolean): List<Item> {
        if (run.isEmpty()) return held
        val keys = run.mapTo(HashSet()) { it.key }
        val from = held.indexOfFirst { it.key in keys }
        if (from < 0) return run
        val to = held.indexOfLast { it.key in keys }
        val old = held.mapTo(HashSet()) { it.key }
        return (if (first || run.first().key !in old) emptyList() else held.take(from)) + run + (if (last || run.last().key !in old) emptyList() else held.drop(to + 1))
    }

    private fun item(json: JSONObject, raw: String): Item {
        val quote = json.optJSONObject("quote")
        return Item(json.optString("k"), json.optString("t"), Read.words(json), json.optBoolean("mine"), json.optString("from"), json.optString("avatar"), json.optString("at"), json.optString("kind"),
            json.optString("state"), json.optString("line"), quote?.optString("name").orEmpty(), quote?.optString("text").orEmpty(),
            json.optJSONArray("reactions").items { Reaction(it.optString("emoji"), it.optInt("count", 1), it.optBoolean("mine")) },
            json.optJSONArray("parts").items { Attachment(it.optString("t"), it.optString("id"), it.optString("to"), it.optString("name").ifEmpty { it.optString("alt") }, it.optString("text"), it.optString("image"), it.optString("avatar"), it.optDouble("ratio", 1.0).toFloat(), it.optBoolean("video")) },
            json.optString("token"), raw)
    }

    private fun picture(value: JSONObject) {
        val id = value.optString("id").ifEmpty { return }
        shots[id] = runCatching { Base64.decode(value.optString("data"), Base64.DEFAULT) }.getOrNull() ?: return
        came++
    }

    /** The picture of a message, just large enough to fill [width] by [height]. Null while X's page has not shown it yet. */
    suspend fun picture(id: String, width: Int, height: Int): ImageBitmap? = shots[id]?.let { bytes ->
        withContext(Dispatchers.Default) { runCatching { decode(bytes, width, height).apply { prepareToDraw() }.asImageBitmap() }.getOrNull() }
    }

    val pictures get() = came

    private fun clear() {
        for (box in listOf(inbox, requests)) { box.rows = emptyList(); box.suggested = emptyList(); box.known = false }
        results = null; people = null
        talks.values.forEach(Talk::forget)
        shots.clear()
    }

    /** Another account is signed in, or none. */
    fun forget() {
        follow?.cancel()
        follow = null
        clear()
        talks.clear()
        lock = ""
        sharing = null
        stale = false
    }

    // What the reader does

    /** Moves X's page without changing anything there. */
    suspend fun view(place: Place, what: String, id: String = "", text: String = "", current: () -> Boolean = { true }): Boolean =
        web.at(place, current) {
            ready() && current() && withContext(NonCancellable) {
                // An obsolete search cannot start a new request. A submitted one must finish its journal entry.
                actions.view("chat", "chat ${UUID.randomUUID()}", JSONObject()
                    .put("do", what).put("at", place.path).put("id", id).put("text", text), current)
            }
        } == true

    /** Closes or empties what the applet opened on X's page. If the page has moved on, nothing is left to close. */
    fun tidy(what: String, on: CoroutineScope = scope) {
        on.launch { web.here(Site.chat) { actions.view("chat", "chat ${UUID.randomUUID()}", JSONObject().put("do", what).put("at", Site.chat.path).put("id", "").put("text", "")) } }
    }

    /** X draws Chat a moment after it has moved there. */
    suspend fun ready(): Boolean {
        repeat(60) {
            if (actions.revision("chat", "chatReady here") == "1") return true
            if (lock.isNotEmpty()) return false
            delay(100)
        }
        return false
    }

    private companion object { const val TALKS = 8; const val SHOTS = 120 }
}
