package it.roomlego

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.round

internal val directions = linkedMapOf("W1" to "Alto", "W2" to "Destra", "W3" to "Basso", "W4" to "Sinistra")

internal sealed interface PlanElement {
    data class Wall(val id: String) : PlanElement
    data class Aperture(val id: String) : PlanElement
    data class Item(val id: String) : PlanElement
}

// This is a rendering and hit-test filter only. Edits always use the full draft.
internal fun Floorplan.visiblePlan(openingsOnly: Boolean): Floorplan =
    if (openingsOnly) copy(furniture = emptyList()) else this

internal fun PlanElement?.canDrag(selected: PlanElement?, editable: Boolean) =
    editable && this == selected && (this is PlanElement.Item || this is PlanElement.Aperture)

internal fun Floorplan.opening(target: PlanElement.Aperture) = openings.first { it.id == target.id }
internal fun Floorplan.item(target: PlanElement.Item) = furniture.first { it.id == target.id }

internal fun Floorplan.wallOf(target: PlanElement) = when (target) {
    is PlanElement.Wall -> target.id
    is PlanElement.Aperture -> opening(target).wallId
    is PlanElement.Item -> item(target).wallId
}

internal fun Floorplan.label(target: PlanElement): String {
    val direction = directions.getValue(wallOf(target))
    return when (target) {
        is PlanElement.Wall -> "Parete · $direction"
        is PlanElement.Aperture -> "${opening(target).kind.label} · $direction"
        is PlanElement.Item -> "${item(target).name} · $direction"
    }
}

internal fun Floorplan.targets(): List<PlanElement> = buildList {
    for (wall in directions.keys) {
        add(PlanElement.Wall(wall))
        addAll(openings.filter { it.wallId == wall }.sortedBy { it.offsetM }.map { PlanElement.Aperture(it.id) })
        addAll(furniture.filter { it.wallId == wall }.sortedBy { it.offset(geometry) }.map { PlanElement.Item(it.id) })
    }
}

internal fun Floorplan.resize(width: Double, depth: Double): Floorplan {
    if (width == geometry.widthM && depth == geometry.depthM) return this
    val next = Geometry(width, depth, geometry.ceilingHeightM, geometry.estimationMode)
    return copy(geometry = next, furniture = furniture.map { it.rebase(geometry, next) })
}

internal fun Floorplan.replace(value: Opening) = copy(
    openings = if (openings.any { it.id == value.id }) openings.map { if (it.id == value.id) value else it }
    else openings + value
)

internal fun Floorplan.replace(value: Furniture) = copy(
    furniture = if (furniture.any { it.id == value.id }) furniture.map { if (it.id == value.id) value else it }
    else furniture + value
)

internal fun Floorplan.invalidTargets(): Set<PlanElement> = buildSet {
    for (item in furniture) {
        if (runCatching { item.validate(geometry) }.isFailure) add(PlanElement.Item(item.id))
    }
    for (entry in openings) {
        val half = entry.widthM / 2
        if (half <= 0 || entry.offsetM + 1e-9 < half ||
            entry.offsetM + half > geometry.length(entry.wallId) + 1e-9 ||
            openings.any { it.id != entry.id && it.wallId == entry.wallId &&
                abs(it.offsetM - entry.offsetM) < (it.widthM + entry.widthM) / 2 - 1e-9 }) {
            add(PlanElement.Aperture(entry.id))
        }
    }
}

internal fun Geometry.project(wall: String, p: Point) = when (wall) {
    "W1" -> p.x
    "W2" -> p.y
    "W3" -> widthM - p.x
    else -> depthM - p.y
}

private fun Geometry.distance(wall: String, p: Point): Double {
    val anchor = onWall(wall, project(wall, p).coerceIn(0.0, length(wall)))
    return hypot(anchor.x - p.x, anchor.y - p.y)
}

private fun Bounds.distance(p: Point) = hypot(
    maxOf(left - p.x, 0.0, p.x - right), maxOf(top - p.y, 0.0, p.y - bottom)
)

