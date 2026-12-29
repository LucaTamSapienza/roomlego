package it.roomlego

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

val demoUsers = listOf("luca", "giovanni", "outsider")

fun generateTestBurst(burst: Burst) {
    val bitmap = androidx.core.graphics.createBitmap(1280, 1600)
    val canvas = Canvas(bitmap)
    canvas.scale(2f, 2f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 42f
    }
    try {
        repeat(FRAME_COUNT) { index ->
            val angle = targetAngle(index)
            canvas.drawColor(Color.rgb(20, 54 + index * 12, 72))
            canvas.drawText("RoomLego · TEST", 44f, 130f, paint)
            canvas.drawText("Immagine ${index + 1} / 8", 44f, 210f, paint)
            canvas.drawText("$angle°", 44f, 290f, paint)
            canvas.drawCircle(320f, 530f, 55f + index * 9f, paint)
            val file = burst.prepare()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            burst.save(file, Pose(angle.toDouble(), 0.0, 0.0), "synthetic")
        }
    } finally {
        bitmap.recycle()
    }
}
