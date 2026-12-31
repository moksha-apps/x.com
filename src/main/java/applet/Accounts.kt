package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val accountHandle = Regex("[A-Za-z0-9_]{1,15}")

/** The handles X offers on this phone, by their stored key, in the order the reader gave them. Null while X has not said. */
@Composable
private fun offered(app: App, live: Live): Map<String, String>? {
    val self = live.account.self ?: return null
    val data = remember(live) { live.feeds.info("accountChoices") }.value
    val order = app.pins.accountOrder.preference
    return remember(self.id, self.handle, data, order) {
        val rows = data?.takeIf { it.optString("owner") == self.id }?.optJSONArray("handles") ?: return@remember null
        val handles = List(minOf(rows.length(), 32)) { rows.optString(it) }.filter(accountHandle::matches)
        val known = if (handles.none { it.equals(self.handle, true) }) mapOf(ownerKey(self.handle.lowercase()) to self.handle)
            else handles.associateBy { ownerKey(it.lowercase()) }
        displayOrder(known.keys.toList(), order).associateWith(known::getValue)
    }
}

fun App.accounts() { val live = live ?: return; if (live.account.self != null) show { AccountsSheet(this@accounts, live) } }

/** Who can be chosen. X itself makes the change, on its own page, since each account has its own sign-in there. */
@Composable
private fun ColumnScope.AccountsSheet(app: App, live: Live) {
    val self = live.account.self ?: return
    val all = offered(app, live)
    SheetTitle("Accounts")
    Who(self.name, self.handle, self.avatar, true) { app.hide() }
    for (handle in all.orEmpty().values) if (!handle.equals(self.handle, true)) {
        Divider()
        Who("@$handle", "", "", false) { app.reveal(Site.accounts, "Choose @$handle") }
    }
    Divider()
    SheetRow("Add another account", Icons.Plus) { app.reveal(Site.accounts, "Add an account") }
    SheetRow("Manage accounts", Icons.Settings) { app.open(AccountsScreen()) }
    Label("Each account keeps its own sign-in, drafts and settings inside the X applet.", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), 13, colors.quiet)
}

@Composable
private fun Who(name: String, handle: String, picture: String, current: Boolean, modifier: Modifier = Modifier, end: (@Composable () -> Unit)? = null, open: () -> Unit) =
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (picture.isNotEmpty()) Avatar(picture, 42.dp)
        else Box(Modifier.size(42.dp).background(colors.soft, CircleShape).border(1.dp, colors.line, CircleShape), Alignment.Center) { Icon(Icons.Person, colors.quiet, size = 21.dp) }
        Column(Modifier.weight(1f)) {
            Label(name, size = 15, color = colors.strong, weight = FontWeight.Medium, lines = 2)
            if (handle.isNotEmpty()) Label("@$handle" + if (current && end != null) " · in use" else "", size = 13.5, color = colors.quiet, lines = 1)
        }
        if (end != null) end() else if (current) Icon(Icons.Check, colors.link, size = 20.dp, label = "In use")
    }

/** Account changes stay on the visible site. Only the order of the currently offered handles is local. */
internal class AccountsScreen : Screen {
    override val heading get() = "Manage accounts"
    override val key = "accounts"
    override val place = Site.accounts
    private val scroll = LazyListState()

