package it.roomlego

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withSave

fun Canvas.drawFurniture(
    item: Furniture, placement: Placement, centerX: Float, centerY: Float,
    scale: Float, stroke: Float
) {
    val width = (item.wM * scale).toFloat()
    val depth = (item.dM * scale).toFloat()
    withSave {
        translate(centerX, centerY)
        rotate((item.angle + placement.rotationDeg).toFloat())
        translate(-width / 2, -depth / 2)
        drawFurnitureSymbol(item.type, width, depth, stroke, item.needsReview)
    }
}

internal fun Canvas.drawFurnitureSymbol(
    type: String, width: Float, depth: Float, stroke: Float, review: Boolean = false
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = stroke }
    for (part in furnitureParts(type)) {
        val b = part.base
        paint.color = part.color or Color.BLACK
        drawRect((b.left * width).toFloat(), (b.top * depth).toFloat(),
            (b.right * width).toFloat(), (b.bottom * depth).toFloat(), paint)
    }
    val dark = Color.rgb(53, 73, 79)
    paint.color = dark
    if (furnitureCatalog[type]?.suspended == true) {
        paint.color = when (type) {
            "blackboard" -> Color.rgb(35, 91, 77)
            "whiteboard" -> Color.WHITE
            else -> Color.rgb(143, 180, 214)
        }
        drawRect(0f, 0f, width, depth, paint)
        paint.color = dark
        drawLine(0f, 0f, width, 0f, paint)
        if (type == "projection_screen") {
            drawRect(width * 0.46f, depth * 0.65f, width * 0.54f, depth, paint)
        }
    } else if (minOf(width, depth) >= stroke * 6) {
        when (type) {
            "student_desk", "teacher_desk", "desk" -> {
                drawLine(0f, depth * 0.18f, width, depth * 0.18f, paint)
                if (type != "student_desk") {
                    drawRect(width * 0.68f, depth * 0.76f, width * 0.93f, depth, paint)
                }
            }
            "table", "coffee_table", "stool" -> {
                paint.style = Paint.Style.STROKE
                drawOval(width * 0.15f, depth * 0.15f, width * 0.85f, depth * 0.85f, paint)
            }
            "bookshelf", "bookcase_low" -> {
                for (i in 1..5) {
                    val x = width * i / 6
                    drawLine(x, depth * 0.12f, x, depth * 0.88f, paint)
                }
            }
            "wardrobe", "cabinet" -> drawLine(width / 2, 0f, width / 2, depth, paint)
            "oven", "washing_machine" -> {
                paint.style = Paint.Style.STROKE
                drawOval(width * 0.2f, depth * 0.1f, width * 0.8f, depth * 0.7f, paint)
                if (type == "oven") drawLine(width * 0.2f, depth * 0.4f, width * 0.8f, depth * 0.4f, paint)
            }
            "plant", "floor_lamp", "trash_bin" -> {
                paint.style = Paint.Style.STROKE
                drawOval(0f, 0f, width, depth, paint)
            }
        }
    }
    paint.style = Paint.Style.STROKE
    paint.color = if (review) Color.rgb(235, 149, 49) else dark
    drawRect(0f, 0f, width, depth, paint)
}
