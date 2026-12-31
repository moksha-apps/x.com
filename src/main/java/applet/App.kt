package applet

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.Session
import computer.nirvana.moksha.sdk.PageDemand
import computer.nirvana.moksha.sdk.bindPages
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

/**
 * One visited page. A new screen is a class with its own file: open it with [App.open].
 * Its scroll and choices live here, so they are still there when the reader comes back to it.
 */
@Stable
interface Screen {
    val key: String
    /** Where the hidden website should be while this screen is shown, or null to leave it alone. */
    val place: Place? get() = null
    /** The website page that shows the same thing. */
    val address: Place? get() = place
    @Composable fun Draw(app: App, live: Live)
    /** The page fills the screen, without the bottom bar. */
    val bare: Boolean get() = false
    /** How far above the bottom edge a message stands on a bare page. */
    val foot: Dp get() = 16.dp
    /** It needs all of the screen, so no small video plays over it. */
    val alone: Boolean get() = false
    /** The page comes up from the bottom, as the composer does, instead of in from the side. */
    val rises: Boolean get() = false
    /** The page lets the one below show through, as a photo does while it is dragged away. It fades in and out. */
    val clear: Boolean get() = false
    /**
     * It belongs to the account, so it is out of sight from the moment the proof ends, also while the applet moves X's page.
     * A page has to say so if it shows only what anybody can read. Its marks of the reader then stand behind [mine].
     */
    fun personal(feeds: Feeds?): Boolean = true
    /** Its name while it is hidden for want of a proof, where that name is the same for everybody. */
    val heading: String get() = ""
    /** A picture reaches under the clock, so the page draws there itself and the clock is white. */
    val tall: Boolean get() = false
    /** The bottom bar stays while the list moves. */
    val steady: Boolean get() = false
    /** Back closes something inside the page first. False when there is nothing to close. */
    fun back(): Boolean = false
    /** The same tab was tapped again at its first page. */
    suspend fun top(app: App) {}
    /** Stores what is typed here at this moment, because the applet or the account may be about to go. */
    fun hold(live: Live) {}
    /** The reader left this page for good. */
    fun close(live: Live) {}
}

/** The page that is being drawn, which is not always the one on top. */
val LocalPage = staticCompositionLocalOf<Screen?> { null }

/** Whether [page] is the one the reader looks at. A page below stays drawn, but it neither counts time nor moves X's page. */
fun App.faces(page: Screen?) = page != null && visits.top === page && !away && live?.account?.here == true

/** [faces] for the page that is being drawn. */
@Composable
fun facing(app: App): Boolean {
    val page = LocalPage.current
    val front by remember(app, page) { derivedStateOf { app.faces(page) } }
    return front
}

/** Calls [then] once the page in front has been [waiting] for [long] milliseconds. Under another page the wait ends, and starts over on the way back. */
@Composable
fun Overdue(app: App, waiting: Boolean, long: Long, vararg about: Any?, then: suspend () -> Unit) {
    val front = facing(app)
    val now by rememberUpdatedState(then)
    LaunchedEffect(front, waiting, *about) { if (front && waiting) { delay(long); now() } }
}

/** Something to be sure about before it happens. */
class Question(val title: String, val text: String, val yes: String, val no: String, val refuse: () -> Unit, val even: Boolean = false, val run: () -> Unit) {
    /** Saying yes takes something away. */
    val harm = !even && yes.substringBefore(' ') in setOf("Remove", "Delete", "Discard", "Leave", "Clear", "Block", "Log", "Sign", "Reset", "Erase")
}

/**
 * What was done, and at most one way on, which may be to undo it. It belongs to whoever [owner] stands for, and only they
 * ever see or use it. Without an [owner] it says something about X or the connection that would be the same for anybody.
 */
class Toast(val text: String, val action: String?, val glyph: Glyph?, val owner: Any?, val run: () -> Unit)

/** What the applet holds while one session is open. */
@Stable
class Live(app: App, val session: Session, life: CoroutineScope) {
    val account = Account(app, session, life)
    val web = WebPage(session, account, life, links(app.context.applicationContext))
    val feeds = Feeds(session, account)
    val journal = Journal(session)
    val recents = Recents(session, account)
    val drafts = Drafts(session, account, life, feeds::keeps) { app.tell(it) }
    val actions = Actions(session, account, web, feeds, journal, { text, action, run -> app.tell(text, action, run = run) }, { app.reveal(Site.post(it.author.handle, it.id), "Post") }) { app.open(UnconfirmedScreen()) }
    val library = Library(session, account)
    val bookmarks = Bookmarks(app, session, account, library, actions)
    val transfer = Transfer(app, this)
    val rolls = Rolls()
    internal val chatDrafts = ChatDrafts(app.context.applicationContext)
    val chats = Chats(account, web, feeds, actions)
    init {
        web.actions = actions
        drafts.resolved = actions::settled
    }
}

