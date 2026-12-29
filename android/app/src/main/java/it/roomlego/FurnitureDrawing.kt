package it.roomlego

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withSave

fun Canvas.drawFurniture(
    item: Furniture, placement: Placement, centerX: Float, centerY: Float,
    scale: Float, stroke: Float
) {
    val w = (item.wM * scale / 2).toFloat()
    val d = (item.dM * scale / 2).toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(67, 99, 104)
        strokeWidth = stroke
    }
    withSave {
        translate(centerX, centerY)
        rotate((item.angle + placement.rotationDeg).toFloat())
        val radius = minOf(w, d, 4 * stroke)
        drawRoundRect(-w, -d, w, d, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.color = if (item.needsReview) Color.rgb(255, 202, 139) else Color.rgb(153, 183, 184)
        drawRoundRect(-w, -d, w, d, radius, radius, paint)
        if (minOf(w, d) < 4 * stroke) return@withSave
        when (item.type) {
            "desk" -> drawLine(-w, -d * 0.6f, w, -d * 0.6f, paint)
            "chair" -> drawRoundRect(-w * 0.7f, -d * 0.5f, w * 0.7f, d * 0.7f, radius, radius, paint)
            "table" -> drawOval(-w * 0.75f, -d * 0.75f, w * 0.75f, d * 0.75f, paint)
            "sofa" -> {
                drawRoundRect(-w * 0.8f, -d * 0.4f, w * 0.8f, d * 0.8f, radius, radius, paint)
                drawLine(0f, -d * 0.4f, 0f, d * 0.8f, paint)
            }
            "bed" -> {
                drawRoundRect(-w * 0.8f, -d * 0.85f, w * 0.8f, -d * 0.45f, radius, radius, paint)
                drawLine(-w, -d * 0.25f, w, -d * 0.25f, paint)
            }
            "bookshelf" -> for (x in listOf(-0.5f, 0f, 0.5f)) drawLine(w * x, -d, w * x, d, paint)
            "cabinet" -> {
                drawLine(0f, -d, 0f, d, paint)
                drawLine(-w * 0.2f, d * 0.6f, w * 0.2f, d * 0.6f, paint)
            }
        }
    }
}
