package applet

/** Something lies over the pages and the small window, and takes every touch. */
val App.covered get() = sheet != null || question != null || drawer.targetValue > 0f

/**
 * Whether the video that plays may be heard where it is now. Its person is proven, neither blocks the other, and it stands
 * still in front, where a button that ends it can be pressed. The sound ends when this does, see [App.begin].
 */
val App.hearable: Boolean get() {
    val live = live ?: return false
    if (!ahead || !live.account.open || away || apart || covered || typing) return false
    val seat = playback.seat
    val held = small
    val post = when {
        held != null -> held.takeIf { it.id == playback.current && !visits.top.alone }?.clip?.post ?: return false
        !visits.still -> return false
        seat != null -> if (seat.list.isScrollInProgress) return false else live.feeds.post(playback.current)
        else -> (visits.top as? PlayerScreen)?.clip?.takeIf { it.id == playback.current }?.post ?: return false
    }
    return post == null || !live.feeds.apart(post.author.id)
}

/** The speaker button. The sound is for the video and the place it was pressed on, also after a wait for the account. */
fun App.speaker() {
    if (playback.sounds) return playback.sound(false)
    val turn = playback.turn
    fun place() = playback.seat?.let { listOf(it, it.list.firstVisibleItemIndex, it.list.firstVisibleItemScrollOffset) }
    val place = place()
    sure { if (playback.turn == turn && place() == place && hearable) playback.sound(true) }
}

/** The Play button of an open video. Sound that its Pause took comes back as if the speaker was pressed. */
fun App.resume() { if (playback.play()) speaker() }
