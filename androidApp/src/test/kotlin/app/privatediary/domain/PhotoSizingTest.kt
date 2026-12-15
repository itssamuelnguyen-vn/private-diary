package app.privatediary.domain

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

/** SPEC 4.4 (phase 3a): long edge at most 2560 px, never upscaled; source limits as on the desktop (SPEC 5.2). */
class PhotoSizingTest {
    @Test
    fun `a landscape photo is shrunk so its long edge is 2560`() {
        assertEquals(PixelSize(2560, 1920), PhotoSizing.targetSize(4000, 3000))
    }

    @Test
    fun `a portrait photo is shrunk on its height`() {
        assertEquals(PixelSize(1440, 2560), PhotoSizing.targetSize(3024, 5376))
    }

    @Test
    fun `a photo already small enough is never upscaled`() {
        assertEquals(PixelSize(800, 600), PhotoSizing.targetSize(800, 600))
        assertEquals(PixelSize(2560, 2560), PhotoSizing.targetSize(2560, 2560))
    }

    @Test
    fun `a very thin panorama keeps at least one pixel`() {
        assertEquals(PixelSize(2560, 1), PhotoSizing.targetSize(16_000, 2))
    }

    @Test
    fun `a smaller display size is honoured`() {
        assertEquals(PixelSize(320, 240), PhotoSizing.targetSize(4000, 3000, maxEdge = 320))
    }

    @Test
    fun `sources above 16384 px on an edge or 100 megapixels are refused`() {
        assertTrue(PhotoSizing.sourceAllowed(16_384, 6_000))
        assertFalse(PhotoSizing.sourceAllowed(16_385, 10))
        assertFalse(PhotoSizing.sourceAllowed(10, 16_385))
        assertTrue(PhotoSizing.sourceAllowed(10_000, 10_000))
        assertFalse(PhotoSizing.sourceAllowed(10_000, 10_001))
        assertFalse(PhotoSizing.sourceAllowed(0, 10))
    }

    @Test
    fun `transparency gives WebP, an opaque picture JPEG`() {
        assertEquals(PhotoFormat.WEBP, PhotoSizing.format(hasTransparency = true))
        assertEquals("image/webp", PhotoSizing.format(hasTransparency = true).mime)
        assertEquals(PhotoFormat.JPEG, PhotoSizing.format(hasTransparency = false))
        assertEquals("image/jpeg", PhotoSizing.format(hasTransparency = false).mime)
    }

    @Test
    fun `an entry takes at most 20 photos`() {
        assertEquals(20, PhotoSizing.remaining(0))
        assertEquals(1, PhotoSizing.remaining(19))
        assertEquals(0, PhotoSizing.remaining(20))
        assertEquals(0, PhotoSizing.remaining(23))
    }

    @Test
    fun `the limits match the desktop`() {
        assertEquals(64 * 1024 * 1024, PhotoSizing.MAX_INPUT_BYTES)
        assertEquals(85, PhotoSizing.QUALITY)
    }
}
