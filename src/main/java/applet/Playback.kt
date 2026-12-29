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
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Plays one video at a time while that is [allowed], each one muted until the reader turns its sound on. Leaving a video keeps its position. */
@Stable
class Playback(private val context: Context, private val allowed: () -> Boolean) {
    /** What has the screen: the post of a video in a list, or the post and the number of the one in the player. */
    var current by mutableStateOf("")
        private set
    /** The first frame is drawn, so the still picture can go. */
    var drawn by mutableStateOf(false)
        private set
    var muted by mutableStateOf(true)
        private set
    /** It plays, or will once enough of it is here. */
    var going by mutableStateOf(false)
        private set
    /** It ran out of loaded video. */
    var waiting by mutableStateOf(false)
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
    /** Where it is and how long it takes, in milliseconds. */
    val at get() = if (ready) runCatching { player?.currentPosition }.getOrNull() ?: 0 else positions[spot(current)] ?: 0
    var length by mutableIntStateOf(0)
        private set
    /** Counts the starts, so that a video that failed gets a new surface when it is tried again. */
    var turn by mutableIntStateOf(0)
        private set
    private var ready = false
    private var player: MediaPlayer? = null
    private var shown: Pair<TextureView, SurfaceTexture>? = null
    /** One after the other, on a thread that ends when it has nothing left to do. */
    private val closing = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    private val positions = HashMap<String, Int>()
    private var size = 0 to 0
    private var loops = true
    /** Another view is about to take the video that plays, so losing this one does not end it. */
    private var passing = false

    /** The player goes on where the list was, and the other way round. */
    private fun spot(id: String) = if ('/' in id) id else "$id/0"

    /** Which row of which list shows it, or null when a page or the small window does. */
    var seat by mutableStateOf<Seat?>(null)
        private set

    fun want(id: String, loop: Boolean = true, seat: Seat? = null) {
        if (id == current && seat == this.seat && !failed || !allowed()) return
        stop()
        muted = true
        loops = loop
        going = true
        turn++
        current = id
        this.seat = seat
    }

    fun stop() {
        close()
        shown = null
        current = ""
        seat = null
        going = false
        failed = false
        ended = false
        passing = false
        hear()
    }

    /** The player and the small window hand one video to each other, and it plays on meanwhile. */
    fun pass() { passing = current.isNotEmpty() && !failed }

    fun repeat(on: Boolean) {
        loops = on
        runCatching { player?.isLooping = on }
    }

    private fun close(then: () -> Unit = {}) {
        val old = player
        if (old != null && ready) runCatching { positions[spot(current)] = old.currentPosition }
        // Letting go of a video takes up to 150 ms, which would show as a stop in the scrolling.
        closing.execute { old?.release(); then() }
        player = null
        ready = false
        drawn = false
        waiting = false
        length = 0
    }

    fun play() {
        if (current.isEmpty() || !allowed()) return
        going = true
        ended = false
        player?.let { if (ready) runCatching { it.start(); pace(it) } }
        hear()
    }

    fun pause() {
        if (current.isEmpty()) return
        going = false
        if (ready) runCatching { player?.pause() }
        hear()
    }

    fun seek(to: Int) {
        val within = to.coerceIn(0, maxOf(0, length))
        ended = false
        positions[spot(current)] = within
        if (ready) runCatching { player?.seekTo(within.toLong(), MediaPlayer.SEEK_CLOSEST) }
    }

    fun quicken(to: Float) {
        speed = to
        // Setting the speed of a paused video would start it.
        if (going && ready) player?.let(::pace)
    }

    private fun pace(player: MediaPlayer) { runCatching { player.playbackParams = player.playbackParams.setSpeed(if ('/' in current) speed else 1f) } }

    /** Shows the same video in another size, from the same moment. */
    fun swap(url: String) {
        val id = current
        val (view, surface) = shown ?: return
        close { view.post { if (current == id) start(id, url, view, surface) } }
    }

    fun sound(on: Boolean = muted) {
        muted = !on
        runCatching { player?.setVolume(if (on) 1f else 0f, if (on) 1f else 0f) }
        hear()
    }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause() }.build()
    /** Headphones that are pulled out must not send the sound to the speaker. */
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = pause() }
    private var heard = false

    /** Other sound on the phone stops while a video can be heard, and only then. */
    private fun hear() {
        val hears = going && !muted && current.isNotEmpty() && !failed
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
        player?.let { held ->
            if ('/' in id && shown?.second !== surface) {
                passing = false
                shown = view to surface
                runCatching {
                    held.setSurface(Surface(surface))
                    // A paused video has no next frame of its own for the new view.
                    if (ready && !going) held.seekTo(held.currentPosition.toLong(), MediaPlayer.SEEK_CLOSEST)
                }
                fill(view)
            }
            return
        }
        passing = false
        shown = view to surface
        if (!url.startsWith(VIDEOS)) { failed = true; return }
        val next = MediaPlayer()
        player = next
        failed = false
        waiting = true
        runCatching {
            if ("/tweet_video/" in url) next.setDataSource(Gif(url)) else next.setDataSource(context, Uri.parse(url))
            next.setSurface(Surface(surface))
            next.isLooping = loops
            next.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
            next.setOnVideoSizeChangedListener { _, width, height -> size = width to height; fill(view) }
            next.setOnInfoListener { _, what, _ ->
                if (player === next) when (what) {
                    MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> { drawn = true; waiting = false }
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> waiting = true
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> waiting = false
                }
                false
            }
            next.setOnErrorListener { _, _, _ -> if (player === next) fail(); true }
            next.setOnCompletionListener { if (player === next) { going = false; ended = true; hear() } }
            next.setOnPreparedListener {
                if (player !== next) return@setOnPreparedListener
                ready = true
                length = next.duration.coerceAtLeast(0)
                // From its last moment there is nothing left to see.
                positions[spot(id)]?.let { if (it < length - 1_000) next.seekTo(it.toLong(), MediaPlayer.SEEK_CLOSEST) }
                if (going) { next.start(); pace(next) } else waiting = false
                hear()
            }
            next.prepareAsync()
        }.onFailure { if (player === next) fail() }
    }

    /** In a list the still picture comes back, and the player says that it stopped. */
    private fun fail() {
        if ('/' !in current) return stop()
        close()
        failed = true
        hear()
    }

    internal fun release(id: String, surface: SurfaceTexture) {
        if (id == current && shown?.second === surface) {
            if (passing) { shown = null; runCatching { player?.setSurface(null) } } else stop()
        }
        closing.execute { surface.release() }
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
private class Gif(private val url: String) : MediaDataSource() {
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
