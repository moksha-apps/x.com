package applet

/** A profile link fits in one version 2-L symbol. Return the 25 rows without the quiet zone. */
internal fun profileCode(address: String): Array<BooleanArray> {
    val bytes = address.toByteArray(Charsets.UTF_8)
    require(bytes.size in 1..32)
    val words = IntArray(44)
    var position = 0
    fun append(value: Int, length: Int) {
        for (bit in length - 1 downTo 0) {
            val index = position / 8
            words[index] = (words[index] shl 1) or ((value ushr bit) and 1)
            position++
        }
    }
    append(4, 4) // Byte mode
    append(bytes.size, 8)
    for (byte in bytes) append(byte.toInt(), 8)
    append(0, 4)
    for (i in position / 8 until 34) words[i] = if ((i - position / 8) % 2 == 0) 0xec else 0x11

    // One block with ten Reed-Solomon check bytes.
    val divisor = intArrayOf(216, 194, 159, 111, 199, 94, 95, 113, 157, 193)
    val remainder = IntArray(10)
    for (i in 0 until 34) {
        val factor = words[i] xor remainder[0]
        for (j in remainder.indices) {
            var value = 0
            for (bit in 7 downTo 0) {
                value = (value shl 1) xor (if (value >= 128) 0x11d else 0)
                if (factor and (1 shl bit) != 0) value = value xor divisor[j]
            }
            remainder[j] = remainder.getOrElse(j + 1) { 0 } xor value
        }
    }
    remainder.copyInto(words, 34)

    return profileGrid { index, _, _ ->
        words.getOrElse(index / 8) { 0 } and (128 ushr (index % 8)) != 0
    }
}

/** Use the same byte positions for reading and drawing. */
private fun profileGrid(bit: (position: Int, x: Int, y: Int) -> Boolean): Array<BooleanArray> {
    val size = 25
    val cells = Array(size) { BooleanArray(size) }
    val fixed = Array(size) { BooleanArray(size) }
    fun mark(x: Int, y: Int, dark: Boolean) {
        if (x !in cells.indices || y !in cells.indices) return
        cells[y][x] = dark
        fixed[y][x] = true
    }
    for (i in cells.indices) {
        mark(i, 6, i % 2 == 0)
        mark(6, i, i % 2 == 0)
    }
    for ((cx, cy) in listOf(3 to 3, 21 to 3, 3 to 21, 18 to 18)) {
        val alignment = cx == 18
        val radius = if (alignment) 2 else 4
        for (y in -radius..radius) for (x in -radius..radius) {
            val d = maxOf(kotlin.math.abs(x), kotlin.math.abs(y))
            mark(cx + x, cy + y, if (alignment) d != 1 else d != 2 && d != 4)
        }
    }
    // Format bits for error correction L and mask 0, repeated on opposite edges.
    for (i in 0 until 15) {
        val dark = (0x77c4 and (1 shl i)) != 0
        if (i < 8) {
            mark(8, if (i < 6) i else i + 1, dark)
            mark(size - 1 - i, 8, dark)
        } else {
            mark(if (i == 8) 7 else 14 - i, 8, dark)
            mark(8, size - 15 + i, dark)
        }
    }
    mark(8, size - 8, true)

    var position = 0
    var up = true
    var right = size - 1
    while (right > 0) {
        if (right == 6) right--
        for (row in cells.indices) for (x in right downTo right - 1) {
            val y = if (up) size - 1 - row else row
            if (fixed[y][x]) continue
            cells[y][x] = bit(position, x, y) xor ((x + y) % 2 == 0)
            position++
        }
        up = !up
        right -= 2
    }
    return cells
}

private const val MODULE = 16
internal const val PROFILE_SIDE = (25 + 8) * MODULE

/** Export the same modules as the screen with a white, four-module margin on every side. */
internal class ProfileImage(rows: Array<BooleanArray>) {
    private val scale = MODULE
    val side = (rows.size + 8) * scale
    val pixels = IntArray(side * side) { at ->
        val y = at / side / scale - 4
        val x = at % side / scale - 4
        if (y in rows.indices && x in rows.indices && rows[y][x]) 0xff000000.toInt() else 0xffffffff.toInt()
    }
}

/** Read this applet's exported profile PNG. Reject any extra marks, label, altered border or damaged cell. */
internal fun scanProfile(pixels: IntArray): String? {
    if (pixels.size != PROFILE_SIDE * PROFILE_SIDE) return null
    var rows = Array(25) { BooleanArray(25) }
    for (y in 0 until PROFILE_SIDE) for (x in 0 until PROFILE_SIDE) {
        val dark = when (pixels[y * PROFILE_SIDE + x]) {
            0xff000000.toInt() -> true
            0xffffffff.toInt() -> false
            else -> return null
        }
        val row = y / MODULE - 4
        val col = x / MODULE - 4
        when {
            row !in rows.indices || col !in rows.indices -> if (dark) return null
            y % MODULE == 0 && x % MODULE == 0 -> rows[row][col] = dark
            rows[row][col] != dark -> return null
        }
    }
    repeat(4) {
        readHandle(rows)?.let { return it }
        val previous = rows
        rows = Array(25) { y -> BooleanArray(25) { x -> previous[24 - x][y] } }
    }
    return null
}

/** Read only a byte-mode profile address. The entire symbol must equal a fresh export for that handle. */
private fun readHandle(rows: Array<BooleanArray>): String? {
    val payload = BooleanArray(34 * 8)
    profileGrid { index, x, y ->
        if (index in payload.indices) payload[index] = rows[y][x] xor ((x + y) % 2 == 0)
        false
    }
    var at = 0
    fun read(bits: Int): Int {
        var value = 0
        repeat(bits) { value = value * 2 + if (payload[at++]) 1 else 0 }
        return value
    }
    if (read(4) != 4) return null
    val length = read(8)
    if (length !in 1..32) return null
    val address = buildString(length) { repeat(length) { append(read(8).toChar()) } }
    val handle = profileLink.matchEntire(address)?.groupValues?.get(1) ?: return null
    if (handle.lowercase() in sitePages) return null
    return handle.takeIf { profileCode(address).contentDeepEquals(rows) }
}

private val profileLink = Regex("""https://x\.com/([a-zA-Z0-9_]{1,15})""")
private val sitePages = setOf(
    "home", "explore", "notifications", "messages", "settings", "search", "compose", "i", "jobs", "login",
    "logout", "account", "tos", "privacy", "signup", "intent", "oauth", "authorize", "hashtag", "help", "share"
)
