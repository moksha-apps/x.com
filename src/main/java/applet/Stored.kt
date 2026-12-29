package applet

import android.content.Context
import android.content.SharedPreferences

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
    val appearance = open("appearance")
    val home = open("home")
    val reading = open("reading")
    val saves = open("save-preferences")
    /** See [Account]. */
    val names = open("names")
    val removed = open("removed")
}
