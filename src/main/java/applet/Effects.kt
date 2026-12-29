package applet

/**
 * What this applet may change on X by itself. Every other change is made by the person on X: its button opens X at that
 * very thing with [onSite].
 */
object Effects {
    /**
     * Whether a new bookmark on X can be made from here. It stays off until X's own button was seen on the live website,
     * with the number of its post, its action and its state on it or on the element right around it, as
     * `src/page/bookmark.ts` asks for. This is the only switch, and it is about nothing else.
     */
    private const val NEW_BOOKMARK = false

    fun on(command: String) = NEW_BOOKMARK && command == "setSaved"
}

/**
 * Opens X at [place], where the person makes the change with X's own button. [todo] says what to press there. Nothing
 * here says that the change was made: once X is closed the page is read again, and [after] can ask for more of that.
 */
fun App.onSite(place: Place, title: String, todo: String, after: () -> Unit = {}) = reveal(place, title, Handoff(todo, after = after))

/** The same for one post. */
fun App.onSite(post: Post, title: String, todo: String) = onSite(Site.post(post.author.handle, post.id), title, todo)

/**
 * What the person does on X's own page, and what to do here once that page is closed. [todo] shows only at the very
 * place it is about. Otherwise [instead] runs, or [guide] takes over.
 */
class Handoff(val todo: String, val instead: (() -> Unit)? = null, val about: String = "", val loose: Boolean = false, val after: () -> Unit) {
    /** The same visit for a page that is not proven to be the right one: it says what to check and not what to press. */
    fun guide(place: Place, title: String) = Handoff(
        if (place.list.startsWith("post:")) "X may not show the right post here. Check it before you press anything." else "X may have opened another page. Look for “$title” here yourself.",
        about = about, loose = true, after = after)
}
