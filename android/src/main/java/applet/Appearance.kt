package applet

import android.content.SharedPreferences
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Look(val label: String) {
    SYSTEM("Use device settings"), WHITE("White"), BLACK("Black"), DIM("Dim"), MOKSHA("moksha-light-theme");

    fun palette(night: Boolean): Palette = when (this) {
        SYSTEM -> if (night) Black else White
        WHITE -> White
        BLACK -> Black
        DIM -> Dim
        MOKSHA -> MokshaLight
    }
}

/** When a video in a list starts by itself. */
enum class Autoplay(val label: String) { ALWAYS("Mobile data & Wi-Fi"), WIFI("Wi-Fi only"), NEVER("Never") }

/** The sizes of text the reader can choose from, next to the size set for the whole phone. */
val TEXT = floatArrayOf(.88f, .94f, 1f, 1.1f, 1.22f)

/** How the applet looks and moves. It belongs to this phone, not to an account, so it is known before anyone signs in. */
class Appearance(private val store: SharedPreferences) {
    var look by mutableStateOf(Look.entries.find { it.name == store.getString("look", null) } ?: Look.SYSTEM)
        private set
    /** Which of [TEXT]. */
    var text by mutableIntStateOf(store.getInt("text", 2).coerceIn(TEXT.indices))
        private set
    var autoplay by mutableStateOf(Autoplay.entries.find { it.name == store.getString("autoplay", null) } ?: Autoplay.ALWAYS)
        private set

    init { Motion.calm = store.getBoolean("calm", false) }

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

    fun calm(next: Boolean) {
        Motion.calm = next
        store.edit().putBoolean("calm", next).apply()
    }

    fun palette(night: Boolean): Palette = look.palette(night)
}

fun App.autoplays() = when (appearance.autoplay) {
    Autoplay.ALWAYS -> true
    Autoplay.WIFI -> !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
    Autoplay.NEVER -> false
}
