package app.privatediary.data.photo

import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PENDING-DEVICE "BẮT BUỘC trước khi dùng ảnh thật": photos taken with the phone's own camera (JPEG or HEIC, with a GPS
 * position) go through the app's pipeline and come out with no EXIF, GPS or XMP left, upright. Run by hand with the
 * folder of the photos, copied where the app can read them:
 * `am instrument -e realPhotos /sdcard/Android/data/app.privatediary.debug/files/real ...`. Skipped without it (CI).
 * Prints counts and sizes only, never a position.
 */
@RunWith(AndroidJUnit4::class)
class RealPhotoInstrumentedTest {
    private val codec = AndroidPhotoCodec()

    @Test
    fun realCameraPhotosLoseEveryMetadataBlockAndStayUpright() {
        val folder = InstrumentationRegistry.getArguments().getString("realPhotos")
        assumeTrue("no realPhotos argument", folder != null)
        val photos = File(checkNotNull(folder)).listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }
        assertTrue(photos.isNotEmpty(), "no photo in $folder")
        var withGps = 0
        for (file in photos) {
            val source = ExifInterface(file.path)
            if (source.getLatLong(FloatArray(2))) withGps++
            val orientation = source.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            val turned = orientation in TURNED
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val photo = codec.normalize(file.readBytes())
            assertFalse(TestImages.contains(photo.bytes, TestImages.EXIF_HEADER), "${file.name}: EXIF left")
            assertFalse(TestImages.contains(photo.bytes, TestImages.XMP_NAMESPACE), "${file.name}: XMP left")
            assertFalse(TestImages.contains(photo.bytes, "GPS".encodeToByteArray()), "${file.name}: GPS left")
            // Upright: the stored orientation is applied, so a turned photo swaps its sides.
            val portraitSource = if (turned) bounds.outWidth > bounds.outHeight else bounds.outHeight > bounds.outWidth
            assertEquals(portraitSource, photo.height > photo.width, "${file.name}: not upright")
            println("REALPHOTO ${file.name}: ${photo.format} ${photo.width}x${photo.height}, turned=$turned")
        }
        println("REALPHOTO ${photos.size} photos, $withGps with a GPS position at the source")
        assertTrue(withGps > 0, "no source photo had a GPS position: turn location on for the camera")
    }

    private companion object {
        /** EXIF orientations that turn the picture a quarter: its width and height swap. */
        val TURNED = setOf(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
        )
    }
}
