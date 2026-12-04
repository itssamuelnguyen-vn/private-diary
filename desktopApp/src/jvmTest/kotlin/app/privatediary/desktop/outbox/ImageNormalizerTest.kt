package app.privatediary.desktop.outbox

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * SPEC 4.4, 5.2: an image is turned upright by its EXIF orientation, shrunk to at most 2560 px on its long side and
 * re-encoded (JPEG, or WebP when it has transparency), which drops every EXIF field (GPS included).
 */
class ImageNormalizerTest {
    private val normalizer = ImageNormalizer()

    /** A [w]×[h] picture in four quadrants: top-left red, top-right green, bottom-left blue, bottom-right yellow. */
    private fun quadrants(w: Int, h: Int, format: EncodedImageFormat = EncodedImageFormat.JPEG): ByteArray {
        val surface = Surface.makeRasterN32Premul(w, h)
        val canvas = surface.canvas
        fun fill(color: Int, l: Int, t: Int) = canvas.drawRect(
            Rect.makeXYWH(l.toFloat(), t.toFloat(), w / 2f, h / 2f), Paint().apply { this.color = color },
        )
        fill(RED, 0, 0)
        fill(GREEN, w / 2, 0)
        fill(BLUE, 0, h / 2)
        fill(YELLOW, w / 2, h / 2)
        return checkNotNull(surface.makeImageSnapshot().encodeToData(format, 95)).bytes
    }

