package applet

import android.content.SharedPreferences
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Look(val label: String) {
    MOKSHA("Moksha theme"), WHITE("Classic Light"), BLACK("Classic Dark");

    fun palette(): Palette = when (this) {
        WHITE -> White
        BLACK -> Black
        MOKSHA -> MokshaLight
    }
}

internal fun initialLook(saved: String?, night: Boolean) = when (saved) {
    "DIM" -> Look.BLACK
    "SYSTEM" -> if (night) Look.BLACK else Look.WHITE
    else -> Look.entries.find { it.name == saved } ?: Look.MOKSHA
}

/** When a video in a list starts by itself. */
enum class Autoplay(val label: String) { ALWAYS("On mobile data and Wi-Fi"), WIFI("On Wi-Fi only"), NEVER("Never") }

/** The sizes of text the reader can choose from, next to the size set for the whole phone. */
val TEXT = floatArrayOf(.88f, .94f, 1f, 1.1f, 1.22f)
val TEXT_NAMES = listOf("Smallest", "Small", "Standard", "Large", "Largest")

/** How the applet looks and moves. It belongs to this phone, not to an account, so it is known before anyone signs in. */
class Appearance(private val store: SharedPreferences, night: Boolean) {
    var look by mutableStateOf(initialLook(store.read<String>("look"), night))
        private set
    /** Which of [TEXT]. */
    var text by mutableIntStateOf((store.read<Int>("text") ?: 2).coerceIn(TEXT.indices))
        private set
    var autoplay by mutableStateOf(Autoplay.entries.find { it.name == store.read<String>("autoplay") } ?: Autoplay.ALWAYS)
        private set
    /** The player goes on to the next video of the list. */
    var follows by mutableStateOf(store.read<Boolean>("follows") ?: true)
        private set

    init {
        Motion.reduced = store.read<Boolean>("calm") ?: false
        if (store.read<String>("look") in setOf("SYSTEM", "DIM")) choose(look)
    }

    fun choose(next: Look) {
        look = next
        store.edit().putString("look", next.name).apply()
    }

    fun size(next: Int) {
        text = next
        store.edit().putInt("text", next).apply()
    }

    fun play(next: Autoplay) {
        autoplay = next
        store.edit().putString("autoplay", next.name).apply()
    }

    fun follow(next: Boolean) {
        follows = next
        store.edit().putBoolean("follows", next).apply()
    }

    fun calm(next: Boolean) {
        Motion.reduced = next
        store.edit().putBoolean("calm", next).apply()
    }

    /** Small text and lines stand out more, in whichever look is chosen. */
    var clear by mutableStateOf(store.read<Boolean>("clear") ?: false)
        private set
    /** Says to describe a picture before one is added. */
    var describes by mutableStateOf(store.read<Boolean>("describes") ?: true)
        private set

    fun clear(next: Boolean) {
        clear = next
        store.edit().putBoolean("clear", next).apply()
    }

    fun describe(next: Boolean) {
        describes = next
        store.edit().putBoolean("describes", next).apply()
    }

    fun palette(of: Look = look): Palette = of.palette().let { if (clear) it.clearer() else it }
}

fun App.autoplays() = when (appearance.autoplay) {
    Autoplay.ALWAYS -> true
    Autoplay.WIFI -> !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
    Autoplay.NEVER -> false
}
