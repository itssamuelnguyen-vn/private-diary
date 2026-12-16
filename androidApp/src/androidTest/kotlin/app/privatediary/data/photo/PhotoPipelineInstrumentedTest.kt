package app.privatediary.data.photo

import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.PhotoException
import app.privatediary.domain.PhotoFormat
import kotlin.math.max
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.4 (phase 3a) on the phone, with the platform's ImageDecoder and encoders: a JPEG carrying EXIF orientation 6
 * and a GPS position comes out upright, its long edge 2560 px, with no EXIF block left; a picture with transparency
 * becomes a WebP that keeps it; an opaque PNG becomes a JPEG; a small picture is never upscaled; a source above the
 * limits is refused from its header.
 */
@RunWith(AndroidJUnit4::class)
class PhotoPipelineInstrumentedTest {
    private val codec = AndroidPhotoCodec()

    @Test
    fun exifOrientationIsAppliedAndEveryExifBlockIsStripped() {
        val input = TestImages.jpegWithExif(3000, 1000)
        assertTrue(TestImages.contains(input, TestImages.EXIF_HEADER), "the fixture has no EXIF")
        val photo = codec.normalize(input)
        assertEquals(PhotoFormat.JPEG, photo.format)
        assertEquals(0xFF.toByte(), photo.bytes[0])
        assertEquals(0xD8.toByte(), photo.bytes[1])
        assertFalse(TestImages.contains(photo.bytes, TestImages.EXIF_HEADER), "EXIF (with GPS) left in the output")
        // Upright: 3000 x 1000 turned a quarter clockwise is 1000 x 3000, shrunk to a long edge of 2560.
        assertEquals(2560, photo.height)
        assertEquals(853, photo.width, "width ${photo.width}")
        val decoded = BitmapFactory.decodeByteArray(photo.bytes, 0, photo.bytes.size)
        assertEquals(2560, max(decoded.width, decoded.height))
        assertEquals(photo.width, decoded.width)
        // The stored left (red) half is the top once turned clockwise; the right (blue) half the bottom.
        val top = decoded.getPixel(decoded.width / 2, decoded.height / 4)
        val bottom = decoded.getPixel(decoded.width / 2, decoded.height * 3 / 4)
        assertTrue(Color.red(top) > 200 && Color.blue(top) < 60, "top is not red: ${Integer.toHexString(top)}")
        assertTrue(Color.blue(bottom) > 200 && Color.red(bottom) < 60, "bottom is not blue")
        decoded.recycle()
    }

    @Test
    fun theGainMapOfAnUltraHdrPhotoAndItsXmpAreDropped() {
        assumeTrue("gain maps exist from Android 14 on", Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        val input = TestImages.ultraHdrJpeg(800, 600)
        assertTrue(TestImages.contains(input, TestImages.XMP_NAMESPACE), "the fixture has no XMP gain map")
        val photo = codec.normalize(input)
        assertFalse(TestImages.contains(photo.bytes, TestImages.XMP_NAMESPACE), "XMP left in the output")
        val shown = codec.decode(input, 256)
        assertFalse(shown.hasGainmap(), "a gain map stays in RAM, where nothing erases it")
        shown.drop()
    }

    @Test
    fun aPictureWithTransparencyBecomesAWebpThatKeepsIt() {
        val photo = codec.normalize(TestImages.pngWithTransparency(400, 300))
        assertEquals(PhotoFormat.WEBP, photo.format)
        assertEquals("RIFF", photo.bytes.copyOfRange(0, 4).decodeToString())
        assertEquals("WEBP", photo.bytes.copyOfRange(8, 12).decodeToString())
        assertEquals(400, photo.width, "a small picture is never upscaled")
        assertEquals(300, photo.height)
        val decoded = BitmapFactory.decodeByteArray(photo.bytes, 0, photo.bytes.size)
        assertEquals(0, Color.alpha(decoded.getPixel(10, 150)), "the transparent half became opaque")
        assertEquals(255, Color.alpha(decoded.getPixel(390, 150)))
        decoded.recycle()
    }

    @Test
    fun anOpaquePngBecomesAJpeg() {
        assertEquals(PhotoFormat.JPEG, codec.normalize(TestImages.opaquePng(200, 100)).format)
    }

    @Test
    fun aSourceAboveTheLimitsIsRefusedFromItsHeader() {
        assertFailsWith<PhotoException.TooLarge> { codec.normalize(TestImages.opaquePng(16_385, 1)) }
    }

    @Test
    fun bytesThatAreNoPictureAreRefused() {
        assertFailsWith<PhotoException.NotAnImage> { codec.normalize(ByteArray(1_000) { it.toByte() }) }
    }

    @Test
    fun aTruncatedPictureIsRefused() {
        val input = TestImages.jpegWithExif(800, 600)
        assertFailsWith<PhotoException.NotAnImage> { codec.normalize(input.copyOf(input.size / 2)) }
    }

    @Test
    fun aDisplayDecodeHonoursItsSize() {
        val bitmap = codec.decode(TestImages.jpegWithExif(3000, 1000), 256)
        assertEquals(256, max(bitmap.width, bitmap.height))
        assertTrue(bitmap.isMutable, "a display bitmap must be erasable")
        bitmap.drop()
        assertTrue(bitmap.isRecycled)
    }
}
