package app.privatediary.domain

import java.io.IOException

/** A diary to export, in memory. [onEntry] and [onPhoto] run before each one is read (to lock or cancel there). */
internal class FakeExportSource(vararg entries: ExportEntry) : ExportSource {
    private val diary = entries.withIndex().associate { (i, e) -> "e${i + 1}" to e }
    val photos = mutableMapOf<String, ByteArray>()

    /** The arrays handed out, which the writer must wipe. */
    val given = mutableListOf<ByteArray>()
    var onEntry: (Int) -> Unit = {}
    var onPhoto: (String) -> Unit = {}

    override fun entries(): Sequence<ExportEntry> = sequence {
        diary.values.forEachIndexed { i, e ->
            onEntry(i + 1)
            yield(e)
        }
    }

    override fun entry(id: String): ExportEntry? = diary[id]

    override fun photo(id: String): ByteArray {
        onPhoto(id)
        return photos[id]?.copyOf()?.also { given += it } ?: throw IOException("lost")
    }
}

// TEST FIXTURE ONLY — not real diary data
internal fun exportEntry(
    title: String,
    body: String = "nội dung",
    mood: Int? = null,
    favorite: Boolean = false,
    tags: List<String> = emptyList(),
    photos: List<ExportPhoto> = emptyList(),
) = ExportEntry("2026-12-16", title, body, mood, favorite, tags, photos)
