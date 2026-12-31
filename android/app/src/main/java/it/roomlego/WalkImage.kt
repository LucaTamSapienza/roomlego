package it.roomlego

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import androidx.core.graphics.scale
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame as ArFrame
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

// Only plain data leaves the GL thread. The ARCore image must be closed before
// the next update, even if a plane is truncated or the device loses tracking.
internal data class WalkImage(
    val frame: Frame, val rotation: Int, val width: Int, val height: Int,
    val y: ByteArray, val u: ByteArray, val v: ByteArray
) {
    fun encode(): WalkPhoto {
        val colors = IntArray(width * height)
        for (row in 0 until height) {
            for (col in 0 until width) {
                val index = row * width + col
                val uvIndex = (row / 2) * (width / 2) + col / 2
                val luma = ((y[index].toInt() and 255) - 16).coerceAtLeast(0)
                val blue = (u[uvIndex].toInt() and 255) - 128
                val red = (v[uvIndex].toInt() and 255) - 128
                val r = ((298 * luma + 409 * red + 128) shr 8).coerceIn(0, 255)
                val g = ((298 * luma - 100 * blue - 208 * red + 128) shr 8).coerceIn(0, 255)
                val b = ((298 * luma + 516 * blue + 128) shr 8).coerceIn(0, 255)
                colors[index] = (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val original = Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
        val factor = minOf(1.0, 960.0 / maxOf(width, height))
        val reduced = original.scale((width * factor).roundToInt(),
            (height * factor).roundToInt(), true)
        if (reduced !== original) original.recycle()
        val portrait = Bitmap.createBitmap(reduced, 0, 0, reduced.width, reduced.height,
            Matrix().apply { setRotate(rotation.toFloat()) }, false)
        if (portrait !== reduced) reduced.recycle()
        try {
            check(portrait.height > portrait.width)
            val bytes = ByteArrayOutputStream()
            check(portrait.compress(Bitmap.CompressFormat.JPEG, 85, bytes))
            return WalkPhoto(frame, bytes.toByteArray())
        } finally {
            portrait.recycle()
        }
    }
}

private fun Image.Plane.copyPixels(width: Int, height: Int): ByteArray {
    val source = buffer.duplicate()
    val start = source.position()
    val bytes = ByteArray(width * height)
    for (row in 0 until height) {
        val offset = start + row * rowStride
        if (pixelStride == 1) {
            source.position(offset)
            source.get(bytes, row * width, width)
        } else {
            for (col in 0 until width) {
                bytes[row * width + col] = source.get(offset + col * pixelStride)
            }
        }
    }
    return bytes
}

internal fun ArFrame.walkImage(index: Int, room: Dimensions, points: List<FloorPoint>): WalkImage? {
    val raw = camera.imageIntrinsics
    val (width, height) = raw.imageDimensions
    val (fx, fy) = raw.focalLength
    val (cx, cy) = raw.principalPoint
    val view = FloatArray(4)
    transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, floatArrayOf(0f, 0f, width.toFloat(), 0f),
        Coordinates2d.VIEW, view)
    val rotation = portraitRotation(width, height, view[2] - view[0], view[3] - view[1]) ?: return null
    val pose = FloatArray(16)
    camera.pose.toMatrix(pose, 0)
    val intrinsics = RawIntrinsics(width, height, fx.toDouble(), fy.toDouble(), cx.toDouble(), cy.toDouble())
    val frame = walkFrame(index, room, points, pose, intrinsics, rotation) ?: return null
    acquireCameraImage().use { image ->
        require(image.timestamp > 0 && (image.timestamp == timestamp || image.timestamp == androidCameraTimestamp))
        require(image.format == ImageFormat.YUV_420_888 &&
            image.width == width && image.height == height && width % 2 == 0 && height % 2 == 0)
        val planes = image.planes
        return WalkImage(frame, rotation, width, height, planes[0].copyPixels(width, height),
            planes[1].copyPixels(width / 2, height / 2), planes[2].copyPixels(width / 2, height / 2))
    }
}
