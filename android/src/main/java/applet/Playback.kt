package applet

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.Executors

/** Plays one video at a time, muted until the reader turns the sound on. Leaving a video keeps its position. */
@Stable
class Playback(private val context: Context) {
    /** The post whose video has the screen. */
    var current by mutableStateOf("")
        private set
    /** The first frame is drawn, so the still picture can go. */
    var drawn by mutableStateOf(false)
        private set
    var muted by mutableStateOf(true)
        private set
    private var player: MediaPlayer? = null
    private val closing = Executors.newSingleThreadExecutor()
    private var positions = HashMap<String, Int>()
    private var size = 0 to 0

    fun want(id: String) {
        if (id == current) return
        stop()
        current = id
    }

    fun stop() {
        player?.let { old ->
            runCatching { positions[current] = old.currentPosition }
            // Letting go of a video takes up to 150 ms, which would show as a stop in the scrolling.
            closing.execute { old.release() }
        }
        player = null
        drawn = false
        current = ""
    }

    fun sound() {
        muted = !muted
        val level = if (muted) 0f else 1f
        runCatching { player?.setVolume(level, level) }
    }

    internal fun start(id: String, url: String, view: TextureView, surface: SurfaceTexture) {
        if (id != current || player != null || !url.startsWith("https://video.twimg.com/")) return
        val next = MediaPlayer()
        player = next
        runCatching {
            next.setDataSource(context, Uri.parse(url))
            next.setSurface(Surface(surface))
            next.isLooping = true
            next.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
            next.setOnVideoSizeChangedListener { _, width, height -> size = width to height; fill(view) }
            next.setOnInfoListener { _, what, _ -> if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && player === next) drawn = true; false }
            next.setOnErrorListener { _, _, _ -> if (player === next) stop(); true }
            next.setOnPreparedListener {
                if (player === next) { positions[id]?.let(next::seekTo); next.start() }
            }
            next.prepareAsync()
        }.onFailure { if (player === next) stop() }
    }

    internal fun release(id: String, surface: SurfaceTexture) {
        if (id == current) stop()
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
