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

private val accountHandle = Regex("[A-Za-z0-9_]{1,15}")
private val switching = Place("/account/switch")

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
        Who("@$handle", "", "", false) { app.reveal(switching, "Choose @$handle") }
    }
    Divider()
    SheetRow("Add another account", Icons.Plus) { app.reveal(switching, "Add an account") }
    Divider()
    SheetRow("Manage accounts", Icons.Settings) { app.open(AccountsScreen()) }
    Divider()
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
    override val key = "accounts"
    override val place = switching
    private val scroll = LazyListState()

    override fun close(live: Live) = live.feeds.drop("accountChoices")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(app, "Manage accounts")
        val self = live.account.self ?: return@Column
        if (!live.account.shown) return@Column
        val all = offered(app, live)
        val order = app.pins.accountOrder
        val keys = all.orEmpty().keys.toList()
        val moves = remember(order) { Reorder(scroll) { order.change(app, it) } }
        LaunchedEffect(keys) { if (moves.held == null) moves.order = keys }
        LazyColumn(Modifier.fillMaxSize(), scroll, PaddingValues(bottom = NavHeight + 24.dp)) {
            item("eyebrow") { Eyebrow("On this phone") }
            if (all == null) item("self") { Who(self.name, self.handle, self.avatar, true, end = {}) { app.person(self.handle) }; Divider() }
            else items(moves.order.filter { it in all }, { it }) { id ->
                val handle = all.getValue(id)
                val mine = handle.equals(self.handle, true)
                Column(Modifier.animateItem().then(Modifier.lifted(moves, id)).background(colors.page)) {
                    Who(if (mine) self.name else "@$handle", if (mine) self.handle else "", if (mine) self.avatar else "", mine, end = {
                        if (all.size > 1) Handle(moves, id, "@$handle")
                        Tap(Icons.More, "Options for @$handle") { app.show { Choices(app, handle, mine) } }
                    }) { if (mine) app.person(handle) else app.reveal(place, "Choose @$handle") }
                    Divider()
                }
            }
            item("add") { SheetRow("Add another account", Icons.Plus) { app.reveal(place, "Add an account") }; Divider() }
            if (order.preference.isNotEmpty()) item("reset") { SheetRow("Use X’s order", Icons.Sort) { order.change(app, emptyList()) }; Divider() }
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
        Divider()
        SheetRow("Sign in again", Icons.Reload) { app.reveal(place, "Accounts") }
        if (mine) { Divider(); SheetRow("Sign out", Icons.SignOut, colors.danger) { app.signOut() } }
    }
}

/** Leaves the account on X's own page. What was kept here waits for the next sign-in. */
fun App.signOut() {
    val handle = live?.account?.self?.handle ?: return
    ask("Sign out @$handle?", "Drafts and saved posts stay on this phone, ready for next time.", "Sign out") { reveal(Place("/logout"), "Sign out") }
}