    override fun close(live: Live) = live.feeds.drop("accountChoices")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Manage accounts")
        val self = live.account.self ?: return@Column
        if (!live.account.here) return@Column
        val all = offered(app, live)
        val order = app.pins.accountOrder
        val keys = all.orEmpty().keys.toList()
        val moves = remember(order) { Reorder(scroll) { order.change(app, it) } }
        LaunchedEffect(keys) { if (moves.held == null) moves.order = keys }
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = NavHeight + 24.dp)) {
            item("eyebrow") { Eyebrow("On this phone") }
            if (all == null) item("self") { Who(self.name, self.handle, self.avatar, true, end = {}) { app.person(self.author) }; Divider() }
            else items(moves.order.filter { it in all }, { it }) { id ->
                val handle = all.getValue(id)
                val mine = handle.equals(self.handle, true)
                Column(settling().then(Modifier.lifted(moves, id)).background(colors.page)) {
                    Who(if (mine) self.name else "@$handle", if (mine) self.handle else "", if (mine) self.avatar else "", mine, end = {
                        if (all.size > 1) Handle(moves, id, "@$handle")
                        Tap(Icons.More, "Options for @$handle") { app.show { Choices(app, handle, mine) } }
                    }) { if (mine) app.person(self.author) else app.reveal(place, "Choose @$handle") }
                    Divider()
                }
            }
            item("add") { SheetRow("Add another account", Icons.Plus) { app.reveal(place, "Add an account") } }
            if (order.preference.isNotEmpty()) item("reset") { SheetRow("Use X’s order", Icons.Sort) { order.change(app, emptyList()) } }
            item("rules") {
                // Neither is a switch, because the applet takes no links from other apps and sends no notifications of its own.
                Eyebrow("When you switch")
                Label("Links here open with the account that’s in use. The Alerts tab shows only that account. Drafts and saved posts wait for the account they belong to.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14.5, colors.calm)
            }
            item("about") {
                Label("X keeps the accounts and their sign-ins on its own page. Choosing, adding or signing out happens there.", Modifier.padding(16.dp), 13, colors.quiet)
            }
        }
    }

    @Composable
    private fun ColumnScope.Choices(app: App, handle: String, mine: Boolean) {
        SheetTitle("@$handle")
        if (mine) SheetRow("Notifications", Icons.Bell) { app.reveal(Place("/settings/notifications"), "Notifications") }
        else SheetRow("Switch to this account", Icons.Switch) { app.reveal(place, "Choose @$handle") }
        SheetRow("Sign in again", Icons.Reload) { app.reveal(place, "Accounts") }
        if (mine) {
            SheetRow("Sign out", Icons.SignOut) { app.signOut() }
            SheetRow("Remove from this phone", Icons.Trash, colors.danger) { app.removeAccount() }
        }
    }
}

/** Everything the question before a removal names, as it was at one moment. */
private data class Belongings(val tokens: Set<String>, val drafts: Records.Tally, val chat: ChatDrafts.Tally, val searches: Recents.Tally,
    val saves: Map<String, Map<String, String>>, val lost: Int, val posts: Int, val folders: Int, val revision: Long)

/**
 * Deletes what the applet keeps for the account and then opens X's own page to sign out. The question comes once it is
 * known what there is to lose, and the deletion runs only from that answer, never from anything stored.
 */