@Stable
class App(val context: Activity, val choices: Choices, val appearance: Appearance, private val life: CoroutineScope) {
    /** For whatever is done for the person who is signed in, see [Account.scope]. */
    val scope get() = live?.account?.scope ?: life
    val images = Images(context.applicationContext, life)
    val reading = ReadingPreferences(choices.reading)
    val pins = Pins(choices.home)
    val visits = Visits(this, life)
    val saved = SavedHome(context.applicationContext, life)
    val bars = Bars(life)
    internal val waits = Waits(this)
    internal val turning = Turning(context)
    /** Every touch on the applet, see [Touches]. */
    val touches = Touches(this)
    val sheetSeen = Faced({ sheet }) { live?.account?.proof?.value ?: 0L }
    val questionSeen = Faced({ question }) { live?.account?.proof?.value ?: 0L }
    /** A sheet or a question is about to be there, and nobody can have read it yet. */
    val unread get() = if (question != null) questionSeen.waits else sheetSeen.waits
    val playback = Playback(context.applicationContext) { live?.account?.here == true }
    /** The video that plays on over the other pages. */
    var small by mutableStateOf<Small?>(null)
    var live by mutableStateOf<Live?>(null)
    /** The session ended. Only a new Activity can open another. */
    var ended by mutableStateOf(false)
    var sheet by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null)
        private set
    var question by mutableStateOf<Question?>(null)
        private set
    var toast by mutableStateOf<Toast?>(null)
        private set
    /** Where the buttons are that end a sound, in the window. A message stands clear of them, see [kept]. */
    val kept = mutableStateMapOf<Any, Rect>()
    /** How far a Back swipe has come, from 0 to 1. */
    var pulled by mutableFloatStateOf(0f)
        private set
    /** 0 is closed and 1 is open. */
    val drawer = Animatable(0f)
    /** The menu is out or on its way out. A finger that moves it changes this only when it lets go. */
    var menuOut by mutableStateOf(false)
        private set
    /** The website layer is over the applet. */
    var away by mutableStateOf(false)
    /** The applet runs in front and its window has the focus. Behind anything else no button here ends a sound. */
    var ahead by mutableStateOf(false)
        private set
    /** The keyboard is on the screen. It can lie over the button that ends a sound. */
    var typing by mutableStateOf(false)
    lateinit var palette: Palette

    init { touches.watch(life) }

    /** Sound ends here at once, not with the next frame. */
    fun ahead(now: Boolean) { ahead = now; if (!now) playback.silence() }

    fun begin(session: Session): Live {
        val live = Live(this, session, life)
        this.live = live
        live.account.start()
        live.web.start()
        // Whatever takes the place, the proof or the way to end it from a video that can be heard ends that video. A press
        // for sound that waits for the proof loses its place the same way.
        life.launch { snapshotFlow { clear && (!playback.sounds || live.account.open) }.collect { if (!it) playback.silence() } }
        life.launch {
            // X's page moves once the screen has stopped moving, so neither takes frames from the other. An animation that was cut short holds nothing up for long.
            // A page of many tabs has as many places. X's page goes back to one of them only when something there is asked for.
            val been = java.util.WeakHashMap<Screen, HashSet<Place>>()
            snapshotFlow {
                val page = visits.top
                PageDemand(page.place?.let { page to it }, waitForLayout = true)
            }.bindPages(
                withdraw = live.web::withdraw,
                awaitLayout = { snapshotFlow { visits.still }.first { it } },
                current = { (page, place) -> visits.top === page && page.place == place },
                request = { (page, place) ->
                    val returning = !been.getOrPut(page, ::HashSet).add(place)
                    live.web.want(place, returning && live.feeds.whole(place.list))
                }
            )
        }
        life.launch {
            snapshotFlow { live.account.self?.id?.takeIf { live.account.open }?.let { it to live.feeds.front() } }.collectLatest { now ->
                val (id, front) = now ?: return@collectLatest
                // The first answers come close together.
                delay(500)
                if (front != null) saved.keep(id, front)
            }
        }
        return live
    }

    /** Somebody is proven to be signed in, for the first time or in place of another. */
    fun welcome(self: Self) {
        val live = live ?: return
        pins.open(self.id)
        reading.open(self.id)
        live.actions.recall()
        saved.claim(self.id)?.let { held ->
            live.feeds.start(held)
            visits.home.lead(held.list)
        }
        reading.start.place?.let { visits.home.lead(it.list) }
        live.bookmarks.start()
        live.chats.start()
        scope.launch {
            resume(live)
            // Without that record nobody knows whether a draft went out, so it stays unconfirmed.
            live.actions.recover(live.drafts::ended)
        }
    }

    /** What was being written when the applet ended is open again. */
    suspend fun resume(live: Live) {
        val draft = live.drafts.start() ?: return
        if (visits.top !is ComposerScreen) open(ComposerScreen(draft))
    }

    fun open(screen: Screen) {
        if (visits.top.key == screen.key) return
        sheet = null
        bars.show()
        visits.push(screen)
        touches.check()
    }

    /** Puts [screen] where [old] stands, as long as [old] is still what the reader sees. */
    fun swap(old: Screen, screen: Screen) {
        if (visits.top !== old || !visits.still || sheet != null || question != null) return
        visits.swap(screen)
        release(listOf(old))
    }

    /** Takes [screen] away wherever it stands, also from under another page or a sheet. */
    fun leave(screen: Screen) {
        if (visits.top === screen) { val left = visits.pop(); if (left.isNotEmpty()) bars.show(); release(left) }
        else if (visits.take(screen)) release(listOf(screen))
    }

    fun post(post: Post) = open(PostScreen(post.id, post.author.handle, post))

    fun choose(tab: Tab) {
        when {
            tab != visits.tab -> { bars.show(); visits.select(tab) }
            visits.stack.size > 1 -> { bars.show(); release(visits.reset()) }
            else -> scope.launch { bars.show(); visits.top.top(this@App) }
        }
    }

    /** Holding the search tab goes straight to the keyboard, as in X's own app. */
    fun find() {
        if (visits.tab != Tab.EXPLORE) visits.select(Tab.EXPLORE)
        open(SearchScreen())
    }

    /** Follows a Back swipe that may still be called off. What it would close moves a little with the finger. */
    fun pull(progress: Float) {
        if (Motion.calm || progress > 0f && (held || apart)) return
        pulled = progress
        if (question == null && sheet == null && drawer.targetValue == 0f) visits.pull(progress)
    }

    /** Back closes the nearest layer first. False when nothing is left to close. */
    fun back(): Boolean { pulled = 0f; return close().also { if (visits.leaving == null) visits.pull(0f); touches.check() } }

    /** Something private is open that waits for a proof. Nothing below it may answer for it. */
    private val held: Boolean get() {
        val account = live?.account ?: return false
        return account.phase == Phase.READY && !menuFirst && !account.open && (question != null || sheet != null || visits.top.personal(live?.feeds))
    }
    /** The menu is what Back closes next. It tells nothing about anybody while it waits for a proof. */
    private val menuFirst get() = question == null && sheet == null && drawer.targetValue > 0f
    /** Another screen stands over the pages, because X did not answer, locked the account or signed it out. */
    val apart get() = live?.account?.phase.let { it != null && it != Phase.READY }

    private fun close(): Boolean = when {
        held -> true
        apart && !menuFirst -> false
        // Back was pressed a moment ago, and what it closes is still on its way out.
        question == null && sheet == null && drawer.targetValue == 0f && (visits.leaving != null || visits.fading != null) -> true
        question != null -> { answered(); true }
        sheet != null -> { inner?.let { inner = null; it() } ?: run { sheet = null }; true }
        drawer.targetValue > 0f -> { closeMenu(); true }
        visits.top.back() -> true
        visits.stack.size == 1 && visits.tab != Tab.HOME -> { bars.show(); visits.select(Tab.HOME); true }
        else -> { val left = visits.pop(); if (left.isNotEmpty()) bars.show(); release(left); left.isNotEmpty() }
    }

    /** Pages the reader left let go of what they read, unless the same page is open somewhere else too. */
    private fun release(left: List<Screen>) { val live = live ?: return; for (page in left) if (!visits.holds(page.key)) page.close(live) }

    fun menu() { menuOut = true; life.launch { drawer.animateTo(1f, Motion.rise()) } }
    /** The drawer's drawn width in pixels, so it follows the finger. */
    var menuWidth = 1f
    fun dragMenu(by: Float) { life.launch { drawer.snapTo((drawer.value + by / menuWidth).coerceIn(0f, 1f)) } }
    /** A finger that was cut off leaves the menu as it was. */
    fun settleMenu(speed: Float) {
        if (touches.holds) menuOut = speed > 500 || speed > -500 && drawer.value > .5f
        life.launch { drawer.animateTo(if (menuOut) 1f else 0f, Motion.rise()) }
    }
    fun closeMenu() { menuOut = false; life.launch { drawer.animateTo(0f, Motion.fall()) } }

    fun dropMenu() { menuOut = false; life.launch { drawer.snapTo(0f) } }

    /** Set while a sheet shows a step of its own, which Back leaves first. */
    var inner: (() -> Unit)? = null

    fun show(content: @Composable ColumnScope.() -> Unit) { inner = null; sheetSeen.anew(); sheet = content; touches.check() }
    fun hide() { inner = null; sheet = null }
    /** [no] is the other choice. Touching beside the box chooses nothing. */
    fun ask(title: String, text: String, yes: String, no: String = "Cancel", refuse: () -> Unit = {}, run: () -> Unit) = put(Question(title, text, yes, no, refuse, run = run))
    /** Something the reader has to know before going on. It has one answer. */
    fun notice(title: String, text: String, yes: String = "OK", run: () -> Unit = {}) = put(Question(title, text, yes, "", {}, even = true, run = run))
    /** Two answers of the same weight, each over the whole width. */
    fun decide(title: String, text: String, yes: String, no: String, refuse: () -> Unit, run: () -> Unit) = put(Question(title, text, yes, no, refuse, true, run))
    fun answered() { question = null }
    private fun put(next: Question) { hide(); questionSeen.anew(); question = next; touches.check() }

    fun tell(text: String, action: String? = null, glyph: Glyph? = null, run: () -> Unit = {}) { toast = Toast(text, action, glyph, live?.account?.scope ?: return, run) }
    /** For the few things that may stand on a page that knows nobody. The words must fit anybody who holds the phone. */
    fun say(text: String) { toast = Toast(text, null, null, null) {} }
    /** Whether [toast] is still for whoever is here. It may have to wait for a proof all the same. */
    fun meant(toast: Toast) = toast.owner == null || live?.account?.let { it.phase == Phase.READY && it.scope === toast.owner } == true
    /** Whether [toast] may be read and used at this moment. */
    fun may(toast: Toast) = toast.owner == null || meant(toast) && live?.account?.open == true
    fun quiet(which: Toast) { if (toast === which) toast = null }

    /** Opens X itself for what the applet does not draw, and only for whoever is signed in at the press. */
    fun reveal(place: Place, title: String, handoff: Handoff? = null) {
        sure(handoff?.missed) { show(place, title, handoff) }
    }

    /** Opens X's own page for signing out, also while it is still asked whether the account is used here. That page proves the owner itself. */
    fun leaveX() = show(Place("/logout"), "Sign out", null)

    private fun show(place: Place, title: String, handoff: Handoff?) {
        val live = live ?: return handoff?.missed?.invoke() ?: Unit
        val owner = live.account.self?.id
        if (place == Site.accounts || place.path == "/logout") live.account.acted()
        sheet = null
        playback.stop()
        scope.launch {
            when (live.web.reveal(owner, place, title, palette, handoff)) {
                Shown.YES -> handoff?.shown?.invoke()
                Shown.NO -> { handoff?.missed?.invoke(); say(if (online(context)) "Couldn’t open X" else "Connect to the internet to open X") }
                Shown.OTHER -> handoff?.other?.invoke()
                Shown.GONE -> when {
                    handoff?.instead != null -> handoff.instead.invoke(handoff)
                    handoff == null || handoff.loose -> { handoff?.missed?.invoke(); tell("X didn’t show this. It may be gone, or X is slow right now.") }
                    else -> reveal(place, title, handoff.guide(place, title))
                }
            }
        }
    }

    /** Signing in happens on X, in the page that already asks for it. */
    fun signIn() {
        live?.account?.let { if (it.phase == Phase.SIGN_IN) it.acted() }
        front("Sign in", "This is the real x.com page. Moksha doesn’t read or keep what you type here.")
    }

    /** X holds the account back until the reader confirms something on its own page. */
    fun unlock() = front("Security check", "X wants to check it’s you. Finish here and the applet carries on by itself.")

    /** Another account can be used while X holds this one back. */
    fun otherAccount() {
        live?.account?.acted()
        front("Accounts", Site.note(Site.accounts), Site.accounts.path)
    }

    /** Shows the website before anybody is proven, as it stands or at [path]. */
    private fun front(title: String, note: String, path: String? = null) {
        val session = live?.session ?: return
        life.launch {
            val shown = runCatching { if (path != null) session.loadPath(PRIMARY, path); session.showWebsite(PRIMARY, WebsiteSheet(title, note, palette.page.argb(), palette.accent.argb())) }
            if (shown.getOrDefault(false) != true) say("Couldn’t open X")
        }
    }

    /** The reader asks for another try after X could not be reached. */
    fun reconnect() { val live = live ?: return; live.web.reload(); live.account.retry() }

    suspend fun closeWebsite() { if (away) runCatching { live?.session?.showWebsite(PRIMARY, false) } }

    /** The short touch that goes with something the reader just did. */
    fun tick() { context.window?.decorView?.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK) }

    /** [liked] is what the heart showed when it was pressed. If that is no longer so, the press meant something else. */
    fun like(post: Post, from: Place, liked: Boolean) {
        val live = live ?: return
        if (!live.account.open || live.feeds.mark(post).liked != liked) return
        if ("setLiked" in live.feeds.mark(post).busy) return
        if (!liked) tick()
        live.actions.toggle(post, PostToggle.LIKE, !liked, from)
    }
    /** [saved] is what the button showed. A press on Save never removes a copy, and one on Saved never makes one. */
    fun save(post: Post, from: Place, saved: Boolean) {
        val live = live ?: return
        if (!live.account.open || live.library.contains(post.id) != saved) return
        if (!saved) tick()
        live.bookmarks.press(post, from, saved)
    }
    fun file(post: Post, from: Place) { live?.bookmarks?.choose(post, from) }

    fun share(post: Post) = share(Site.post(post.author.handle, post.id))
    fun share(place: Place) = shareWords(Site.address(place))
    fun shareWords(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        try {
            context.startActivity(Intent.createChooser(send, null))
        } catch (_: android.content.ActivityNotFoundException) {
            tell("No app on this phone can share text")
        } catch (_: SecurityException) {
            tell("Your phone didn’t allow sharing")
        }
    }

    /** Another person, or nobody, is signed in. Nothing of the last one stays. */
    fun forget() {
        hold()
        saved.purge()
        live?.web?.forget()
        live?.actions?.stop()
        live?.transfer?.forget()
        live?.bookmarks?.clear()
        live?.feeds?.clear()
        live?.recents?.forget()
        live?.chats?.forget()
        live?.drafts?.forget()
        live?.rolls?.forget()
        reading.forget()
        pins.forget()
        small = null
        playback.stop()
        hide()
        pulled = 0f
        question = null
        toast = null
        dropMenu()
        visits.clear()
    }

    /** Stores what is typed on any page right now. */
    fun hold() { val live = live ?: return; visits.every().forEach { it.hold(live) } }

    fun end() {
        live = null
        saved.close()
        away = false
        ended = true
        small = null
        playback.stop()
    }
}

