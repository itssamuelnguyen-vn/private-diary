package app.privatediary.data

/** What SQLite gives back for half of a surrogate pair. */
private const val REPLACEMENT = 0xFFFD

/**
 * This text as SQLite keeps it: half a surrogate pair (an emoji cut in two, as some apps copy it) becomes the
 * replacement character, everything else stays.
 */
internal fun String.wellFormed(): String {
    if (indices.none(::isHalf)) return this
    return String(CharArray(length) { i -> if (isHalf(i)) REPLACEMENT.toChar() else this[i] })
}

private fun String.isHalf(i: Int): Boolean = when {
    this[i].isHighSurrogate() -> getOrNull(i + 1)?.isLowSurrogate() != true
    this[i].isLowSurrogate() -> getOrNull(i - 1)?.isHighSurrogate() != true
    else -> false
}
