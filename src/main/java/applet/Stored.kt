package applet

import android.content.Context
import android.content.SharedPreferences
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File

/**
 * One file of settings, read once. Making this one reads the file, so that has to happen away from the screen. From then on
 * every value comes from [values], which nobody changes: a change puts a new one in its place.
 *
 * Android's own readers throw at a value of another type, and one such value would then stop the start. Here it counts as
 * missing, stays as it is, and every other key still counts.
 */
class Stored(private val file: SharedPreferences) {
    @Volatile var values: Map<String, *> = file.all
        private set
    // Another window of the applet writes to the same file. Android holds on to this only as long as somebody else does.
    private val watch = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> values = file.all }

    init { file.registerOnSharedPreferenceChangeListener(watch) }

    /** What is stored under [key], or null when nothing is, or something of another type. */
    inline fun <reified T : Any> read(key: String): T? = values[key] as? T

    /** The words in a stored set. Anything else in it is passed over. */
    fun words(key: String): Set<String> = read<Set<*>>(key).orEmpty().filterIsInstance<String>().toSet()

    /** Something of another type stands under [key]. Only a choice of the reader takes its place, never what X's page says. */
    inline fun <reified T : Any> odd(key: String) = key in this && read<T>(key) == null

    operator fun contains(key: String) = key in values

    fun edit(change: SharedPreferences.Editor.() -> Unit) {
        file.edit().apply(change).apply()
        values = file.all
    }
}

/** Every file of settings. Make it away from the screen, before anything is drawn from it. */
class Choices(context: Context) {
    private val app = context.applicationContext
    private fun open(name: String) = Stored(app.getSharedPreferences(name, Context.MODE_PRIVATE))

    /**
     * Android gives back nothing at all for a damaged file, just as for one that was never written, and the next change
     * then takes its place. The file itself tells the two apart: one with anything in it was written, and could not be
     * understood. What it says stays unread otherwise.
     */
    private fun damaged(name: String, read: Stored): Boolean {
        if (read.values.isNotEmpty()) return false
        val file = File(app.dataDir, "shared_prefs/$name.xml")
        return try {
            file.exists() && file.inputStream().use { input ->
                val parser = Xml.newPullParser().apply { setInput(input, null) }
                parser.nextTag()
                var other = parser.name != "map"
                while (parser.next() != XmlPullParser.END_DOCUMENT) if (parser.eventType == XmlPullParser.START_TAG) other = true
                other
            }
        } catch (_: Exception) { true }
    }

    val appearance = open("appearance")
    val home = open("home")
    val reading = open("reading")
    val saves = open("save-preferences")
    /** See [Account]. */
    val names = open("names")
    val removals = open("removed").let { first -> open("removals").let { second -> Removals(first, damaged("removed", first), second, damaged("removals", second)) } }
}

/**
 * Accounts the reader removed here while X may still have them signed in. It only makes the applet ask again. Nothing is
 * ever deleted because of what stands here.
 *
 * It is written in two files, so that one of them still answers when the other can't be read. A damaged one is never
 * written over. When neither tells everything, no account counts as one that was not removed until the reader says so.
 */
class Removals(private val first: Stored, private val broken: Boolean, private val second: Stored, private val torn: Boolean) {
    /** Said in this run, for when neither file can be written. */
    private val said = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    /** An earlier version wrote only the first file, so the second counts alone only from when it was given all of that. */
    private val lost get() = broken && (torn || second.read<Boolean>(ALL) != true)

    /** Whether the account under [key] was removed here. Null when nobody can tell. */
    fun of(key: String): Boolean? = said[key] ?: when {
        listOf(first, second).any { key in it && it.read<Boolean>(key) != false } -> true
        lost && second.read<Boolean>(key) != false -> null
        else -> false
    }

    fun add(key: String) { said[key] = true; change { putLong(key, System.currentTimeMillis()) } }

    /** The reader goes on with the account, or has left it on X too. */
    fun drop(key: String) { said[key] = false; val lost = lost; change { if (lost) putBoolean(key, false) else remove(key) } }

    private fun change(write: SharedPreferences.Editor.() -> Unit) {
        val whole = !lost
        if (!torn) second.edit {
            if (whole && !broken && second.read<Boolean>(ALL) != true) { first.values.keys.forEach { putLong(it, first.read<Long>(it) ?: 0) }; putBoolean(ALL, true) }
            write()
        }
        if (!broken) first.edit(write)
    }

    private companion object { const val ALL = "all" }
}