private fun App.removeAccount() {
    val live = live ?: return
    val self = live.account.self ?: return
    val handle = self.handle
    hide()
    fun mine() = this.live === live && live.account.here && live.account.self?.id == self.id
    fun busy() = live.library.restoring || live.bookmarks.open || live.transfer.running || live.drafts.list.any { it.stage == Stage.SENDING }
    scope.launch {
        live.library.open()
        if (live.library.shelf != Shelf.READY) return@launch tell("Your saved posts couldn’t be opened, so nothing was removed")
        if (live.drafts.unread) return@launch tell("Your drafts couldn’t be opened, so nothing was removed")
        if (busy()) return@launch tell("Finish what is being sent or saved first")
        val paths = live.chats.paths
        /** Every store that the question names, read in one go. Null as soon as one of them can't be read. */
        suspend fun counted(): Belongings? {
            live.library.open()
            if (!live.library.recount() || live.drafts.unread) return null
            return Belongings(live.drafts.list.map { it.token }.toSet(), live.drafts.count() ?: return null, live.chatDrafts.count(self.id, paths) ?: return null,
                live.recents.count() ?: return null, live.bookmarks.stamp() ?: return null, live.bookmarks.unread, live.library.count, live.library.folders.size, live.library.revision)
        }
        val held = counted() ?: return@launch tell("What is kept here couldn’t be counted, so nothing was removed")
        if (!mine()) return@launch
        val (chat, searches) = held.chat to held.searches
        fun many(count: Int, one: String, more: String) = if (count == 1) "1 $one" else "$count $more"
        val going = listOfNotNull(many((held.tokens + held.drafts.tokens).size, "draft", "drafts"),
            "some draft storage that can’t be read".takeIf { held.drafts.broken > 0 },
            "${posts(held.posts).lowercase()} saved with this account", many(chat.ours, "saved chat text", "saved chat texts"),
            many(held.lost, "unfinished save that can’t be read", "unfinished saves that can’t be read").takeIf { held.lost > 0 },
            many(held.folders, "category", "categories").takeIf { held.folders > 0 }, many(searches.recent, "recent search", "recent searches"), many(searches.saved, "saved search", "saved searches"))
        val stays = if (chat.unnamed == 0) "" else if (chat.unnamed == 1) " 1 old chat text doesn’t say whose it is, so it stays." else " ${chat.unnamed} old chat texts don’t say whose they are, so they stay."
        val missed = if (held.drafts.sure) "" else " $MISSED Those stay."
        ask("Remove @$handle?", "Deleted from this phone now: ${going.dropLast(1).joinToString(", ")} and ${going.last()}.$missed$stays If any of this changes before you press Remove, nothing is deleted. After that X’s sign-out page opens. ${Site.LEAVES}", "Remove") {
            if (mine()) scope.launch {
                if (!live.account.prove() || !mine()) return@launch tell("Check your account first. Nothing was removed.")
                if (counted() != held) return@launch tell("What is kept here changed in the meantime, so nothing was removed")
                if (busy()) return@launch tell("Finish what is being sent or saved first")
                // The phone may stop at any moment from here on, so what begins now is on its disk first.
                if (!live.account.removing(self.id)) { live.account.spare(self.id); return@launch tell("This phone couldn’t write down the removal, so nothing was removed") }
                if (!mine()) { live.account.spare(self.id); return@launch tell("Check your account first. Nothing was removed.") }
                // One store after the other, each only if it is still what the question named. The first that isn't stops the rest.
                var refused = false
                val error = said {
                    try { live.library.erase(held.revision) } catch (e: LibraryError) { refused = e.code == "REVISION_CONFLICT"; throw e }
                    live.library.open()
                }
                if (refused) { live.account.spare(self.id); return@launch tell("Your saved posts changed in the meantime, so nothing was removed") }
                suspend fun cleared(run: suspend () -> Boolean) = try { run() } catch (stop: kotlinx.coroutines.CancellationException) { throw stop } catch (_: Exception) { false }
                val steps = listOf<Pair<String, suspend () -> Boolean>>(
                    "saved posts" to { error.isEmpty() && live.library.shelf == Shelf.READY && live.library.count == 0 },
                    "drafts" to { live.drafts.erase(held.drafts) },
                    "chat text" to { live.chatDrafts.erase(self.id, paths, chat.files) },
                    "searches" to { live.recents.erase(searches.revisions) },
                    "unfinished saves" to { live.bookmarks.erase(held.saves) })
                val left = steps.dropWhile { cleared(it.second) }.map { it.first }
                if (left.isNotEmpty()) live.account.unsettle()
                if (left.isNotEmpty()) return@launch notice(if (left.size == steps.size) "Not removed" else "Only partly removed",
                    "The removal stopped because something changed or couldn’t be deleted. Still on this phone, at least in part: ${left.joinToString(", ")}." +
                        (if (left.size == steps.size) "" else " The rest is deleted.") + " X still has you signed in. To try again, choose to keep using the account first.")
                live.account.remove(self.id)
                leaveX()
            }
        }
    }
}

/**
 * The account was removed here before, or nobody can tell, and X has it signed in. Only the reader says what happens now, so
 * this stands in place of every page until they use it again or X has signed it out. Coming back from X without that changes nothing.
 */
@Composable
internal fun Removed(app: App, account: Account) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    val person = account.asked
    val unsure = person != null && account.removed(person.id) != true
    var busy by remember { mutableStateOf(false) }
    // It names somebody, so it waits for the proof like everything else.
    if (person == null) Message("Checking your account", if (account.late) "X is slow to answer. This goes on by itself." else "", art = Art.SHUT)
    else Message(if (unsure) "Keep using @${person.handle}?" else "You removed @${person.handle}",
        (if (person != null && account.unfinished(person.id)) "Its removal from this phone began but may not have finished, so some of it may still be here."
        else if (unsure) "The list of accounts you removed here can’t be read, so this may be one of them." else "What the applet kept for it was deleted then.") + " X has it signed in here now. ${Site.LEAVES}",
        "Sign out on X", art = Art.SHUT, more = {
            Pill("Keep using it", quiet = true, height = 46.dp) {
                if (!busy) {
                    busy = true
                    app.scope.launch {
                        try { if (!account.keep(person)) app.say("X couldn’t confirm your account. Try again.") } finally { busy = false }
                    }
                }
            }
        }) { if (!busy) app.leaveX() }
}

/** Leaves the account on X's own page. What was kept here waits for the next sign-in. */
fun App.signOut() {
    val handle = live?.account?.self?.handle ?: return
    ask("Sign out @$handle?", "${Site.LEAVES} Drafts and saved posts stay on this phone, ready for next time.", "Sign out") { reveal(Place("/logout"), "Sign out") }
}
