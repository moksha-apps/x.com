package applet

/**
 * What this applet may change on X by itself.
 *
 * An effect belongs in [ENABLED] only after its exact control was seen on the live website, with the number of its post
 * and its action on the control or on the element that owns it. `src/page/effects.ts` keeps the same list. Every other
 * change is made by the person on X: its button opens X at that very thing with [onSite].
 */
object Effects {
    private val ENABLED = emptySet<String>()
    fun on(command: String) = command in ENABLED
}

/**
 * Opens X at [place], where the person makes the change with X's own button. [todo] says what to press there. Nothing
 * here says that the change was made: once X is closed the page is read again, and [after] can ask for more of that.
 */
fun App.onSite(place: Place, title: String, todo: String, after: () -> Unit = {}) = reveal(place, title, Handoff(todo, after = after))

/** The same for one post. */
fun App.onSite(post: Post, title: String, todo: String) = onSite(Site.post(post.author.handle, post.id), title, todo)

/** What the person does on X's own page, and what to do here once that page is closed. */
class Handoff(val todo: String, val instead: (() -> Unit)? = null, val about: String = "", val after: () -> Unit)
