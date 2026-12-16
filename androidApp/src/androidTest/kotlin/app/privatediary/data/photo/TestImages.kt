package app.privatediary.data.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Gainmap
import android.graphics.Paint
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Test pictures made in RAM (never written to disk): a JPEG with an EXIF block holding orientation 6 ("rotate 90°
 * clockwise to view") and a GPS position, and pictures with transparency. Content is synthetic.
 */
object TestImages {
    /** [width] x [height], left half red, right half blue, JPEG with EXIF orientation 6 and GPS latitude 21°1'30" N. */
    fun jpegWithExif(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        paint.color = Color.RED
        canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), paint)
        paint.color = Color.BLUE
        canvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), paint)
        val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        bitmap.recycle()
        return insertAfterSoi(jpeg, app1Exif())
    }

    /** An Ultra HDR JPEG, as recent cameras make: a gain map is stored with the picture, described by an XMP block. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun ultraHdrJpeg(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.GRAY)
        val contents = Bitmap.createBitmap(width / 2, height / 2, Bitmap.Config.ARGB_8888)
        contents.eraseColor(Color.WHITE)
        bitmap.gainmap = Gainmap(contents)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
            .also { bitmap.recycle() }
    }

    /** A PNG of [width] x [height]: the left half fully transparent, the right half opaque green. */
    fun pngWithTransparency(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        val green = Paint().apply { color = Color.GREEN }
        Canvas(bitmap).drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), green)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            .also { bitmap.recycle() }
    }

    /** An opaque PNG (its alpha channel unused). */
    fun opaquePng(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.GRAY)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            .also { bitmap.recycle() }
    }

    /** True when [data] contains [part]. */
    fun contains(data: ByteArray, part: ByteArray): Boolean =
        part.isNotEmpty() && part.size <= data.size &&
            (0..data.size - part.size).any { i -> part.indices.all { j -> data[i + j] == part[j] } }

    val XMP_NAMESPACE = "http://ns.adobe.com/".encodeToByteArray()
    val EXIF_HEADER = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0) // "Exif\0\0"

    private fun insertAfterSoi(jpeg: ByteArray, segment: ByteArray): ByteArray {
        check(jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "not a JPEG" }
        return jpeg.copyOfRange(0, 2) + segment + jpeg.copyOfRange(2, jpeg.size)
    }

    /** APP1 "Exif": IFD0 with Orientation = 6 and a GPS IFD with GPSLatitudeRef "N" and GPSLatitude. */
    private fun app1Exif(): ByteArray {
        val tiff = ByteBuffer.allocate(TIFF_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        tiff.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(IFD0)
        // IFD0: 2 entries
        tiff.putShort(2)
        tiff.putShort(0x0112).putShort(SHORT).putInt(1).putShort(6).putShort(0) // Orientation: rotate 90 CW
        tiff.putShort(0x8825.toShort()).putShort(LONG).putInt(1).putInt(GPS_IFD) // GPSInfo IFD pointer
        tiff.putInt(0)
        // GPS IFD: 2 entries
        tiff.putShort(2)
        tiff.putShort(0x0001).putShort(ASCII).putInt(2).put('N'.code.toByte()).put(0).put(0).put(0)
        tiff.putShort(0x0002).putShort(RATIONAL).putInt(3).putInt(GPS_DATA)
        tiff.putInt(0)
        for ((num, den) in listOf(21 to 1, 1 to 1, 30 to 1)) tiff.putInt(num).putInt(den)
        val payload = EXIF_HEADER + tiff.array()
        val length = payload.size + 2
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + payload
    }

    private const val SHORT: Short = 3
    private const val LONG: Short = 4
    private const val ASCII: Short = 2
    private const val RATIONAL: Short = 5
    private const val IFD0 = 8
    private const val GPS_IFD = IFD0 + 2 + 2 * 12 + 4
    private const val GPS_DATA = GPS_IFD + 2 + 2 * 12 + 4
    private const val TIFF_SIZE = GPS_DATA + 3 * 8
}
