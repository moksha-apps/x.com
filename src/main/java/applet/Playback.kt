package applet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

/**
 * Plays one video at a time while that is [allowed]. Leaving a video keeps its position.
 *
 * Each one is muted. Only [sound] makes it heard, which only the speaker button asks for, and only for this video in this
 * place. Whatever ends that ends the video, see [Showing], and it starts again without sound. After a video that was heard
 * nothing starts until its release is confirmed.
 */
@Stable
class Playback(private val context: Context, private val allowed: () -> Boolean) : Heard {
    /** What has the screen: the post of a video in a list, or the post and the number of the one in the player. */
    var current by mutableStateOf("")
        private set
    /** The first frame is drawn, so the still picture can go. */
    var drawn by mutableStateOf(false)
        private set
    /** No sound is allowed. */
    var muted by mutableStateOf(true)
        private set
    /**
     * A pause or the end came while it was heard, or the speaker was pressed meanwhile. The Play button may then bring the
     * sound, unless anything else happened in between. Nothing is allowed to be heard until then.
     */
    var chosen by mutableStateOf(false)
        private set
    /** What the speaker shows. */
    val sounds get() = !muted || chosen
    /** It plays, or will once enough of it is here. */
    var going by mutableStateOf(false)
        private set
    /** It ran out of loaded video. */
    var waiting by mutableStateOf(false)
        private set
    var waitingForSlot by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    /** It came to its end, and does not begin again by itself. */
    var ended by mutableStateOf(false)
        private set
    /** Words are shown for the videos that have them. It stays for the next ones. */
    var captions by mutableStateOf(false)
    /** Stays for the next videos in the player. A list always plays at 1. */
    var speed by mutableFloatStateOf(1f)
        private set
    /** Where it is and how long it takes, in milliseconds. [look] asks for the first. */
    var at by mutableIntStateOf(0)
        private set
    var length by mutableIntStateOf(0)
        private set
    /** Counts the starts, so that each one gets a view of its own. */
    var turn by mutableIntStateOf(0)
        private set
    private val main = Handler(Looper.getMainLooper())
    private val watch = Showing.Watch()
    private var showing: Showing? = null
    /** Those whose release isn't confirmed yet. */
    private val leaving = ArrayList<Showing>()
    /** The address that starts once nothing keeps it back. */
    private var next: String? = null
    private var shown: Pair<TextureView, SurfaceTexture>? = null
    /** Which player last had a surface. It is given back after that player. */
    private val surfaces = HashMap<SurfaceTexture, Showing>()
    /** Of the last videos only. */
    private val positions: MutableMap<String, Int> = Collections.synchronizedMap(object : LinkedHashMap<String, Int>(16, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Int>) = size > 200
    })
    private var size = 0 to 0
    private var loops = true
    /** Another view is about to take the video that plays, so losing this one does not end it. */
    private var passing = false
    private var passes = 0

    /** The player goes on where the list was, and the other way round. */
    private fun spot(id: String) = if ('/' in id) id else "$id/0"

    /** Which row of which list shows it, or null when a page or the small window does. */
    var seat by mutableStateOf<Seat?>(null)
        private set

    fun want(id: String, loop: Boolean = true, seat: Seat? = null) {
        if (!allowed()) return
        // A lost proof pauses what plays in a list, and there is no button there to go on.
        if (id == current && seat == this.seat && !failed) { if (seat != null && !going && !ended) play(); return }
        stop()
        loops = loop
        going = true
        turn++
        current = id
        at = positions[spot(id)] ?: 0
        this.seat = seat
    }

    /** Sound and picture end. */
    fun stop() {
        close()
        shown = null
        current = ""
        seat = null
        going = false
        failed = false
        ended = false
        passing = false
    }

    /** The screen goes for good. A player that hasn't ended yet does so alone. */
    fun leave() {
        stop()
        leaving.forEach { it.leave() }
        leaving.clear()
        hear()
    }

    /** Ends a video that can be heard, and only pauses any other. */
    fun rest() { chosen = false; if (muted) pause() else stop() }

    /**
     * The player and the small window hand one video to each other, and it plays on meanwhile. Only a [heard] one keeps its
     * sound. If the other place doesn't take it within a second, it ends.
     */
    fun pass(heard: Boolean = false) {
        if (current.isEmpty() || failed) return
        chosen = false
        if (!muted && !heard) return stop()
        passing = true
        val pass = ++passes
        main.postDelayed({ if (passing && pass == passes) stop() }, 1_000)
    }

    fun repeat(on: Boolean) {
        loops = on
        showing?.let { it.loops = on; it.settle() }
    }

    private fun close() {
        // First of all the sound.
        showing?.let { leaving += it; it.end() }
        showing = null
        next = null
        muted = true
        chosen = false
        hear()
        drawn = false
        waiting = false
        waitingForSlot = false
        length = 0
    }

    /** It goes on without sound. Says whether the person who presses Play may have the sound back, see [chosen]. */
    fun play(): Boolean {
        if (current.isEmpty() || !allowed()) return false
        // Without the focus nobody says that the headphones were pulled out.
        val back = chosen && !outlets.isNullOrEmpty() && outlets == outlets()
        chosen = false
        going = true
        ended = false
        showing?.let { it.going = true; it.settle() }
        return back
    }

    fun pause() {
        if (current.isEmpty()) return
        going = false
        if (muted) showing?.let { it.going = false; it.settle() } else still()
    }

    /** A pause ends the permission like anything else does. */
    private fun still() {
        muted = true
        // The silence first. Asking where sound comes out may take a while.
        showing?.hush(rests = true)
        choose()
        hear()
    }

    private fun choose() { chosen = true; outlets = outlets() }

    fun seek(to: Int) {
        if (length == 0) return
        val within = to.coerceIn(0, length)
        ended = false
        at = within
        positions[spot(current)] = within
        showing?.seek(within)
    }

    fun look() { showing?.look() }

    fun quicken(to: Float) {
        speed = to
        showing?.let { it.speed = pace; it.settle() }
    }

    private val pace get() = if ('/' in current) speed else 1f

    /** Shows the same video in another size, from the same moment and muted. */
    fun swap(url: String) {
        val (view, surface) = shown ?: return
        close()
        start(current, url, view, surface)
    }

    /** The speaker button. Nothing else turns sound on. */
    fun sound(on: Boolean) {
        chosen = false
        if (on == !muted || on && (current.isEmpty() || failed)) return
        if (on && !going) return choose()
        muted = !on
        if (muted) showing?.hush()
        // Other sound on the phone ends before this one begins.
        hear()
        if (!muted && showing?.raise() == false) { muted = true; hear() }
    }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        // Otherwise Android only turns a video down for a short sound, and says nothing.
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { if (it < 0) silence() }.build()
    /** Headphones that are pulled out must not send the sound to the speaker. */
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = silence() }
    private var heard = false
    /** Where sound came out when it was paused. Without an answer Play stays silent. */
    private var outlets: List<Int>? = null
    private fun outlets() = runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.id } }.getOrNull()

    /** How often something took the sound or would have taken it. A press for sound that waits meanwhile is over, see [App.speaker]. */
    var breaks = 0
        private set

    /** Something took the sound, the place or the way to end it. A video that can be heard ends. */
    fun silence() { breaks++; chosen = false; if (!muted || showing?.voiced == true) stop() }

    /** Other sound on the phone stops while a video can be heard, and until its silence is confirmed. */
    private fun hear() {
        val hears = !muted && current.isNotEmpty() && !failed || showing?.voiced == true || leaving.any { it.voiced }
        if (hears == heard) return
        heard = hears
        if (hears) {
            context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            // A phone call keeps the sound to itself.
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) sound(false)
        } else {
            context.unregisterReceiver(unplugged)
            audio.abandonAudioFocusRequest(focus)
        }
    }

    internal fun start(id: String, url: String, view: TextureView, surface: SurfaceTexture) {
        if (id != current) return
        val held = showing
        if (held != null) {
            if ('/' in id && shown?.second !== surface) {
                shown = view to surface
                surfaces[surface] = held
                held.show(surface)
                fill(view)
                passing = false
            }
            return
        }
        passing = false
        shown = view to surface
        if (!url.startsWith(VIDEOS)) { failed = true; return }
        failed = false
        waiting = true
        next = url
        Showing.retryDetached()
        leaving.forEach { it.again() }
        begin()
    }

    /** Starts what waits, unless the end of an earlier one keeps it back. */
    private fun begin() {
        val url = next ?: return
        val surface = shown?.second ?: return
        // An earlier player can still own the output or this exact surface.
        val before = leaving.filter { it.voiced || surfaces[surface] === it }
        if (before.isNotEmpty()) { if ('/' in current && before.any { it.stuck }) fail(); return }
        // Other slow releases only limit capacity. Keep the current request until freed() opens a slot.
        if (leaving.count { it.late } >= 3) {
            if (leaving.count { it.release == Call.THREW } >= 3) fail()
            else waitingForSlot = true
            return
        }
        if (waitingForSlot && !allowed()) return stop()
        waitingForSlot = false
        next = null
        val made = Showing(context, main, watch, positions, spot(current), this)
        showing = made
        surfaces[surface] = made
        made.going = going
        made.loops = loops
        made.speed = pace
        if (!muted && !made.raise()) { muted = true; hear() }
        made.open(url, surface)
    }

    /** In a list the still picture comes back, and the player says that it stopped. */
    private fun fail() {
        if ('/' !in current) return stop()
        close()
        failed = true
    }

    // What an earlier player still says changes nothing on the screen.
    override fun ready(showing: Showing, length: Int) { if (showing === this.showing) { this.length = length; if (!going) waiting = false } }
    override fun size(showing: Showing, width: Int, height: Int) { if (showing === this.showing) { size = width to height; shown?.let { fill(it.first) } } }
    override fun info(showing: Showing, what: Int) {
        if (showing === this.showing) when (what) {
            MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> { drawn = true; waiting = false }
            MediaPlayer.MEDIA_INFO_BUFFERING_START -> waiting = true
            MediaPlayer.MEDIA_INFO_BUFFERING_END -> waiting = false
        }
    }
    override fun ended(showing: Showing) { if (showing === this.showing) { showing.rest(); going = false; ended = true; if (!muted) still() } }
    override fun at(showing: Showing, ms: Int) { if (showing === this.showing) at = ms }
    override fun broke(showing: Showing) { if (showing === this.showing) fail() }
    override fun hushed(showing: Showing) = hear()
    override fun freed(showing: Showing) { if (showing.release == Call.DONE) leaving -= showing; hear(); begin() }

    internal fun release(id: String, surface: SurfaceTexture) {
        if (id == current && shown?.second === surface) {
            if (passing) { shown = null; showing?.show(null) } else stop()
        }
        surfaces.remove(surface)?.after { surface.release() } ?: surface.release()
    }

    /** The picture fills its frame and is cut at the edges, like the still picture before it. */
    internal fun fill(view: TextureView) {
        val (width, height) = size
        if (width == 0 || height == 0 || view.width == 0 || view.height == 0) return
        val scale = maxOf(view.width.toFloat() / width, view.height.toFloat() / height)
        view.setTransform(Matrix().apply { setScale(width * scale / view.width, height * scale / view.height, view.width / 2f, view.height / 2f) })
    }
}

