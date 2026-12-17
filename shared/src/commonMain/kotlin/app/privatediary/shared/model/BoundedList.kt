package app.privatediary.shared.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure

/** A list of a backup or a package holds more elements than its limit. [what] names the list; no content. */
class TooManyElementsException(val what: String) : SerializationException("Too many $what")

/**
 * A list as any other in the file, but reading stops at the first element over [max] (SPEC 5.4, 7.1): a file stuffed
 * with millions of them never becomes a list in memory. Writing is not limited here; the writer checks first.
 */
internal open class BoundedList<T>(
    private val element: KSerializer<T>,
    private val max: Int,
    private val what: String,
) : KSerializer<List<T>> {
    private val plain = ListSerializer(element)
    override val descriptor: SerialDescriptor = plain.descriptor

    override fun serialize(encoder: Encoder, value: List<T>) = plain.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<T> = decoder.decodeStructure(descriptor) {
        val out = ArrayList<T>()
        while (true) {
            val index = decodeElementIndex(descriptor)
            if (index == CompositeDecoder.DECODE_DONE) break
            if (out.size == max) throw TooManyElementsException(what)
            out += decodeSerializableElement(descriptor, index, element)
        }
        out
    }
}

internal object RawTags : BoundedList<String>(String.serializer(), OutboxItem.MAX_RAW_LIST, OutboxItem.TAGS)

internal object RawAttachmentIds :
    BoundedList<String>(String.serializer(), OutboxItem.MAX_RAW_LIST, OutboxItem.ATTACHMENTS)

internal object EntryTagIds : BoundedList<String>(String.serializer(), BackupEntry.MAX_LIST, "tags of one entry")

internal object EntryAttachmentIds :
    BoundedList<String>(String.serializer(), BackupEntry.MAX_LIST, "images of one entry")
