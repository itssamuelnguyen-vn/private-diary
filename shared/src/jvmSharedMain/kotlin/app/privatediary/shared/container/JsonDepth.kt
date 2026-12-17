package app.privatediary.shared.container

/**
 * SPEC 5.4, 7.1: how deep the JSON of a backup or a package may be nested. The formats need 3; the rest is room for
 * later versions, whose unknown keys are skipped. Skipping costs memory for every level, so a file of brackets alone
 * could use up the phone's.
 */
internal object JsonDepth {
    const val MAX = 16

    private const val QUOTE = '"'.code.toByte()
    private const val BACKSLASH = '\\'.code.toByte()
    private val OPEN = setOf('['.code.toByte(), '{'.code.toByte())
    private val CLOSE = setOf(']'.code.toByte(), '}'.code.toByte())

    /**
     * Refuses [json] (UTF-8) nested deeper than [MAX] before anything decodes it: one pass, nothing allocated. Brackets
     * inside strings do not count. Whether it is JSON at all is left to the decoder.
     */
    fun check(json: ByteArray, errors: ContainerErrors) {
        var depth = 0
        var inString = false
        var i = 0
        while (i < json.size) {
            val b = json[i]
            when {
                inString && b == BACKSLASH -> i++ // the next one is escaped
                b == QUOTE -> inString = !inString
                inString -> Unit
                b in OPEN -> if (++depth > MAX) throw errors.tooLarge("nesting")
                b in CLOSE -> if (depth > 0) depth-- // one too many is for the decoder to refuse
            }
            i++
        }
    }
}
