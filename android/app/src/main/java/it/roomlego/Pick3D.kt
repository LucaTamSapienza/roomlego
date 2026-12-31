package it.roomlego

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

internal fun Scene3D.floorAt(
    view: View3D, width: Float, height: Float, x: Float, y: Float
): Point? {
    val screen = screen(view, width, height) ?: return null
    if (!x.isFinite() || !y.isFinite()) return null
    // Proiezione sul piano z=0 anche durante il trascinamento sopra un arredo.
    val point = screen.floor(x.toDouble(), y.toDouble())
    val floor = groups.firstOrNull {
        it.layer == Layer3D.FLOOR && (view.room == null || it.room == view.room)
    }?.bounds ?: return null
    if (point.x !in floor.left - EPS..floor.right + EPS ||
        point.y !in floor.top - EPS..floor.bottom + EPS) return null
    return Point(point.x.coerceIn(floor.left, floor.right), point.y.coerceIn(floor.top, floor.bottom))
}

internal fun Scene3D.pick(
    view: View3D, width: Float, height: Float, x: Float, y: Float, tolerance: Float
): PlanElement? {
    val screen = screen(view, width, height) ?: return null
    val touch = Point(x.toDouble(), y.toDouble())
    if (!screen.contains(touch)) return null
    val blocks = visibleBlocks(view)
    val hit = screen.hit(blocks, touch)
    if (hit is PlanElement.Item || hit is PlanElement.Aperture ||
        !tolerance.isFinite() || tolerance <= 0f) return hit

    // Verifica la visibilità anche ai bordi del bersaglio. Un muro può
    // cedere il tocco alla cornice vicina, un arredo in primo piano no.
    val radius = tolerance.toDouble()
    val nearby = blocks.filter { screen.near(it, touch, radius) }
    val steps = ceil(radius).toInt().coerceIn(1, 24)
    val spacing = radius / steps
    var best = hit
    var distance = Double.POSITIVE_INFINITY
    for (i in -steps..steps) for (j in -steps..steps) {
        val offset = hypot(i.toDouble(), j.toDouble()) * spacing
        if (offset > radius || offset >= distance) continue
        val sample = Point(touch.x + i * spacing, touch.y + j * spacing)
        if (!screen.contains(sample)) continue
        val target = screen.hit(nearby, sample) ?: continue
        if (target is PlanElement.Wall && hit != null) continue
        best = target
        distance = offset
    }
    return best
}

internal fun Scene3D.anchor(
    view: View3D, width: Float, height: Float, target: PlanElement
): Point? {
    val screen = screen(view, width, height) ?: return null
    val blocks = visibleBlocks(view)
    val parts = blocks.filter { it.target == target }
    if (parts.isEmpty()) return null
    val center = screen.center(parts.envelope())
    if (screen.contains(center) && screen.hit(blocks, center) == target) return center

    // Il centro può cadere in un varco, fuori schermo o dietro un altro oggetto.
    var best: Point? = null
    var distance = Double.POSITIVE_INFINITY
    for (part in parts) {
        val box = screen.bounds(part)
        for (u in listOf(0.5, 0.1, 0.9)) for (v in listOf(0.5, 0.1, 0.9)) {
            val point = Point(box.left + u * box.width, box.top + v * box.depth)
            val offset = hypot(point.x - center.x, point.y - center.y)
            if (offset < distance && screen.contains(point) && screen.hit(blocks, point) == target) {
                best = point
                distance = offset
            }
        }
    }
    return best
}

// Single-room editor uses identity placement. Intersect the touch ray with
// the wall plane, including reversed offsets on the south and west walls.
internal fun Scene3D.wallOffset(
    view: View3D, width: Float, height: Float, x: Float, y: Float, shape: Geometry, wall: String
): Double? {
    val screen = screen(view, width, height) ?: return null
    val touch = Point(x.toDouble(), y.toDouble())
    if (!screen.contains(touch) || wall !in directions) return null
    val p = screen.floor(touch.x, touch.y)
    val origin = shape.onWall(wall, 0.0)
    val horizontal = wall == "W1" || wall == "W3"
    val d = if (horizontal) screen.dy else screen.dx
    val distance = if (horizontal) origin.y - p.y else origin.x - p.x
    val outward = Point(0.0, -1.0).rotate((wall.last().digitToInt() - 1) * 90)
    val z = if (abs(d) < EPS || !view.shows(Layer3D.WALL, outward)) 0.0
        else (distance / d).coerceIn(0.0, top)
    val intersection = Point(p.x + screen.dx * z, p.y + screen.dy * z)
    return shape.project(wall, intersection).coerceIn(0.0, shape.length(wall))
}

