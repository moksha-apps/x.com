package applet

/** Both sides of a swap belong in the same service request, even when a post already has 20 categories. */
internal data class Memberships(val add: Set<String>, val remove: Set<String>) {
    fun reverse() = Memberships(remove, add)
}

internal data class Filing(val ids: Set<String>, val changes: Memberships)

/**
 * Group posts by the changes they need. Reversing a group restores only its original memberships.
 * Null means at least one post would exceed the limit. No change should start in that case.
 */
internal fun filings(current: Map<String, List<String>>, wanted: Map<String, Boolean>): List<Filing>? {
    val affected = wanted.mapValues { (folder, on) -> folderChanges(current.keys, current, folder, on) }
    val groups = linkedMapOf<Memberships, MutableSet<String>>()
    for ((id, before) in current) {
        val add = linkedSetOf<String>()
        val remove = linkedSetOf<String>()
        for ((folder, ids) in affected) {
            if (id in ids) {
                if (wanted.getValue(folder)) add += folder else remove += folder
            }
        }
        if (before.size - remove.size + add.size > CATEGORY_LIMIT) return null
        if (add.isNotEmpty() || remove.isNotEmpty()) groups.getOrPut(Memberships(add, remove)) { linkedSetOf() } += id
    }
    return groups.map { (changes, ids) -> Filing(ids, changes) }
}

/** Moving the entire category never adds a membership to a post that already belonged to both. */
internal fun moveFilings(ids: Set<String>, already: Set<String>, from: String, to: String): List<Filing> =
    listOf(
        Filing(ids - already, Memberships(setOf(to), setOf(from))),
        Filing(ids.intersect(already), Memberships(emptySet(), setOf(from)))
    ).filter { it.ids.isNotEmpty() }

/**
 * The service ignores absent removals and existing additions, so a common selection can go in one batch.
 * On Undo, apply the exact inverse for each group. Each service array can name at most 20 categories.
 */
internal fun filingBatches(groups: List<Filing>, undo: Boolean): List<Filing> {
    if (undo) return groups.map { Filing(it.ids, it.changes.reverse()) }
    if (groups.size < 2) return groups
    val add = groups.flatMapTo(linkedSetOf()) { it.changes.add }
    val remove = groups.flatMapTo(linkedSetOf()) { it.changes.remove }
    if (remove.size > CATEGORY_LIMIT || add.size > CATEGORY_LIMIT || add.any { it in remove }) return groups
    return listOf(Filing(groups.flatMapTo(linkedSetOf()) { it.ids }, Memberships(add, remove)))
}

internal const val CATEGORY_LIMIT = 20