internal fun Floorplan.hit(p: Point, radius: Double, selected: PlanElement? = null): PlanElement? {
    val shape = geometry
    val aperture = openings.minByOrNull {
        val delta = abs(shape.project(it.wallId, p) - it.offsetM)
        hypot(shape.distance(it.wallId, p), maxOf(0.0, delta - it.widthM / 2))
    }
    if (aperture != null && shape.distance(aperture.wallId, p) <= radius &&
        abs(shape.project(aperture.wallId, p) - aperture.offsetM) <= aperture.widthM / 2 + radius / 2) {
        return PlanElement.Aperture(aperture.id)
    }
    val wall = directions.keys.minBy { shape.distance(it, p) }
    val outside = p.x < 0 || p.y < 0 || p.x > shape.widthM || p.y > shape.depthM
    if (outside && shape.distance(wall, p) <= radius) return PlanElement.Wall(wall)
    val placement = Placement(roomId)
    if (selected is PlanElement.Item && item(selected).footprint(placement).distance(p) <= radius / 2) {
        return selected
    }
    val item = furniture.asReversed().minByOrNull { it.footprint(placement).distance(p) }
    if (item != null && item.footprint(placement).distance(p) <= radius / 2) return PlanElement.Item(item.id)
    return if (shape.distance(wall, p) <= radius) PlanElement.Wall(wall) else null
}

// Only taps cycle through a stack. Dragging still follows the selected object.
internal fun Floorplan.tap(p: Point, radius: Double, selected: PlanElement?): PlanElement? {
    val target = hit(p, radius, selected)
    if (target !is PlanElement.Item) return target
    val placement = Placement(roomId)
    val stack = furniture.asReversed().filter { it.footprint(placement).distance(p) == 0.0 }
    if (stack.isEmpty()) return target
    val index = stack.indexOfFirst { PlanElement.Item(it.id) == selected }
    return PlanElement.Item(stack[(index + 1) % stack.size].id)
}

internal fun Floorplan.alignLike(reference: Furniture): Floorplan? {
    val aligned = furniture.map { item ->
        if (item.type != reference.type || item.wallId == reference.wallId) item
        else item.copy(wallId = reference.wallId).fit(geometry) ?: return null
    }
    return copy(furniture = aligned)
}

// Find the nearest center that leaves the entire opening clear.
internal fun Floorplan.freeCenter(wall: String, width: Double, desired: Double, except: String? = null): Double? {
    val half = width / 2
    var start = 0.0
    var best: Double? = null
    fun gap(end: Double) {
        if (end - start + 1e-9 < width) return
        val candidate = desired.coerceIn(start + half, maxOf(start + half, end - half))
        if (best == null || abs(candidate - desired) < abs(best!! - desired)) best = candidate
    }
    val length = geometry.length(wall)
    for (other in openings.filter { it.wallId == wall && it.id != except }.sortedBy { it.offsetM }) {
        gap((other.offsetM - other.widthM / 2).coerceIn(0.0, length))
        start = maxOf(start, (other.offsetM + other.widthM / 2).coerceIn(0.0, length))
    }
    gap(length)
    return best
}

internal fun Floorplan.insertOpening(wall: String, type: String): Opening? =
    insertOpening(wall, if (type == "window") OpeningKind.WINDOW else OpeningKind.DOOR)

internal fun Floorplan.insertOpening(
    wall: String, kind: OpeningKind, desired: Double = geometry.length(wall) / 2
): Opening? {
    if (openings.size >= 256 || wall !in directions || !desired.isFinite()) return null
    val length = geometry.length(wall)
    val widths = when (kind) {
        OpeningKind.DOOR -> listOf(.9)
        OpeningKind.WINDOW -> listOf(minOf(1.2, length))
        OpeningKind.PASSAGE, OpeningKind.ARCH -> listOf(1.2, 1.0, .9, .8, .7, .6)
    }
    // Prefer a narrower passage under the finger over a distant full-width one.
    val best = widths.mapNotNull { width ->
        freeCenter(wall, width, desired)?.let { center -> center to width }
    }.minByOrNull { (center, width) -> round(maxOf(0.0, abs(center - desired) - width / 2) * 1000) }
        ?: return null
    return Opening(nextOpeningId(kind.wireType), wall, best.first, best.second, kind.wireType,
        confidence = 0.0, profile = kind.profile)
}

internal fun Floorplan.nextOpeningId(type: String): String {
    val prefix = if (type == "door") "D" else "WIN"
    return generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { candidate ->
        openings.none { it.id == candidate }
    }
}

