package app.privatediary.data.export

import app.privatediary.domain.ExportEntry
import app.privatediary.domain.ExportPhoto
import app.privatediary.domain.ExportReport
import app.privatediary.domain.ExportSource
import app.privatediary.domain.ExportWriter
import app.privatediary.security.SessionLockedException
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.wipe
import java.io.IOException
import java.io.OutputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Entries as Markdown (SPEC 4.5, 4.15): `2026-12-16-di-cho.md` each, with the date, title, mood, favourite and tags on
 * top, and the photos in `photos/`. Everything goes straight to the given stream: no file of the app, and one entry and
 * one photo in memory at a time (a photo is wiped once it is written).
 */
class MarkdownZip : ExportWriter {
    override fun writeAll(out: OutputStream, source: ExportSource): ExportReport {
        // Closed, not only finished: the compressor gives back its memory, which held plain text.
        ZipOutputStream(out).use { zip ->
            val written = Written(zip, source)
            source.entries().forEach(written::add)
            return written.report()
        }
    }

    override fun writeOne(out: OutputStream, entry: ExportEntry, source: ExportSource): ExportReport {
        if (entry.photos.isNotEmpty()) {
            ZipOutputStream(out).use { zip ->
                val written = Written(zip, source)
                written.add(entry)
                return written.report()
            }
        }
        out.write(markdown(entry, emptyList()).toByteArray())
        out.flush()
        return ExportReport(entries = 1, photos = 0, lostPhotos = 0)
    }

    private class Written(private val zip: ZipOutputStream, private val source: ExportSource) {
        private val names = HashSet<String>()
        private var entries = 0
        private var photos = 0
        private var lost = 0

        fun add(entry: ExportEntry) {
            val name = freeName(fileName(entry))
            val links = entry.photos.mapIndexed { i, photo ->
                addPhoto("photos/$name-${i + 1}.${extension(photo)}", photo)
            }
            zip.putNextEntry(ZipEntry("$name.md"))
            zip.write(markdown(entry, links).toByteArray())
            zip.closeEntry()
            entries++
        }

        /** The path of the photo in the ZIP, or null when its file is lost or damaged: the rest is exported anyway. */
        private fun addPhoto(path: String, photo: ExportPhoto): String? {
            val bytes = try {
                source.photo(photo.id)
            } catch (e: SessionLockedException) {
                throw e
            } catch (expected: IOException) {
                null
            } catch (expected: CryptoException) {
                null
            }
            if (bytes == null) {
                lost++
                return null
            }
            try {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            } finally {
                bytes.wipe()
            }
            photos++
            return path
        }

        /** Two entries of a day with the same title get `-2`, `-3`; file systems that ignore case included. */
        private fun freeName(wanted: String): String {
            var name = wanted
            var next = 2
            while (!names.add(name)) name = "$wanted-${next++}"
            return name
        }

        fun report() = ExportReport(entries, photos, lost)
    }

    companion object {
        private const val MAX_SLUG = 50
        private val NOT_PLAIN = Regex("[^a-z0-9]+")
        private val MARKS = Regex("\\p{M}+")

        /** `2026-12-16-di-cho`: the date and the title in plain letters, safe on every file system. No extension. */
        fun fileName(entry: ExportEntry): String {
            val title = entry.title.lowercase(Locale.ROOT).replace('đ', 'd')
            val letters = Normalizer.normalize(title, Normalizer.Form.NFD)
            val slug = letters.replace(MARKS, "").replace(NOT_PLAIN, "-").trim('-').take(MAX_SLUG).trim('-')
            return if (slug.isEmpty()) entry.date else entry.date + "-" + slug
        }

        private fun extension(photo: ExportPhoto) = when (photo.mime) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "bin"
        }

        /** The entry with its fields on top (YAML, as most Markdown apps read it). [links]: null for a lost photo. */
        internal fun markdown(entry: ExportEntry, links: List<String?>): String = buildString {
            append("---\n")
            append("date: ").append(entry.date).append('\n')
            if (entry.title.isNotBlank()) append("title: ").append(quoted(entry.title)).append('\n')
            entry.mood?.let { append("mood: ").append(it).append('\n') }
            if (entry.favorite) append("favorite: true\n")
            if (entry.tags.isNotEmpty()) entry.tags.joinTo(this, ", ", "tags: [", "]\n", transform = ::quoted)
            append("---\n\n")
            if (entry.title.isNotBlank()) append("# ").append(entry.title.replace('\n', ' ')).append("\n\n")
            append(entry.body)
            if (links.isNotEmpty()) append("\n\n")
            links.forEachIndexed { i, path ->
                if (path == null) append("[photo ${i + 1}: lost]\n") else append("![${i + 1}]($path)\n")
            }
            if (!endsWith('\n')) append('\n')
        }

        /** A YAML string in double quotes: nothing in it can be read as another field. */
        private fun quoted(text: String): String = buildString {
            append('"')
            for (c in text) {
                when {
                    c == '"' || c == '\\' -> append('\\').append(c)
                    c.isISOControl() || c.code in LINE_BREAKS -> append(' ')
                    else -> append(c)
                }
            }
            append('"')
        }

        /** The line and paragraph separators of Unicode, which YAML reads as line breaks. */
        private val LINE_BREAKS = 0x2028..0x2029
    }
}
