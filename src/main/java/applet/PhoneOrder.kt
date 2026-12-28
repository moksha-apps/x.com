package applet

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*

/** Keep only current choices. Append new ones in the order X supplied them. */
internal fun displayOrder(current: List<String>, preference: List<String>): List<String> {
    val remaining = current.toMutableSet()
    return preference.filter { remaining.remove(it) } + remaining
}

internal fun List<String>.moved(key: String, by: Int): List<String> {
    val at = indexOf(key)
    if (at < 0 || at + by !in indices || (by != -1 && by != 1)) return this
    return toMutableList().apply { add(at + by, removeAt(at)) }
}

/** The applet alone uses this order. An empty preference follows future changes on X. */
@Stable
internal class PhoneOrder(context: Context, private val name: String) {
    private val store = context.getSharedPreferences("home", Context.MODE_PRIVATE)
    private var key = ""
    var preference by mutableStateOf(emptyList<String>())
        private set

    fun open(owner: String) {
        key = if (owner.isEmpty()) "" else "$owner.$name"
        preference = if (key.isEmpty()) emptyList() else store.getString(key, "").orEmpty().lines().filter { it.isNotEmpty() }
    }

    fun change(app: App, next: List<String>) {
        val owner = key
        val before = preference
        if (owner.isEmpty() || next == before || app.live?.account?.shown != true) return
        fun save(value: List<String>) {
            preference = value
            store.edit().putString(owner, value.joinToString("\n")).apply()
        }
        save(next)
        app.tell(if (next.isEmpty()) "Using X’s order" else "Order saved on this phone", "Undo") {
            if (key == owner && preference == next && app.live?.account?.shown == true) save(before)
        }
    }
}