/** The five places in the bottom bar, with the first page of each. */
enum class Tab(val label: String, val glyph: Glyph, val place: Place, val make: (App) -> Screen) {
    HOME("Home", Icons.Home, Site.forYou, { HomeScreen(it.pins) }),
    EXPLORE("Explore", Icons.Search, Site.explore, { ExploreScreen() }),
    GROK("Grok", Icons.Grok, Site.grok, { GrokScreen() }),
    NOTIFICATIONS("Alerts", Icons.Bell, Site.notifications, { NotificationsScreen() }),
    CHAT("Chat", Icons.Chat, Site.chat, { ChatScreen() })
}

/** Each tab's own pages. The page under the top one stays composed, so Back has nothing to build. */
@Stable
class Visits(private val app: App, private val scope: CoroutineScope) {
    var tab by mutableStateOf(Tab.HOME)
        private set
    private val stacks = Tab.entries.associateWith { tab -> mutableStateListOf<Screen>().apply { add(tab.make(app)) } }
    val stack get() = stacks.getValue(tab)
    val top get() = stack.last()
    val home get() = stacks.getValue(Tab.HOME).first() as HomeScreen
    /** The page going away after Back. */
    var leaving by mutableStateOf<Screen?>(null)
        private set
    /** How far the top page, or the one that is leaving, covers the one below. */
    val cover = Animatable(1f)
    /** How wide the pages are. */
    var width = 0f
    /** The page of the tab that was just left, while it fades. */
    var fading by mutableStateOf<Screen?>(null)
        private set
    /** How far the new tab has come in. */
    val turn = Animatable(1f)
    /** The page that is being made and hardly shows yet. Until it moves, no touch counts, neither for it nor for the one before it. */
    var coming by mutableStateOf<Screen?>(null)
        private set
    /** Where the top page stood when a Back swipe took hold of it. */
    private var held = -1f
    /** No page is on its way in or out. */
    val still get() = leaving == null && turn.value == 1f && (stack.size < 2 || cover.value == 1f)
    /** The new tab stands to the right of the old one when this is 1, and to its left when it is -1. */
    var side = 1
        private set
    private var motion: Job? = null
    private var turning: Job? = null