/**
 * A GIF, which X turns into a small video. Its table of frame times (ctts) carries a flag that means nothing but makes
 * Android refuse the whole video, so the file is loaded first and the flag is cleared. The player reads it on its own
 * thread.
 */
internal class Gif(private val url: String) : MediaDataSource() {
    private val bytes by lazy {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        try { connection.inputStream.use { it.readBytes() }.also(::clear) } finally { connection.disconnect() }
    }

    private fun clear(bytes: ByteArray) {
        val table = "ctts".toByteArray()
        val pictures = "mdat".toByteArray()
        // The tables come before the pictures, whose bytes must stay as they are.
        for (at in 0 until bytes.size - 8) {
            if (bytes.has(at, table)) return bytes.fill(0, at + 5, at + 8)
            if (bytes.has(at, pictures)) return
        }
    }

    private fun ByteArray.has(at: Int, name: ByteArray) = name.indices.all { this[at + it] == name[it] }

    override fun getSize() = bytes.size.toLong()

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= bytes.size) return -1
        val count = minOf(size.toLong(), bytes.size - position).toInt()
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun close() {}
}

@Composable
fun Film(playback: Playback, id: String, url: String, modifier: Modifier) = AndroidView({ context ->
    TextureView(context).apply {
        isOpaque = false
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = playback.start(id, url, this@apply, surface)
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = playback.fill(this@apply)
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { playback.release(id, surface); return false }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }
}, modifier)
