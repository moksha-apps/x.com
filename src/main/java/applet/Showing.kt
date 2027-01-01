package applet

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.util.Log
import android.view.Surface
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** How a call that ends a video went. It says what the phone answered, not what can be heard. */
enum class Call { OPEN, DONE, THREW }

/** What the player tells the screen, always on the main thread. */
interface Heard {
    fun ready(showing: Showing, length: Int)
    fun size(showing: Showing, width: Int, height: Int)
    fun info(showing: Showing, what: Int)
    fun ended(showing: Showing)
    fun at(showing: Showing, ms: Int)
    /** It can't play, or a call failed that must not. */
    fun broke(showing: Showing)
    /** Its silence is confirmed. */
    fun hushed(showing: Showing)
    /** Something is known about its release. */
    fun freed(showing: Showing)
}

/**
 * The player of one source, from its first call to its last. Every call on it runs one after the other on a thread of its
 * own, so none can hold up the screen or the player of another source.
 *
 * When sound ends, the order is volume, pause, release, with no question to the player in between. A [Watch] on another
 * thread counts one second from the moment the permission ended and does not wait for the player or the screen. It can't
 * silence a call that hangs. It only makes this one [late] and asks for its end.
 */
class Showing(private val context: Context, private val main: Handler, private val watch: Watch, private val positions: MutableMap<String, Int>,
    private val spot: String, @Volatile private var heard: Heard?) {
    // What is wanted. The main thread sets it, and the player's thread makes it so.
    @Volatile var going = true
    @Volatile var loops = true
    @Volatile var speed = 1f
    @Volatile private var loud = false
    /** Nothing more is wanted of it than its end. */
    @Volatile var over = false
        private set

    /** Sound was allowed, and since then neither silence nor the release is confirmed. */
    val voiced get() = voice.get() === this
    /** Its end took longer than a second or failed. */
    @Volatile var late = false
        private set
    /** Nothing is expected of its release any more, unless it still comes by itself. */
    @Volatile var stuck = false
        private set
    @Volatile var volume = Call.DONE
        private set
    @Volatile var pause = Call.OPEN
        private set
    @Volatile var release = Call.OPEN
        private set
    /** When the permission ended, while its silence isn't confirmed. */
    @Volatile private var since = 0L

    /** Ends when it has nothing left to do. */
    private val hand = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    // Only the player's thread knows these.
    private var player: MediaPlayer? = null
    private var window: Surface? = null
    private var ready = false
    private var started = false
    private var raised = false
    private var looped = true
    private var paced = 1f
    private var followed = false

    fun open(url: String, surface: SurfaceTexture) = must {
        if (over) return@must
        val next = MediaPlayer()
        player = next
        looped = loops
        // A new player is loud. If this fails, it never starts.
        next.setVolume(0f, 0f)
        if ("/tweet_video/" in url) next.setDataSource(Gif(url)) else next.setDataSource(context, Uri.parse(url))
        window(next, surface)
        next.isLooping = looped
        next.setOnVideoSizeChangedListener { _, width, height -> tell { size(it, width, height) } }
        next.setOnInfoListener { _, what, _ -> tell { info(it, what) }; false }
        next.setOnErrorListener { _, _, _ -> tell { broke(it) }; true }
        next.setOnCompletionListener { tell { ended(it) } }
        next.setOnPreparedListener { must { prepared(next) } }
        next.prepareAsync()
    }

    private fun prepared(next: MediaPlayer) {
        if (over) return
        ready = true
        val length = next.duration.coerceAtLeast(0)
        tell { ready(it, length) }
        // From its last moment there is nothing left to see.
        positions[spot]?.let { if (it < length - 1_000) next.seekTo(it.toLong(), MediaPlayer.SEEK_CLOSEST) }
        settle(next)
    }

    /** Makes the player what is wanted now, however many wishes came since the last time. */
    fun settle() = must { player?.let(::settle) }

    private fun settle(player: MediaPlayer) {
        if (over || !ready) return
        // The permission ends before the pause that comes with it, so a pause that is seen here never overtakes the volume.
        val goes = going
        val up = loud
        if (up != raised) {
            player.setVolume(if (up) 1f else 0f, if (up) 1f else 0f)
            raised = up
        }
        if (loops != looped) { looped = loops; player.isLooping = looped }
        if (over) return
        if (!goes) { if (started) player.pause(); started = false; return }
        if (!started) { player.start(); started = true; paced = 1f; follow() }
        // Setting the speed of a paused video would start it.
        if (speed != paced) { paced = speed; runCatching { player.playbackParams = player.playbackParams.setSpeed(paced) } }
    }

    /** It came to its end. To go on it is started anew. */
    fun rest() { going = false; hand.execute { started = false } }

    fun seek(to: Int) = must { if (!over && ready) player?.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST) }

    /** Asks where it is. The answer comes by [Heard.at]. */
    fun look() = hand.execute(::place)

    private fun place() {
        if (!over && ready) runCatching { player?.currentPosition }.getOrNull()?.let { ms -> positions[spot] = ms; tell { at(it, ms) } }
    }

    /** Twice a second while it plays, so that its end needs to ask for nothing. */
    private fun follow() {
        if (followed || over) return
        followed = true
        watch.at(System.nanoTime() + SECOND / 2) { hand.execute { followed = false; if (started) { place(); follow() } } }
    }

    /** Plays on in another view, or in none for a moment. */
    fun show(surface: SurfaceTexture?) = must {
        val player = player ?: return@must
        if (over) return@must
        window(player, surface)
        // A paused video has no next frame of its own for the new view.
        if (surface != null && ready && !started) player.seekTo(player.currentPosition.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    /** Its last window is let go once the player has the new one. */
    private fun window(player: MediaPlayer, surface: SurfaceTexture?) {
        val last = window
        window = surface?.let(::Surface)
        try { player.setSurface(window) } finally { last?.release() }
    }

    /** Runs [then] after everything that was asked of the player so far. */
    fun after(then: () -> Unit) = hand.execute(then)

    /** Allows sound. Not while an earlier permission still waits for its silence, on this screen or on one before it. */
    @Synchronized fun raise(): Boolean {
        retryDetached()
        if (over || !voice.compareAndSet(null, this)) return false
        loud = true
        settle()
        return true
    }

    /** Sound ends, and the picture goes on or [rests] with it. If that isn't confirmed within the second, the video ends. */
    @Synchronized fun hush(rests: Boolean = false) {
        if (over || !loud) return
        revoke()
        if (rests) going = false else pause = Call.DONE
        val from = since
        hand.execute {
            volume = player.tried { setVolume(0f, 0f) }
            // It is paused here and not by what is wanted, because Play may be pressed again already.
            if (rests) { pause = if (started) player.tried { pause() } else Call.DONE; if (pause == Call.DONE) started = false }
            if (!quiet || past(from)) quit() else if (!over) { raised = false; unvoice(); tell { hushed(it) } }
        }
        watch.at(from + SECOND) { if (!quiet && since == from) quit() }
    }

    /** Its silence failed or came too late. The screen hears of it, but the end doesn't wait for that. */
    private fun quit() { if (!over) tell { broke(it) }; end() }

    /** The second since [from] is over. A call can say that it is done before the watch looks. */
    private fun past(from: Long) = System.nanoTime() - from > SECOND

    private val quiet get() = volume == Call.DONE && pause == Call.DONE

    private fun unvoice() { voice.compareAndSet(this, null) }

    private fun revoke() {
        loud = false
        volume = Call.OPEN
        pause = Call.OPEN
        since = System.nanoTime()
    }

    /** Ends it. What follows here needs nobody who still waits for it. */
    @Synchronized fun end() {
        if (over) return
        // A second that already runs goes on.
        if (loud || !voiced) revoke()
        over = true
        going = false
        val from = since
        hand.execute {
            volume = player.tried { setVolume(0f, 0f) }
            pause = if (started) player.tried { pause() } else Call.DONE
            letGo(from)
        }
        await(from)
    }

    private fun letGo(from: Long) {
        release = player.tried { release() }
        if (release == Call.DONE) { player = null; unvoice(); window?.release(); window = null } else {
            stuck = true
            // It is paused at zero volume and never starts again, so it doesn't keep the sound from another one.
            if (quiet) unvoice()
        }
        if (stuck || past(from)) miss()
        tell { freed(it) }
    }

    private fun await(from: Long) = watch.at(from + SECOND) {
        if (release == Call.OPEN) { stuck = true; miss(); tell { freed(it) } }
    }

    /** Whatever is confirmed after this, it was late. */
    @Synchronized private fun miss() { if (!late) { late = true; note() } }

    /** Tries a release that failed once more. */
    fun again() {
        if (release != Call.THREW) return
        release = Call.OPEN
        stuck = false
        val from = System.nanoTime()
        hand.execute { letGo(from) }
        await(from)
    }

    private fun note() = Log.w("Playback", "A video did not end in time: volume $volume, pause $pause, release $release")

    private fun tell(what: Heard.(Showing) -> Unit) { main.post { heard?.what(this) } }

    /** Its screen is gone for good. What is left of the end goes on, and holds on to nothing of that screen. */
    fun leave() { heard = null }

    /** Does [what] on the player's thread. If that fails, the video ends. */
    private fun must(what: () -> Unit) = hand.execute { try { what() } catch (_: Exception) { if (!over) tell { broke(it) } } }

    private inline fun MediaPlayer?.tried(what: MediaPlayer.() -> Unit) = try { this?.what(); Call.DONE } catch (_: Exception) { Call.THREW }

    /** A clock that waits for no player. */
    class Watch {
        private val clock = ScheduledThreadPoolExecutor(1).apply { setKeepAliveTime(5, TimeUnit.SECONDS); allowCoreThreadTimeOut(true) }
        fun at(time: Long, then: () -> Unit) { clock.schedule(then, time - System.nanoTime(), TimeUnit.NANOSECONDS) }
    }

    companion object {
        const val SECOND = 1_000_000_000L
        /** The only one of this app that may be heard. It outlives its screen until its silence is confirmed. */
        private val voice = AtomicReference<Showing?>()

        /** A destroyed activity no longer has a list of players to clean up. Keep the sound gate until release succeeds. */
        fun retryDetached() {
            voice.get()?.takeIf { it.over && it.heard == null }?.again()
        }
    }
}
