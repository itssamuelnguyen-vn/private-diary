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

/** A list of one item holds more than [OutboxItem.MAX_RAW_LIST] strings. [what] names the list; no content. */
class TooManyStringsException(val what: String) : SerializationException("Too many $what in one item")

/**
 * A list of strings as any other in the file, but reading stops at the first one over [OutboxItem.MAX_RAW_LIST] (SPEC
 * 5.4): a line stuffed with millions of them never becomes a list in memory. Writing is not limited here; the writer
 * checks the item first.
 */
internal sealed class BoundedStrings(private val what: String) : KSerializer<List<String>> {
    private val plain = ListSerializer(String.serializer())
    override val descriptor: SerialDescriptor = plain.descriptor

    override fun serialize(encoder: Encoder, value: List<String>) = plain.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<String> = decoder.decodeStructure(descriptor) {
        val out = ArrayList<String>()
        while (true) {
            val index = decodeElementIndex(descriptor)
            if (index == CompositeDecoder.DECODE_DONE) break
            if (out.size == OutboxItem.MAX_RAW_LIST) throw TooManyStringsException(what)
            out += decodeStringElement(descriptor, index)
        }
        out
    }
}

internal object RawTags : BoundedStrings(OutboxItem.TAGS)

internal object RawAttachmentIds : BoundedStrings(OutboxItem.ATTACHMENTS)
