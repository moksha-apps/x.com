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


/** Only IDs acknowledged by the service count as changed. A lost reply never authorizes another write. */
internal data class FilingResult(
    val total: Int,
    val confirmed: Int,
    val uncertain: Int,
    val revision: Long,
    val undo: List<Filing>,
    val conflict: Boolean,
    val refreshed: Boolean
) {
    val complete get() = confirmed == total && refreshed && !conflict
    val reversible get() = undo.sumOf { it.ids.size }
}

/**
 * Each service transaction changes at most 100 posts and increments the namespace revision once.
 * Keep the original per-post differences when several groups share a request. On a partial Undo,
 * only the still untouched posts are candidates for the next deliberate Undo.
 */
internal suspend fun fileInOrder(
    groups: List<Filing>,
    expected: Long,
    undo: Boolean,
    read: suspend () -> Long?,
    write: suspend (Filing) -> Int?,
    matches: suspend (Filing, Long) -> Boolean
): FilingResult {
    val confirmed = hashSetOf<String>()
    var uncertain = emptySet<String>()
    var version = expected

    fun result(conflict: Boolean = false, refreshed: Boolean = true): FilingResult {
        val safe = if (conflict) emptyList() else groups.mapNotNull { group ->
            val ids = if (undo) group.ids - confirmed - uncertain else group.ids.intersect(confirmed)
            if (ids.isEmpty()) null else Filing(ids, group.changes)
        }
        return FilingResult(groups.sumOf { it.ids.size }, confirmed.size, uncertain.size, version, safe, conflict, refreshed)
    }

    val start = read() ?: return result(refreshed = false)
    if (start != expected) return result(conflict = true)
    for (group in filingBatches(groups, undo)) {
        for (ids in group.ids.chunked(100)) {
            val part = Filing(ids.toSet(), group.changes)
            val count = try {
                write(part)?.takeIf { it in 0..ids.size }
            } catch (error: LibraryError) {
                if (error.code == "OWNER_CHANGED") throw error
                // An explicit service refusal rolls this transaction back.
                return result(conflict = error.code == "REVISION_CONFLICT")
            }
            if (count == ids.size) confirmed.addAll(ids)
            else if (count != 0) uncertain = part.ids
            if (count != null && count > 0) version++

            // Record the acknowledged IDs before refreshing. A failed read cannot erase the receipt.
            val now = read() ?: return result(refreshed = false)
            if (now != version) {
                // After a lost reply, a single increment alone does not establish who changed what.
                // Verify every requested membership before allowing Undo of earlier, confirmed IDs.
                if (count != null || now != version + 1 || !matches(part, now)) return result(conflict = true)
                version = now
            }
            if (count != ids.size) return result()
        }
    }
    return result()
}
