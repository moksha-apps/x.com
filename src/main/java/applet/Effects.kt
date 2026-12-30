package applet

/**
 * What this applet may change on X by itself. Every other change is made by the person on X: its button opens X at that
 * very thing with [onSite].
 */
object Effects {
    /**
     * Whether a new bookmark on X can be made from here. X puts no post number on its button or on anything around it, so
     * nothing proves which post a press would change. It stays off, and `src/page/effects.ts` refuses it as well.
     */
    private const val NEW_BOOKMARK = false

    fun on(command: String) = NEW_BOOKMARK && command == "setSaved"
}

/**
 * Opens X at [place], where the person makes the change with X's own button. [todo] says what to press there. Nothing
 * here says that the change was made: once X is closed the page is read again, and [after] can ask for more of that.
 */
fun App.onSite(place: Place, title: String, todo: String, missed: () -> Unit = {}, shown: () -> Unit = {}, after: () -> Unit = {}) = reveal(place, title, Handoff(todo, missed = missed, shown = shown, after = after))

/** The same for one post. */
fun App.onSite(post: Post, title: String, todo: String) = onSite(Site.post(post.author.handle, post.id), title, todo)

/**
 * What the person does on X's own page, and what to do here once that page is closed. [todo] shows only at the very
 * place it is about. Otherwise [instead] runs, or [guide] takes over. [missed] runs when X never came up at all,
 * [shown] as soon as it did, and [other] instead of all that where the page is not the person's whom [about] names.
 */
class Handoff(val todo: String, val instead: (Handoff.() -> Unit)? = null, val about: String = "", val loose: Boolean = false, val missed: () -> Unit = {}, val shown: () -> Unit = {}, val other: (() -> Unit)? = null, val after: () -> Unit) {
    val person get() = about.startsWith("?person=")
    /** Until when the page may take to name its person, in the time since the phone started. The visits that follow this one share it. 0 before X is asked. */
    var until = 0L

    /** The same visit for a page that is not proven to be the right one: it says what to check and not what to press. */
    fun guide(place: Place, title: String, instead: (Handoff.() -> Unit)? = null) = Handoff(
        if (place.list.startsWith("post:")) "X may not show the right post here. Check it before you press anything." else "X may have opened another page. Look for “$title” here yourself.",
        instead, about, loose = true, missed = missed, shown = shown, other = other, after = after).also { it.until = until }
}
