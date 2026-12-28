package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val accountHandle = Regex("[A-Za-z0-9_]{1,15}")

/** Account changes stay on the visible site. Only the order of the currently offered handles is local. */
internal class AccountsScreen : Screen {
    override val key = "accounts"
    override val place = Place("/account/switch")

    override fun close(live: Live) = live.feeds.drop("accountChoices")

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar(app, "Accounts")
        val self = live.account.self ?: return@Column
        if (!live.account.shown) return@Column
        val data = live.feeds.info("accountChoices").value
        val choices = remember(self.id, self.handle, data) {
            val rows = data?.takeIf { it.optString("owner") == self.id }?.optJSONArray("handles")
            val handles = if (rows == null) emptyList() else List(minOf(rows.length(), 32)) { rows.optString(it) }.filter(accountHandle::matches)
            if (handles.none { it.equals(self.handle, true) }) emptyMap()
            else handles.associateBy { ownerKey(it.lowercase()) }
        }
        val order = app.pins.accountOrder
        val keys = remember(choices, order.preference) { displayOrder(choices.keys.toList(), order.preference) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BarHeight + 16.dp)) {
            item {
                Label("Signed in as @${self.handle}", Modifier.padding(16.dp), 16, colors.strong)
                SettingRow("Switch or add an account on X", Icons.PersonAdd, detail = "Reconnect or manage accounts on X") {
                    app.reveal(place, "Accounts")
                }
                if (keys.size > 1) Label("Move accounts on this phone. Choose the account again on X to switch.",
                    Modifier.padding(16.dp), 14, colors.quiet)
                else if (data?.optString("owner") == self.id) Label("X hasn’t shown multiple accounts here. Open X to view all options.",
                    Modifier.padding(16.dp), 14, colors.quiet)
                Divider()
            }
            if (keys.size > 1) items(keys, key = { it }) { id ->
                val handle = choices.getValue(id)
                if (handle.equals(self.handle, true)) Label("@$handle · Current", Modifier.padding(16.dp), 16, colors.strong)
                else SettingRow("@$handle", detail = "Choose on X") { app.reveal(place, "Choose @$handle on X") }
                OrderButtons("@$handle", id, keys) { order.change(app, it) }
                Divider()
            }
            if (order.preference.isNotEmpty()) item {
                SettingRow("Use X’s account order") { order.change(app, emptyList()) }
            }
        }
    }
}