private fun Scene3D.visibleBlocks(view: View3D): List<Volume3D> {
    val visible = volumes.filter {
        (view.room == null || view.room == it.room) && view.shows(it.layer, it.outward)
    }
    // Per le aperture la cornice delimita anche il vuoto. Con la parete
    // tagliata l'inviluppo si riduce alla soglia o al bordo del davanzale.
    val openings = visible.filter { it.target is PlanElement.Aperture }.groupBy { it.target }
    return visible.filterNot { it.target is PlanElement.Aperture } + openings.values.map { it.envelope() }
}

private fun List<Volume3D>.envelope() = first().copy(
    base = map { it.base }.reduce(Bounds::union),
    bottom = minOf { it.bottom }, top = maxOf { it.top }
)

private const val EPS = 1e-7

private fun Scene3D.screen(view: View3D, width: Float, height: Float): Screen3D? {
    if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return null
    val matrix = projection(view, width / height)
    if (matrix.any { !it.isFinite() } || abs(matrix[10]) < EPS) return null
    return Screen3D(matrix, center, middle, width.toDouble(), height.toDouble())
}

private class Screen3D(
    matrix: FloatArray, center: Point, middle: Double, val width: Double, val height: Double
) {
    // Le prime due righe della matrice sono assi ortogonali in pixel.
    private val xx = matrix[0] * width / 2
    private val xy = matrix[4] * width / 2
    private val yx = -matrix[1] * height / 2
    private val yy = -matrix[5] * height / 2
    private val yz = -matrix[9] * height / 2
    private val ox = (1 + matrix[12]) * width / 2 - xx * center.x - xy * center.y
    private val oy = (1 - matrix[13]) * height / 2 - yx * center.x - yy * center.y - yz * middle
    private val determinant = xx * yy - xy * yx

    // Il raggio parte dal pavimento e cresce verso la camera, parametrizzato per quota.
    val dx = xy * yz / determinant
    val dy = -xx * yz / determinant

    fun contains(point: Point) = point.x in 0.0..width && point.y in 0.0..height

    fun floor(x: Double, y: Double): Point {
        val u = x - ox
        val v = y - oy
        return Point((u * yy - v * xy) / determinant, (v * xx - u * yx) / determinant)
    }

    fun center(block: Volume3D): Point {
        val b = block.base
        val x = (b.left + b.right) / 2
        val y = (b.top + b.bottom) / 2
        return Point(ox + xx * x + xy * y, oy + yx * x + yy * y + yz * (block.bottom + block.top) / 2)
    }

    fun bounds(block: Volume3D): Bounds {
        val p = center(block)
        val b = block.base
        val w = (abs(xx) * b.width + abs(xy) * b.depth) / 2
        val h = (abs(yx) * b.width + abs(yy) * b.depth + abs(yz) * (block.top - block.bottom)) / 2
        return Bounds(p.x - w, p.y - h, p.x + w, p.y + h)
    }

    fun near(block: Volume3D, point: Point, radius: Double): Boolean {
        val b = bounds(block)
        return point.x in b.left - radius..b.right + radius && point.y in b.top - radius..b.bottom + radius
    }

    fun hit(blocks: List<Volume3D>, point: Point): PlanElement? {
        val origin = floor(point.x, point.y)
        var closest = Double.NEGATIVE_INFINITY
        var target: PlanElement? = null
        for (block in blocks) {
            if (block.top < closest - EPS) continue
            val b = block.base
            var low = block.bottom
            var high = block.top
            if (abs(dx) < EPS) {
                if (origin.x !in b.left - EPS..b.right + EPS) continue
            } else {
                val a = (b.left - origin.x) / dx
                val c = (b.right - origin.x) / dx
                low = maxOf(low, minOf(a, c))
                high = minOf(high, maxOf(a, c))
            }
            if (abs(dy) < EPS) {
                if (origin.y !in b.top - EPS..b.bottom + EPS) continue
            } else {
                val a = (b.top - origin.y) / dy
                val c = (b.bottom - origin.y) / dy
                low = maxOf(low, minOf(a, c))
                high = minOf(high, maxOf(a, c))
            }
            if (high < low - EPS || high < closest - EPS) continue
            if (high > closest + EPS || target == null ||
                (target is PlanElement.Wall && block.target is PlanElement.Aperture)) {
                closest = high
                target = block.target
            }
        }
        return target
    }
}
