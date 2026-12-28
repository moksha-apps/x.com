package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal enum class FollowingOrder(val label: String) { SITE("X’s order"), LATEST("Latest"), TRENDING("Trending") }

internal const val WEEK_MS = 604_800_000L

internal fun activeTopics(stored: Set<String>, now: Long): Map<String, Long> = buildMap {
    for (value in stored) {
        val until = value.substringBefore(':').toLongOrNull() ?: continue
        val topic = value.substringAfter(':', "").trim()
        if (until > now && topic.isNotEmpty()) put(topic, until)
    }
}

/** Match whole words and literal phrases. A leading # restricts a match to a hashtag. */
internal fun matchesTopic(text: String, topic: String): Boolean {
    if (topic.isBlank()) return false
    fun word(at: Int) = text.getOrNull(at)?.let { it.isLetterOrDigit() || it == '_' } == true
    var start = 0
    while (true) {
        val index = text.indexOf(topic, start, ignoreCase = true)
        if (index < 0) return false
        if (!word(index - 1) && !word(index + topic.length)) return true
        start = index + 1
    }
}

/** Keep connected posts together. Leave X's rows and cursors intact for refresh and pagination. */
internal fun followingRows(rows: List<Entry>, order: FollowingOrder): List<Entry> {
    if (order == FollowingOrder.SITE || rows.size < 2) return rows
    val groups = rows.groupBy { it.group.ifEmpty { it.key } }.values
    fun score(group: List<Entry>) = group.maxOf { row ->
        val post = row.post ?: return@maxOf -1L
        if (order == FollowingOrder.LATEST) post.at else with(post.counts) { like + reply + repost + quote }
    }
    val ranked = groups.map { it to score(it) }
    val posts = ranked.filter { it.second >= 0 }.sortedByDescending { it.second }.iterator()
    return ranked.flatMap { (group, rank) -> if (rank < 0) group else posts.next().first }
}

@Composable
internal fun FollowingOptions(app: App, changed: () -> Unit) {
    val pins = app.pins
    SheetTitle("Sort Following by")
    Label("Latest puts newer posts first. Trending ranks loaded posts by likes, replies, reposts and quotes. Only this phone changes.",
        Modifier.padding(horizontal = 24.dp), 14, colors.quiet)
    for (order in FollowingOrder.entries) Option(order.label, pins.order == order) {
        val old = pins.order
        app.hide()
        if (old != order) {
            pins.orderBy(order)
            changed()
            app.tell(order.label, "Undo") { pins.orderBy(old); changed() }
        }
    }
    Divider()
    SheetRow("Manage timelines", Icons.Lists) { app.timelines() }
}

@Composable
internal fun SnoozeOptions(app: App) {
    val pins = app.pins
    val rows = app.live?.feeds?.follow(Site.forYou.list)?.rows.orEmpty()
    val original = remember { pins.paused }
    var topics by remember { mutableStateOf(original.keys.toList()) }
    var typed by remember { mutableStateOf("") }
    val offered = remember(rows) {
        rows.asSequence().mapNotNull { it.post }.flatMap { it.words.spans }
            .filter { it.kind == "tag" && it.to.startsWith("#") && it.to.length in 2..50 }
            .map { it.to.lowercase() }.distinct().take(8).toList()
    }
    fun add() {
        val topic = typed.trim().lowercase()
        if (topic.isNotEmpty() && topic !in topics && topics.size >= 20) return app.tell("You can snooze up to 20 topics")
        if (topic.isNotEmpty() && topic !in topics) topics = topics + topic
        typed = ""
    }
    SheetTitle("See less for a week")
    Label("Hide posts containing these words or hashtags in For you on this phone. Uncheck a topic to show it again.",
        Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 14, colors.quiet)
    Row(Modifier.padding(horizontal = 16.dp)) {
        Field(typed, "Word or hashtag", Modifier.weight(1f), max = 50, done = { add() }) { typed = it }
        Tap(Icons.Plus, "Add topic") { add() }
    }
    for (topic in (topics + original.keys + offered).distinct()) {
        val expiry = original[topic]
        Switched(topic, if (expiry != null) "Until " + date("MMMdjmm", expiry) else "One week", topic in topics) {
            if (!it) topics = topics - topic
            else if (topics.size < 20) topics = topics + topic
            else app.tell("You can snooze up to 20 topics")
        }
    }
    val pending = typed.trim().lowercase()
    val next = topics.toSet() + listOfNotNull(pending.takeIf { it.isNotEmpty() })
    if (next.size > 20) Label("Up to 20 topics", Modifier.padding(horizontal = 24.dp), 14, colors.danger)
    val label = when (next.size) { 0 -> "Show all topics"; 1 -> "Snooze 1 topic"; else -> "Snooze ${next.size} topics" }
    Pill(label, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).fillMaxWidth(),
        enabled = next.size <= 20 && next != original.keys, height = 48.dp, wide = true) {
        val now = System.currentTimeMillis()
        pins.pause(next.associateWith { original[it] ?: (now + WEEK_MS) })
        app.hide()
        app.tell("For you updated", "Undo") { pins.pause(original) }
    }
}