    /**
     * Test fixture writer, not an EXIF reader: inserts an APP1 "Exif" segment right after the JPEG SOI with IFD0 =
     * Orientation [orientation], ImageDescription [MARKER] and a GPS IFD with GPSLatitudeRef "N".
     */
    private fun withExif(jpeg: ByteArray, orientation: Int): ByteArray {
        val tiff = ByteArrayOutputStream()
        fun u16(v: Int) = tiff.write(byteArrayOf((v shr 8).toByte(), v.toByte()))
        fun u32(v: Int) = u16(v ushr 16).also { u16(v and 0xFFFF) }
        val description = (MARKER + "\u0000").encodeToByteArray()
        val ifd0Entries = 3
        val ifd0Size = 2 + ifd0Entries * 12 + 4
        val descriptionOffset = 8 + ifd0Size
        val gpsOffset = descriptionOffset + description.size
        tiff.write("MM".encodeToByteArray()); u16(0x2A); u32(8)
        u16(ifd0Entries)
        u16(0x010E); u16(2); u32(description.size); u32(descriptionOffset)
        u16(0x0112); u16(3); u32(1); u16(orientation); u16(0)
        u16(0x8825); u16(4); u32(1); u32(gpsOffset)
        u32(0)
        tiff.write(description)
        u16(1)
        u16(0x0001); u16(2); u32(2); tiff.write(byteArrayOf('N'.code.toByte(), 0, 0, 0))
        u32(0)
        val payload = "Exif\u0000\u0000".encodeToByteArray() + tiff.toByteArray()
        val length = payload.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + payload
        return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun decode(bytes: ByteArray): Bitmap = Codec.makeFromData(Data.makeFromBytes(bytes)).readPixels()

    private fun colorAt(bitmap: Bitmap, x: Int, y: Int): Int = bitmap.getColor(x, y)

    private fun near(expected: Int, actual: Int): Boolean =
        listOf(Color::getR, Color::getG, Color::getB).all { kotlin.math.abs(it(expected) - it(actual)) < 60 }

    private fun ByteArray.contains(text: String): Boolean {
        val needle = text.encodeToByteArray()
        return (0..size - needle.size).any { i -> needle.indices.all { this[i + it] == needle[it] } }
    }

    @Test
    fun `every EXIF orientation is turned upright`() {
        val source = quadrants(64, 32)
        // orientation to (top-left, top-right) colour once displayed upright
        val expected = mapOf(
            1 to (RED to GREEN), 2 to (GREEN to RED), 3 to (YELLOW to BLUE), 4 to (BLUE to YELLOW),
            5 to (RED to BLUE), 6 to (BLUE to RED), 7 to (YELLOW to GREEN), 8 to (GREEN to YELLOW),
        )
        for ((orientation, corners) in expected) {
            val out = normalizer.normalize(withExif(source, orientation))
            val swapped = orientation >= 5
            assertEquals(if (swapped) 32 to 64 else 64 to 32, out.width to out.height, "orientation $orientation")
            val bitmap = decode(out.bytes)
            assertEquals(out.width to out.height, bitmap.width to bitmap.height)
            assertTrue(near(corners.first, colorAt(bitmap, 2, 2)), "top-left, orientation $orientation")
            val topRight = colorAt(bitmap, bitmap.width - 3, 2)
            assertTrue(near(corners.second, topRight), "top-right, orientation $orientation")
        }
    }

    @Test
    fun `no EXIF and no GPS survive the re-encoding`() {
        val input = withExif(quadrants(64, 32), 6)
        assertTrue(input.contains("Exif") && input.contains(MARKER))
        val out = normalizer.normalize(input)
        assertEquals("image/jpeg", out.mime)
        assertFalse(out.bytes.contains("Exif"))
        assertFalse(out.bytes.contains(MARKER))
        assertFalse(out.bytes.contains("http://ns.adobe.com/xap"))
    }

    @Test
    fun `the long side is shrunk to 2560 px keeping the aspect ratio`() {
        val out = normalizer.normalize(quadrants(5000, 1000, EncodedImageFormat.PNG))
        assertEquals(2560 to 512, out.width to out.height)
        val tall = normalizer.normalize(quadrants(1000, 3000, EncodedImageFormat.PNG))
        assertEquals(853 to 2560, tall.width to tall.height)
    }

    @Test
    fun `a small image keeps its size`() {
        val out = normalizer.normalize(quadrants(800, 600))
        assertEquals(800 to 600, out.width to out.height)
    }

    @Test
    fun `a picture with transparency becomes WebP, an opaque PNG becomes JPEG`() {
        val surface = Surface.makeRasterN32Premul(40, 40)
        surface.canvas.clear(Color.TRANSPARENT)
        surface.canvas.drawRect(Rect.makeXYWH(0f, 0f, 20f, 20f), Paint().apply { color = RED })
        val transparent = checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)).bytes
        val webp = normalizer.normalize(transparent)
        assertEquals("image/webp", webp.mime)
        assertEquals(EncodedImageFormat.WEBP, Codec.makeFromData(Data.makeFromBytes(webp.bytes)).encodedImageFormat)
        val jpeg = normalizer.normalize(quadrants(40, 40, EncodedImageFormat.PNG))
        assertEquals("image/jpeg", jpeg.mime)
        assertEquals(EncodedImageFormat.JPEG, Codec.makeFromData(Data.makeFromBytes(jpeg.bytes)).encodedImageFormat)
    }

    @Test
    fun `bytes that are not an image are refused`() {
        assertFailsWith<ImageException.NotAnImage> { normalizer.normalize("not an image".encodeToByteArray()) }
        assertFailsWith<ImageException.NotAnImage> { normalizer.normalize(ByteArray(0)) }
        val jpeg = quadrants(64, 32)
        assertFailsWith<ImageException.NotAnImage> { normalizer.normalize(jpeg.copyOf(40)) }
    }

    @Test
    fun `a file above the input limit is refused before decoding`() {
        val small = ImageNormalizer(maxInputBytes = 1000)
        assertFailsWith<ImageException.TooLarge> { small.normalize(ByteArray(1001)) }
    }

    @Test
    fun `too many pixels or a side above 16384 px are refused`() {
        assertFailsWith<ImageException.TooLarge> {
            ImageNormalizer(maxSourcePixels = 1000).normalize(quadrants(50, 50, EncodedImageFormat.PNG))
        }
        assertFailsWith<ImageException.TooLarge> { normalizer.normalize(quadrants(16386, 2, EncodedImageFormat.PNG)) }
    }

    @Test
    fun `toString holds no image data`() {
        assertEquals("NormalizedImage(image/jpeg, 64x32)", normalizer.normalize(quadrants(64, 32)).toString())
    }

    private companion object {
        val RED = Color.makeRGB(230, 20, 20)
        val GREEN = Color.makeRGB(20, 200, 20)
        val BLUE = Color.makeRGB(20, 20, 230)
        val YELLOW = Color.makeRGB(240, 230, 20)
        const val MARKER = "PD-EXIF-MARKER-GPS-21.0285N"
    }
}