internal fun Furniture.fit(shape: Geometry): Furniture? {
    val half = Point(wM / 2, dM / 2).rotate(angle)
    val x = abs(half.x)
    val y = abs(half.y)
    if (2 * x > shape.widthM || 2 * y > shape.depthM || x <= 0.0 || y <= 0.0) return null
    return copy(xM = xM.coerceIn(x, shape.widthM - x), yM = yM.coerceIn(y, shape.depthM - y))
}

internal fun Furniture.turn(shape: Geometry): Furniture? =
    copy(wallId = "W${(angle / 90 + 1) % 4 + 1}", needsReview = false).fit(shape)

private fun snap(value: Double, half: Double, extent: Double, neighbors: List<Double>): Double {
    val last = extent - half
    val edge = if (value <= extent / 2) half else last
    if (abs(value - edge) <= 0.08) return edge
    val aligned = neighbors.filter { it in half..last }.minByOrNull { abs(it - value) }
    if (aligned != null && abs(aligned - value) <= 0.05) return aligned
    return (round(value * 100) / 100).coerceIn(half, last)
}

internal fun Floorplan.move(target: PlanElement, delta: Point): Floorplan? {
    val shape = geometry
    return when (target) {
        is PlanElement.Wall -> null
        is PlanElement.Aperture -> {
            val current = opening(target)
            val anchor = shape.onWall(current.wallId, current.offsetM) + delta
            val wall = directions.keys.minBy { shape.distance(it, anchor) }
            val desired = round(shape.project(wall, anchor) * 100) / 100
            val center = freeCenter(wall, current.widthM, desired, current.id) ?: return null
            replace(current.copy(wallId = wall, offsetM = center, needsReview = false))
        }
        is PlanElement.Item -> {
            val current = item(target)
            val moved = current.copy(xM = current.xM + delta.x, yM = current.yM + delta.y).fit(shape)
                ?: return null
            val half = Point(moved.wM / 2, moved.dM / 2).rotate(moved.angle)
            val neighbors = furniture.filter { it.id != current.id && it.type == current.type }
            replace(moved.copy(
                xM = if (delta.x == 0.0) moved.xM else snap(moved.xM, abs(half.x), shape.widthM, neighbors.map { it.xM }),
                yM = if (delta.y == 0.0) moved.yM else snap(moved.yM, abs(half.y), shape.depthM, neighbors.map { it.yM }),
                needsReview = false
            ))
        }
    }
}

internal fun Floorplan.nextFurnitureId(hidden: List<Furniture>): String {
    val used = (furniture + hidden).mapTo(mutableSetOf()) { it.id }
    used.addAll(review.orEmpty().keys)
    return generateSequence(1) { it + 1 }.map { "F$it" }.first { it !in used }
}

internal fun Floorplan.duplicateAlongRow(current: Furniture, hidden: List<Furniture>): Furniture? {
    if (furniture.size + hidden.size >= 512) return null
    val id = nextFurnitureId(hidden)
    val placement = Placement(roomId)
    val occupied = furniture.map { it.footprint(placement) }
    val step = Point(current.wM + 0.10, 0.0).rotate(current.angle)
    for (direction in listOf(1, -1)) {
        val copy = current.copy(
            id = id, xM = current.xM + direction * step.x,
            yM = current.yM + direction * step.y, confidence = 0.0, needsReview = false
        )
        if (runCatching { copy.validate(geometry) }.isFailure) continue
        val box = copy.footprint(placement)
        if (occupied.none { it.left < box.right && box.left < it.right &&
                it.top < box.bottom && box.top < it.bottom }) return copy
    }
    return null
}

internal fun Floorplan.firstOpening(current: PlanElement?): PlanElement.Aperture? {
    if (current is PlanElement.Aperture && openings.any { it.id == current.id }) return current
    return (openings.firstOrNull { it.type == "door" } ?: openings.firstOrNull())?.let {
        PlanElement.Aperture(it.id)
    }
}

internal fun Floorplan.nextOpening(current: PlanElement.Aperture, kind: OpeningKind): PlanElement.Aperture? {
    val matching = openings.filter { it.type == kind.wireType }
    if (matching.isEmpty()) return null
    val next = (matching.indexOfFirst { it.id == current.id } + 1) % matching.size
    return PlanElement.Aperture(matching[next].id)
}
