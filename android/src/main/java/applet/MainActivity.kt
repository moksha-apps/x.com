package applet

import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.DebugControls
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*

/** Draws the applet, opens its session and passes on what happens to the website and the account. */
class MainActivity : ComponentActivity() {
    // Compose's own dispatcher, because the pages animate from here.
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private lateinit var app: App
    private var session: Session? = null
    /** The applet's view fills the window, so nothing shows the window's own background. */
    private var filled = false
        set(value) { field = value; back() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        val appearance = Appearance(getSharedPreferences("appearance", MODE_PRIVATE))
        app = App(this, appearance, scope)
        app.saved.open { app.visits.home.lead(it.list) }
        paint(appearance.palette(resources.configuration.night))
        val root = FrameLayout(this)
        setContentView(root)
        val screen = ComposeView(this).apply {
            // Opening the session moves this view. Its pages must survive that.
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val palette = appearance.palette(LocalConfiguration.current.night)
                val tall = app.visits.top.tall && app.live?.account?.phase == Phase.READY
                // Its own opaque background is the only one the graphics chip has to paint.
                SideEffect { setBackgroundColor(palette.page.argb()) }
                LaunchedEffect(palette, tall) { paint(palette, tall) }
                val screen = LocalDensity.current
                Themed(palette) { CompositionLocalProvider(LocalImages provides app.images, LocalDensity provides Density(screen.density, screen.fontScale * TEXT[appearance.text])) { Shell(app, ::recreate) } }
            }
        }
        root.addView(screen)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (!app.back()) finish() }
        })
        // A session that ends takes this view out of the window, so the screen that offers to start again needs it back.
        fun ended() {
            filled = false
            app.end()
            if (screen.parent == null) root.addView(screen)
        }
        scope.launch {
            try {
                val opened = Session.open(this@MainActivity, Bindings.CONFIG, Bindings.MODULE)
                session = opened
                root.removeAllViews()
                val live = app.begin(opened)
                opened.onSignal { signal -> scope.launch { react(live, signal) } }
                opened.mount(PRIMARY, root, screen, app.palette.page.argb()) { }
                filled = true
                opened.failure.collect { if (it != null) ended() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { ended() }
        }
    }

    private val Configuration.night get() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun react(live: Live, signal: SessionSignal) {
        when (signal) {
            is SessionSignal.Account -> if (!signal.verified) live.account.lost()
            is SessionSignal.Website -> {
                app.away = signal.visible
                live.account.visiting = signal.visible
                if (signal.visible) app.playback.stop()
                when (live.account.phase) {
                    Phase.READY -> { live.account.cover(); if (!signal.visible) live.web.returned() }
                    Phase.STUCK -> if (!signal.visible) live.account.retry()
                    else -> Unit
                }
            }
            else -> Unit
        }
    }

    private fun paint(palette: Palette, tall: Boolean = false) {
        app.palette = palette
        val bars = if (palette.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        enableEdgeToEdge(if (tall) SystemBarStyle.dark(0) else bars, bars)
        back()
    }

    private fun back() = window.setBackgroundDrawable(if (filled) null else ColorDrawable(app.palette.page.argb()))

    override fun onStart() {
        super.onStart()
        app.saved.check()
        val account = app.live?.account ?: return
        if (app.away) return
        // While the applet was away the page could not prove anything, which says nothing about the connection.
        if (account.phase == Phase.STUCK) account.retry() else if (account.phase == Phase.READY) scope.launch { account.prove() }
    }

    override fun onStop() {
        app.playback.stop()
        app.live?.account?.let { if (it.phase == Phase.READY) it.cover() }
        super.onStop()
    }

    override fun onDestroy() {
        app.playback.stop()
        scope.cancel()
        session?.close()
        super.onDestroy()
    }
}
