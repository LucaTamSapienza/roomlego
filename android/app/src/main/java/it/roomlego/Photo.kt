package it.roomlego

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.ResolutionInfo
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.atan
import kotlin.math.min
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfInt
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun horizontalFov(camera: CameraInfo, resolution: ResolutionInfo?): Double {
    val info = Camera2CameraInfo.from(camera)
    val sensor = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    val focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        ?.firstOrNull()
    val crop = resolution?.cropRect
    if (sensor == null || focal == null || focal <= 0 || crop == null) return 60.0
    val ratio = crop.width().toDouble() / crop.height()
    val portraitWidth = min(sensor.height.toDouble(), sensor.width / ratio)
    return Math.toDegrees(2 * atan(portraitWidth / (2 * focal)))
}

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
internal fun realtimeTimestamps(camera: CameraInfo): Boolean =
    Camera2CameraInfo.from(camera).getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
        CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME

private val opencvReady by lazy { OpenCVLoader.initLocal() }

fun resizeJpeg(input: File, output: File) {
    check(opencvReady) { "OpenCV non disponibile." }
    val image = Imgcodecs.imread(input.path, Imgcodecs.IMREAD_COLOR or Imgcodecs.IMREAD_IGNORE_ORIENTATION)
    val reduced = Mat()
    val options = MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 85)
    try {
        check(!image.empty()) { "JPEG illeggibile." }
        val factor = min(1.0, 960.0 / maxOf(image.width(), image.height()))
        Imgproc.resize(image, reduced, Size(), factor, factor, Imgproc.INTER_AREA)
        check(Imgcodecs.imwrite(output.path, reduced, options))
    } finally {
        options.release()
        reduced.release()
        image.release()
    }
}

fun checkPhoto(file: File): Boolean {
    check(opencvReady) { "OpenCV non disponibile." }
    val gray = Imgcodecs.imread(file.path, Imgcodecs.IMREAD_GRAYSCALE)
    val laplacian = Mat()
    val average = MatOfDouble()
    val deviation = MatOfDouble()
    val sharp = try {
        check(!gray.empty()) { "Foto illeggibile." }
        Imgproc.Laplacian(gray, laplacian, CvType.CV_64F)
        Core.meanStdDev(laplacian, average, deviation)
        val sigma = deviation.toArray().first()
        isSharp(sigma * sigma)
    } finally {
        gray.release()
        laplacian.release()
        average.release()
        deviation.release()
    }
    rotateJpeg(file, ExifInterface(file).rotationDegrees)
    return sharp
}

internal fun rotateJpeg(file: File, rotation: Int) {
    if (rotation == 0) return
    val source = BitmapFactory.decodeFile(file.path) ?: error("Foto illeggibile.")
    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
    val upright = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    try {
        file.outputStream().use { check(upright.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
    } finally {
        upright.recycle()
        source.recycle()
    }
}

// I JPEG nella cartella della scansione sono già orientati da checkPhoto.
fun thumbnail(file: File, maxSize: Int = 960): Bitmap {
    require(maxSize in 1..960)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    require(options.outMimeType == "image/jpeg") { "Foto illeggibile." }
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > maxSize) {
        options.inSampleSize *= 2
    }
    options.inJustDecodeBounds = false
    return requireNotNull(BitmapFactory.decodeFile(file.path, options)) { "Foto illeggibile." }
}
