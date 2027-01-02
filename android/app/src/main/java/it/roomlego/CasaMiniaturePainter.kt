package it.roomlego

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs
import kotlin.random.Random

internal class CasaPainter(
    private val canvas: Canvas, private val camera: CasaProjection, private val density: Float
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val matrix = Matrix()
    private val values = FloatArray(9)
    private val scale = camera.scale
    private val overhead = camera.overhead
    private var origin = Point(0.0, 0.0)
    private var angle = 0

    private fun world(x: Double, y: Double) = origin + Point(x, y).rotate(angle)
    private fun screen(x: Double, y: Double, z: Double) = camera.project(world(x, y), z)
    private fun Point.move() = path.moveTo(x.toFloat(), y.toFloat())
    private fun Point.line() = path.lineTo(x.toFloat(), y.toFloat())

    private fun color(rgb: Int, light: Double = 1.0): Int {
        fun channel(value: Int) = (value * light).toInt().coerceIn(0, 255)
        return Color.rgb(channel(Color.red(rgb)), channel(Color.green(rgb)), channel(Color.blue(rgb)))
    }

    private fun plane(z: Double) {
        val a = screen(0.0, 0.0, z)
        val b = screen(1.0, 0.0, z) - a
        val c = screen(0.0, 1.0, z) - a
        values[0] = b.x.toFloat()
        values[1] = c.x.toFloat()
        values[2] = a.x.toFloat()
        values[3] = b.y.toFloat()
        values[4] = c.y.toFloat()
        values[5] = a.y.toFloat()
        values[8] = 1f
        matrix.setValues(values)
    }

    private fun shape(b: Bounds, z: Double, radius: Double = 0.0) {
        plane(z)
        path.rewind()
        val r = radius.toFloat()
        path.addRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            r, r, Path.Direction.CW)
        path.transform(matrix)
    }

    private fun shadow(b: Bounds, z: Double, blur: Float, opacity: Int, radius: Double = 0.0) {
        shape(b, z, radius)
        path.offset(blur * .32f, blur * .62f)
        paint.color = Color.argb(opacity, 62, 42, 25)
        paint.maskFilter = BlurMaskFilter(blur.coerceAtLeast(.5f), BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(path, paint)
        paint.maskFilter = null
    }

    private fun face(a: Point, b: Point, low: Double, high: Double, rgb: Int, light: Double) {
        val top = camera.project(a, high)
        val end = camera.project(b, high)
        if (end.x >= top.x) return
        path.rewind()
        top.move()
        end.line()
        camera.project(b, low).line()
        camera.project(a, low).line()
        path.close()
        paint.color = color(rgb, light)
        val bottom = camera.project(a, low)
        if (bottom.y - top.y > 2) {
            paint.shader = LinearGradient(0f, top.y.toFloat(), 0f, bottom.y.toFloat(),
                paint.color, color(rgb, light * .86), Shader.TileMode.CLAMP)
        }
        canvas.drawPath(path, paint)
        paint.shader = null
    }

    private fun box(
        b: Bounds, low: Double, high: Double, rgb: Int, radius: Double = 0.0,
        top: Int = rgb, highlight: Boolean = false
    ) {
        if (b.width <= 0 || b.depth <= 0) return
        if (!overhead && high > low && radius > 0 && scale * radius > 1) {
            // Una sagoma continua evita spigoli quadrati sotto i cuscini e i piani tondi.
            shape(b, low, radius)
            val bottom = Path(path)
            shape(b, high, radius)
            val shift = (screen(0.0, 0.0, low).y - screen(0.0, 0.0, high).y).toFloat()
            val bounds = RectF()
            path.computeBounds(bounds, true)
            val left = screen(b.left + radius, b.top + radius, high)
            val right = screen(b.right - radius, b.bottom - radius, high)
            val corners = listOf(left, right, screen(b.left + radius, b.bottom - radius, high),
                screen(b.right - radius, b.top + radius, high))
            val start = corners.minBy { it.x }
            val end = corners.maxBy { it.x }
            paint.color = color(rgb, .82)
            paint.shader = LinearGradient(bounds.left, 0f, bounds.right, 0f,
                color(rgb, .92), color(rgb, .75), Shader.TileMode.CLAMP)
            canvas.drawPath(bottom, paint)
            path.rewind()
            path.moveTo(bounds.left, start.y.toFloat())
            path.lineTo(bounds.right, end.y.toFloat())
            path.lineTo(bounds.right, end.y.toFloat() + shift)
            path.lineTo(bounds.left, start.y.toFloat() + shift)
            path.close()
            canvas.drawPath(path, paint)
            paint.shader = null
        } else if (!overhead && high > low) {
            val a = world(b.left, b.top)
            val c = world(b.right, b.bottom)
            val left = world(b.left, b.bottom)
            val right = world(b.right, b.top)
            face(a, right, low, high, rgb, .81)
            face(right, c, low, high, rgb, .83)
            face(c, left, low, high, rgb, .88)
            face(left, a, low, high, rgb, .84)
        }
        shape(b, high, radius)
        paint.color = color(top)
        if (highlight) {
            val start = screen(b.left, b.top, high)
            val end = screen(b.right, b.bottom, high)
            if (end.y != start.y) {
                paint.shader = LinearGradient(0f, start.y.toFloat(), 0f, end.y.toFloat(),
                    color(top, 1.07), color(top, .95), Shader.TileMode.CLAMP)
            }
        }
        canvas.drawPath(path, paint)
        paint.shader = null
        if (radius > 0 && scale * radius > 1.0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (scale * radius * .24).toFloat().coerceIn(.6f, 2.5f)
            paint.color = 0x21000000
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }
    }

    fun drawSample(id: String, spec: FurnitureSpec) {
        val item = Furniture(id, id, "W1", spec.width / 2, spec.depth / 2, spec.width, spec.depth, spec.height, 1.0)
        val base = Bounds(0.0, 0.0, spec.width, spec.depth)
        shadow(base, 0.0, 2f * density, 55, minOf(spec.width, spec.depth) * .15)
        furniture(item, 0.0)
    }

    fun draw(rooms: List<Room3D>) {
        val ordered = rooms.sortedBy {
            val b = it.placement.bounds(it.plan.geometry)
            camera.depth(Point(b.right, b.bottom))
        }
        for (room in ordered) {
            val floor = room.placement.bounds(room.plan.geometry)
            origin = Point(0.0, 0.0)
            angle = 0
            shadow(floor, -.15, 5f * density, 48)
        }
        for (room in ordered) drawRoom(room)
    }

    private fun drawRoom(room: Room3D) {
        val (placement, plan) = room
        val g = plan.geometry
        origin = placement.world(Point(0.0, 0.0))
        angle = placement.rotationDeg
        val floor = Bounds(0.0, 0.0, g.widthM, g.depthM)
        box(floor, -.16, 0.0, 0xD6D4D0, top = 0xDFC3A5)
        val items = plan.furniture.filter {
            it.wallId in listOf("W1", "W2", "W3", "W4") &&
                it.xM.isFinite() && it.yM.isFinite() &&
                listOf(it.wM, it.dM, it.hM).all { size -> size.isFinite() && size > 0 }
        }
        floor(floor, items.any { it.type in listOf("sink", "oven", "washing_machine", "fridge") })
        val walls = (0..3).sortedBy { index ->
            val id = "W${index + 1}"
            camera.depth(placement.world(g.onWall(id, g.length(id) / 2)))
        }
        for (wall in walls) {
            if (!overhead && !near(placement.rotationDeg + wall * 90)) wall(room, wall)
        }
        val ordered = items.sortedBy { item ->
            val center = placement.world(Point(item.xM, item.yM))
            val turn = (item.angle + placement.rotationDeg) % 360
            val half = Point(item.wM / 2, item.dM / 2).rotate(turn)
            camera.depth(center + Point(abs(half.x), abs(half.y)))
        }
        for (item in ordered) {
            setItem(placement, item)
            val base = Bounds(0.0, 0.0, item.wM, item.dM)
            shadow(base, 0.0, (scale * .085).toFloat().coerceIn(1f, 9f), 74, minOf(item.wM, item.dM) * .15)
        }
        for (item in ordered) {
            setItem(placement, item)
            furniture(item, supportHeight(item, items))
        }
        for (wall in walls) {
            if (overhead || near(placement.rotationDeg + wall * 90)) wall(room, wall)
        }
    }

    private fun setItem(placement: Placement, item: Furniture) {
        angle = (placement.rotationDeg + item.angle) % 360
        origin = placement.world(Point(item.xM, item.yM)) - Point(item.wM / 2, item.dM / 2).rotate(angle)
    }

    private fun near(turn: Int) = turn % 360 == 90 || turn % 360 == 180

    private fun floor(b: Bounds, tile: Boolean) {
        plane(0.0)
        canvas.save()
        canvas.concat(matrix)
        val w = b.width.toFloat()
        val d = b.depth.toFloat()
        canvas.clipRect(0f, 0f, w, d)
        val random = Random(31)
        val step = if (tile) .5f else .19f
        val rows = (d / step).toInt().coerceIn(1, 96)
        val columns = (w / if (tile) step else 1.45f).toInt().coerceIn(1, 64)
        val height = d / rows
        val length = w / columns
        for (row in 0 until rows) {
            val y = row * height
            val offset = if (tile) 0f else random.nextFloat() * length
            for (column in 0..columns) {
                val x = column * length - offset
                paint.color = if (tile) 0xffd9d5ce.toInt() else color(0xE2C7AB, .95 + random.nextDouble() * .09)
                canvas.drawRect(x, y, x + length, y + height, paint)
                paint.color = if (tile) 0x30908070 else 0x216D4526
                canvas.drawRect(x, y, x + .012f, y + height, paint)
            }
            paint.color = if (tile) 0x30908070 else 0x1C6D4526
            canvas.drawRect(0f, y, w, y + .009f, paint)
            if (!tile && scale > 22) {
                repeat(6) {
                    val x = random.nextFloat() * w
                    val line = y + random.nextFloat() * height
                    paint.color = if (it % 2 == 0) 0x18FFFFFF else 0x116A492E
                    canvas.drawRect(x, line, x + length * .7f, line + .016f, paint)
                }
            }
        }
        paint.shader = LinearGradient(0f, 0f, w, d, 0x24715132, 0x24FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, d, paint)
        paint.shader = null
        canvas.restore()
    }

    private fun wall(room: Room3D, index: Int) {
        val g = room.plan.geometry
        val id = "W${index + 1}"
        angle = (room.placement.rotationDeg + index * 90) % 360
        origin = room.placement.world(g.onWall(id, 0.0))
        val length = g.length(id)
        val thickness = minOf(.115, g.widthM * .08, g.depthM * .08)
        val height = if (near(angle)) .22 else camera.wallHeight(room)
        val trim = 0x3B3B39
        fun solid(a: Double, b: Double, top: Double) {
            if (b <= a) return
            val base = Bounds(a, 0.0, b, thickness)
            if (overhead || !near(angle)) {
                shadow(base, 0.0, (scale * .14).toFloat().coerceIn(1f, 10f), 46)
            }
            box(base, 0.0, top, 0xF5F1EB, top = if (overhead) trim else 0xF1EFEB)
        }
        var cursor = 0.0
        for (opening in room.plan.openings.filter { it.wallId == id }.sortedBy { it.offsetM }) {
            if (!opening.widthM.isFinite() || !opening.offsetM.isFinite() || opening.widthM <= 0) continue
            val a = maxOf(cursor, opening.offsetM - opening.widthM / 2)
            val b = minOf(length, opening.offsetM + opening.widthM / 2)
            if (b <= a) continue
            solid(cursor, a, height)
            val edge = minOf(.045, (b - a) * .15)
            if (opening.kind == OpeningKind.WINDOW) {
                val sill = minOf(.82, height * .38)
                if (!overhead) solid(a, b, sill)
                val top = if (overhead) height else camera.wallHeight(room) * .93
                val glass = Bounds(a, thickness * .3, b, thickness * .7)
                box(glass, sill, top, 0xACCAD0, top = 0xD6E4E6)
                for (x in listOf(a, (a + b) / 2, b - edge)) {
                    box(Bounds(x, 0.0, x + edge, thickness), sill, top + .025, trim)
                }
                box(glass, top - edge, top, trim)
            } else {
                box(Bounds(a, 0.0, b, thickness), 0.0, .018, 0xC5AC92)
                if (opening.kind == OpeningKind.DOOR) {
                    val leaf = minOf(b - a, if (index % 2 == 0) g.depthM else g.widthM)
                    val panel = Bounds(a, thickness, a + edge, leaf)
                    box(panel, 0.0, minOf(1.75, camera.wallHeight(room)), 0xBD8B60)
                }
            }
            cursor = b
        }
        solid(cursor, length, height)
    }

    private fun furniture(item: Furniture, lift: Double) {
        val w = item.wM
        val d = item.dM
        val h = item.hM
        if (item.type == "plant") {
            plant(w, d, h)
            return
        }
        if (item.type == "coffee_table") {
            roundTable(w, d, h)
            return
        }
        val fabric = item.type in listOf("sofa", "armchair", "bed", "chair", "office_chair")
        val parts = furnitureParts(item.type)
        for (part in parts) {
            val b = part.base
            val base = Bounds(b.left * w, b.top * d, b.right * w, b.bottom * d)
            val radius = minOf(base.width, base.depth) * if (fabric) .16 else .035
            val bottom = lift + part.bottom * h
            val top = lift + part.top * h
            if (fabric && part.bottom > .3) {
                shadow(base, top, (scale * .035).toFloat().coerceIn(.6f, 4f), 50, radius)
            }
            box(base, bottom, top, part.color, radius, highlight = true)
        }
        if (item.type == "oven") {
            box(Bounds(.07 * w, .08 * d, .93 * w, .87 * d), h, h + .015, 0x343432)
            for (x in listOf(.3, .7)) for (y in listOf(.29, .66)) {
                val r = minOf(w, d) * .15
                box(Bounds(x * w - r, y * d - r, x * w + r, y * d + r), h, h + .02, 0x868179, r)
            }
        }
    }

    private fun roundTable(w: Double, d: Double, h: Double) {
        val top = Bounds(0.0, 0.0, w, d)
        val base = Bounds(w * .31, d * .31, w * .69, d * .69)
        val radius = minOf(w, d) / 2
        box(base, 0.0, h * .8, 0xAC774E, radius * .38)
        box(top, h * .8, h, 0xD5A27A, radius, 0xE4B996, true)
        box(Bounds(w * .55, d * .35, w * .78, d * .63), h, h + .025, 0x6A5847, top = 0xF9F5EC)
    }

    private fun plant(w: Double, d: Double, h: Double) {
        val r = minOf(w, d) * .29
        val pot = Bounds(w / 2 - r, d / 2 - r, w / 2 + r, d / 2 + r)
        box(pot, 0.0, h * .32, 0xE8D6BF, r, 0x48392A)
        val greens = listOf(0x3A623F, 0x537B48, 0x809B53, 0x6B914C, 0x416B43)
        for (i in 0..16) {
            val turn = i * 2.4
            val z = h * (.35 + i * .039)
            val length = minOf(w, d) * (.43 - i * .009)
            val center = screen(w / 2 + cos(turn) * length * .6, d / 2 + sin(turn) * length * .6, z)
            val x = center.x.toFloat()
            val y = center.y.toFloat()
            val size = (length * scale * .58).toFloat()
            canvas.save()
            canvas.rotate(Math.toDegrees(turn).toFloat(), x, y)
            val leaf = greens[i % greens.size]
            paint.shader = LinearGradient(x - size, y, x + size, y, color(leaf, .65),
                color(leaf, 1.22), Shader.TileMode.CLAMP)
            canvas.drawOval(x - size, y - size * .5f, x + size, y + size * .5f, paint)
            paint.shader = null
            canvas.restore()
        }
    }
}
