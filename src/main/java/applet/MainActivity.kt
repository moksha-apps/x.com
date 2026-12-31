package applet

import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.DebugControls
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.selects.select

/** Draws the applet, opens its session and passes on what happens to the website and the account. */
class MainActivity : ComponentActivity() {
    // Compose's own dispatcher, because the pages animate from here.
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    /** Made once the settings are read. Android can start, pause and end this Activity before that. */
    private lateinit var app: App
    private val ready get() = ::app.isInitialized
    private var pendingRestore: Pair<String, CoroutineScope>? = null
    private val openBackup = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val (owner, accountScope) = pendingRestore ?: return@registerForActivityResult
        pendingRestore = null
        val live = app.live ?: return@registerForActivityResult
        if (uri?.scheme != "content" || live.account.scope !== accountScope || live.account.self?.id != owner)
            return@registerForActivityResult
        accountScope.launch {
            if (live.account.prove() && live.account.open && owner == live.account.self?.id)
                restoreBackup(app, live, uri)
            else app.tell("Check your account before restoring again")
        }
    }

    fun chooseBackup(live: Live) {
        val owner = live.account.self?.id ?: return
        if (!live.account.open) return
        pendingRestore = owner to live.account.scope
        try { openBackup.launch(arrayOf("application/json")) }
        catch (_: android.content.ActivityNotFoundException) {
            pendingRestore = null
            app.tell("No file picker available")
        }
    }

    private var pendingExport: ExportRequest? = null
    private val createDocument = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val request = pendingExport ?: return@registerForActivityResult
        pendingExport = null
        val uri = result.data?.data ?: return@registerForActivityResult
        if (result.resultCode != RESULT_OK || uri.scheme != "content") return@registerForActivityResult
        val live = app.live ?: return@registerForActivityResult
        if (request.owner != live.account.self?.id || request.scope !== live.account.scope) return@registerForActivityResult
        request.scope.launch {
            if (live.account.prove() && live.account.open && request.owner == live.account.self?.id)
                request.write(app, live.library, uri)
            else app.tell("Check your account before exporting again")
        }
    }

    fun export(request: ExportRequest) {
        val intent = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType(request.format.mime)
            .putExtra(android.content.Intent.EXTRA_TITLE, "saved-posts." + request.format.extension)
        pendingExport = request
        try { createDocument.launch(intent) }
        catch (_: android.content.ActivityNotFoundException) {
            pendingExport = null
            app.tell("No file picker available")
        }
    }
    private class CodeRequest(val owner: String, val scope: CoroutineScope, val screen: CodeScreen)
    private var codeRequest: CodeRequest? = null
    private val pickCode = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val request = codeRequest ?: return@registerForActivityResult
        codeRequest = null
        if (!ready || uri == null) return@registerForActivityResult
        val live = app.live ?: return@registerForActivityResult
        if (request.scope === live.account.scope && request.owner == live.account.self?.id && app.visits.top === request.screen)
            request.screen.scan(app, live, request.owner, uri)
    }

    internal fun chooseCode(live: Live, screen: CodeScreen) {
        val owner = live.account.self?.id ?: return
        if (codeRequest != null || !live.account.open || app.visits.top !== screen || app.live !== live) return
        codeRequest = CodeRequest(owner, live.account.scope, screen)
        try {
            pickCode.launch(arrayOf("image/png"))
        } catch (_: android.content.ActivityNotFoundException) {
            codeRequest = null
            app.tell("No image picker available")
        } catch (_: SecurityException) {
            codeRequest = null
            app.tell("Your phone didn’t allow access to the image picker")
        }
    }

    private var session: Session? = null
    private var resumed = false
    /** The applet's view fills the window, so nothing shows the window's own background. */
    private var filled = false
        set(value) { field = value; back() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        enableEdgeToEdge()
        val root = FrameLayout(this)
        setContentView(root)
        // The window keeps its own plain background until the settings are read, which says how all the rest looks.
        scope.launch { start(root, settings(root)) }
    }

    /**
     * Nothing of the applet is made without the settings, because their place would be taken by what it stores next. When
     * they can't be read, or not soon, the reader is told and may try again.
     */
    private suspend fun settings(root: FrameLayout): Choices {
        var reading: Deferred<Result<Choices>>? = null
        while (true) {
            // Nothing ends a read that hangs, so no second one is put beside it. It still counts whenever it is done.
            val now = reading?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) { runCatching { Choices(applicationContext) } }.also { reading = it }
            val soon = withTimeoutOrNull(PATIENCE) { now.await() }
            soon?.getOrNull()?.let { return it }
            val again = CompletableDeferred<Unit>()
            val notice = notice(soon == null) { again.complete(Unit) }
            root.addView(notice)
            try {
                select { again.onAwait { null }; if (soon == null) now.onAwait { it.getOrNull() } }?.let { return it }
            } finally { root.removeView(notice) }
        }
    }

    private fun notice(slow: Boolean, again: () -> Unit) = ComposeView(this).apply {
        setContent {
            Themed(initialLook("SYSTEM", resources.configuration.night).palette()) {
                Box(Modifier.fillMaxSize().background(colors.page).systemBarsPadding(), Alignment.CenterStart) {
                    if (slow) Blank("Still reading your settings", "X opens by itself as soon as they are read.", action = "Try again", art = null, glyph = Icons.Reload, run = again)
                    else Blank("Couldn’t read your settings", "Nothing on this phone was changed. If trying again doesn’t help, close X and open it again.", action = "Try again", art = null, glyph = Icons.Reload, run = again)
                }
            }
        }
    }

    private fun start(root: FrameLayout, choices: Choices) {
        val appearance = Appearance(choices.appearance, resources.configuration.night)
        app = App(this, choices, appearance, scope)
        app.saved.open()
        ahead()
        paint(appearance.palette())
        val screen = Glass(this, app.touches) {
            val palette = appearance.palette()
            val tall = app.visits.top.tall && app.live?.account?.phase == Phase.READY
            val view = LocalView.current.parent as android.view.View
            // Its own opaque background is the only one the graphics chip has to paint.
            SideEffect { view.setBackgroundColor(palette.page.argb()) }
            LaunchedEffect(palette, tall) { paint(palette, tall) }
            val screen = LocalDensity.current
            Themed(palette) { CompositionLocalProvider(LocalImages provides app.images, LocalDensity provides Density(screen.density, screen.fontScale * TEXT[appearance.text])) { Shell(app, ::recreate) } }
        }
        // Opening the session moves this view. Its pages must survive that.
        screen.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        root.addView(screen)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) = app.touches.reach()
            override fun handleOnBackProgressed(backEvent: BackEventCompat) = app.pull(if (app.touches.reaches(false)) backEvent.progress else 0f)
            override fun handleOnBackCancelled() { app.touches.reaches(true); app.pull(0f) }
            // What the swipe began on may be gone. It then closes nothing, and the next one counts.
            override fun handleOnBackPressed() { if (!app.touches.reaches(true)) app.pull(0f) else if (!app.back()) { if (app.apart) moveTaskToBack(true) else finish() } }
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
                if (signal.visible) { live.account.visiting = true; app.playback.stop() }
                when (live.account.phase) {
                    // On X's own account pages the person may become somebody else or leave. Anywhere else what they see here waits for them.
                    Phase.READY -> if (!signal.visible) live.web.returned() else if (live.web.risky) live.account.cover() else live.account.lost()
                    Phase.ASKED -> if (!signal.visible) live.web.returned() else live.account.lost()
                    // Whoever was held back or could not be reached may be somebody else by now.
                    Phase.STUCK, Phase.LOCKED -> if (!signal.visible) live.web.returned()
                    else -> if (!signal.visible) live.account.back()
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
        Motion.read(this)
        if (!ready) return
        app.saved.check()
        app.live?.account?.wake()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (ready) { app.turning.front(true); ahead() }
    }

    override fun onPause() {
        resumed = false
        if (ready) { ahead(); app.hold(); app.turning.front(false) }
        super.onPause()
    }

    /** A panel of the phone or a window over this one takes the focus, often without any pause. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (ready) ahead()
    }

    private fun ahead() = app.ahead(resumed && hasWindowFocus())

    override fun onStop() {
        // A keyboard can still hand over its last word after the pause.
        if (ready) {
            app.hold()
            app.playback.stop()
            app.waits.drop()
            app.live?.account?.sleep()
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (ready) app.playback.leave()
        scope.cancel()
        session?.close()
        super.onDestroy()
    }

    /** How long the settings may take before the reader hears of it. */
    private companion object { const val PATIENCE = 4_000L }
}
