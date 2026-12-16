package app.privatediary.desktop.outbox

/** Half a surrogate pair cannot be written as UTF-8; this is what stands for it. */
private const val REPLACEMENT = 0xFFFD

/** This text as it reads back from the disk (an emoji cut in two, as some apps copy it, is replaced; SPEC 4.4). */
internal fun String.wellFormed(): String {
    if (indices.none(::isHalf)) return this
    return String(CharArray(length) { i -> if (isHalf(i)) REPLACEMENT.toChar() else this[i] })
}

private fun String.isHalf(i: Int): Boolean = when {
    this[i].isHighSurrogate() -> getOrNull(i + 1)?.isLowSurrogate() != true
    this[i].isLowSurrogate() -> getOrNull(i - 1)?.isHighSurrogate() != true
    else -> false
}
