package local.wetypemiuix

internal data class SwipeLine(val start: Int, val end: Int, val removeStart: Int, val removeEnd: Int)

// Offsets use UTF-16 like InputConnection. A CRLF separator belongs to the preceding logical line.
internal fun currentLine(text: CharSequence, cursor: Int): SwipeLine? {
    if (cursor !in 0..text.length) return null
    val position = if (cursor in 1 until text.length && text[cursor - 1] == '\r' && text[cursor] == '\n') cursor - 1 else cursor
    fun separator(index: Int) = text[index] == '\n' || text[index] == '\r'
    var start = position
    while (start > 0 && !separator(start - 1)) start--
    var end = position
    while (end < text.length && !separator(end)) end++
    if (end < text.length) {
        val size = if (text[end] == '\r' && text.getOrNull(end + 1) == '\n') 2 else 1
        return SwipeLine(start, end, start, end + size)
    }
    val previous = when {
        start == 0 -> 0
        start >= 2 && text[start - 2] == '\r' && text[start - 1] == '\n' -> 2
        else -> 1
    }
    return SwipeLine(start, end, start - previous, end)
}
