package applet

private val numericId = Regex("[1-9][0-9]{0,19}")
private val validHandle = Regex("[a-zA-Z0-9_]{1,15}")

internal data class AuthorThread(val posts: List<Post>, val gap: Boolean, val fork: Boolean)

internal fun Post.canCollect() = anyone && author.open && !author.locked && !sensitive && !ad && !threadExcluded &&
    !bare && quote == null && !quoteGone && repostedBy.isEmpty() && context.isEmpty() &&
    numericId.matches(id) && numericId.matches(author.id) && validHandle.matches(author.handle)

/** A direct reply is evidence. A shared conversation, screen name or adjacent row alone is not. */
internal fun authorThread(focus: String, rows: List<Entry>, unavailable: (String) -> Boolean): AuthorThread {
    val loaded = linkedMapOf<String, Post>()
    val disputed = hashSetOf<String>()
    for (row in rows) {
        val post = row.post ?: continue
        if (row.kind != "post" || !post.canCollect() || unavailable(post.id)) continue
        val old = loaded.putIfAbsent(post.id, post)
        if (old != null && (old.author.id != post.author.id || old.parent != post.parent || old.thread != post.thread))
            disputed += post.id
    }
    for (id in disputed) loaded.remove(id)
    val main = loaded[focus] ?: return AuthorThread(emptyList(), true, false)
    val children = loaded.values.filter { it.author.id == main.author.id && it.parent.isNotEmpty() }.groupBy { it.parent }
    val found = ArrayDeque<Post>()
    found.add(main)
    var root = main.thread
    fun connects(parent: Post, child: Post): Boolean {
        // X post IDs increase with time. A cycle or a conflicting root cannot be a continuation.
        if (parent.id.length > child.id.length || parent.id.length == child.id.length && parent.id >= child.id) return false
        if (parent.author.id != main.author.id || child.id == root || child.id == child.thread) return false
        val known = root.ifEmpty { parent.thread.ifEmpty { child.thread } }
        return (parent.thread.isEmpty() || parent.thread == known) && (child.thread.isEmpty() || child.thread == known)
    }
    while (true) {
        val child = found.first()
        val parent = loaded[child.parent] ?: break
        if (!connects(parent, child)) break
        found.addFirst(parent)
        if (root.isEmpty()) root = parent.thread
    }
    var fork = false
    while (true) {
        val parent = found.last()
        val options = children[parent.id].orEmpty().filter { connects(parent, it) }
        if (options.size > 1) fork = true
        val child = options.singleOrNull() ?: break
        found.addLast(child)
        if (root.isEmpty()) root = child.thread
    }
    val first = found.first()
    val gap = first.parent.isNotEmpty() || first.replyTo.isNotEmpty() || root.isNotEmpty() && first.id != root
    return AuthorThread(found.toList(), gap, fork)
}