    companion object {
        /** How much of its width a page that covers [part] of the one below still stands to the side. */
        fun aside(part: Float) = (1f - part) * .14f
    }

    fun push(screen: Screen) {
        motion?.cancel()
        leaving = null
        held = -1f
        coming = screen.takeIf { !Motion.calm }
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Making a page takes longer than a frame. It is made first, as good as invisible, so the movement itself is whole.
            cover.snapTo(if (Motion.calm) 0f else .01f)
            stack.add(screen)
            try { if (!Motion.calm) repeat(2) { withFrameNanos { } } } finally { if (coming === screen) coming = null }
            cover.animateTo(1f, Motion.page())
        }
    }

    fun swap(screen: Screen) { stack[stack.lastIndex] = screen }

    /** Takes the top page away, and says which one it was. The first page stays. */
    fun pop(): List<Screen> {
        if (stack.size < 2) return emptyList()
        motion?.cancel()
        val left = stack.removeAt(stack.lastIndex)
        leaving = left
        held = -1f
        coming = null
        motion = scope.launch {
            // What returns with the page below gets a frame of its own.
            if (!Motion.calm) withFrameNanos { }
            cover.animateTo(0f, Motion.back())
            leaving = null
            cover.snapTo(1f)
        }
        return listOf(left)
    }

    /** The top page gives way a little under a Back swipe, and returns when the swipe is called off. */
    fun pull(progress: Float) {
        if (progress == 0f && cover.value == 1f) held = -1f
        if (stack.size < 2 || leaving != null || progress == 0f && cover.value == 1f) return
        motion?.cancel()
        coming = null
        if (progress > 0f && held < 0f) held = cover.value
        val from = held
        motion = scope.launch { if (progress > 0f) cover.snapTo(from * (1f - .3f * progress)) else { held = -1f; cover.animateTo(1f, Motion.settle()) } }
    }

    /** Every page that is open, whatever tab it stands in. */
    fun every() = stacks.values.flatten()

    /** Takes a page away that nobody sees. The first page of a tab stays. */
    fun take(screen: Screen) = stacks.values.any { stack -> stack.indexOfFirst { it === screen }.let { at -> at > 0 && stack.removeAt(at) === screen } }

    /** The same page is open further down, and still needs what it reads. */
    fun holds(key: String) = stacks.values.any { stack -> stack.any { it.key == key } }

    /** Goes back to the first page, and says which ones were taken away. */
    fun reset(): List<Screen> = List(maxOf(0, stack.size - 2)) { stack.removeAt(1) } + pop()

    fun select(next: Tab) {
        if (next == tab) return
        motion?.cancel()
        turning?.cancel()
        leaving = null
        coming = null
        held = -1f
        side = if (next > tab) 1 else -1
        val old = top
        turning = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            cover.snapTo(1f)
            turn.snapTo(0f)
            fading = old
            tab = next
            turn.animateTo(1f, Motion.tab())
            fading = null
        }
    }

    fun clear() {
        motion?.cancel()
        turning?.cancel()
        leaving = null
        fading = null
        coming = null
        held = -1f
        scope.launch { cover.snapTo(1f); turn.snapTo(1f) }
        tab = Tab.HOME
        for ((tab, stack) in stacks) { stack.clear(); stack.add(tab.make(app)) }
    }
}
