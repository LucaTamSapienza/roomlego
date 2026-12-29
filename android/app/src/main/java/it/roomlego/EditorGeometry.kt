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
        is PlanElement.Aperture -> "${if (opening(target).type == "door") "Porta" else "Finestra"} · $direction"
        is PlanElement.Item -> "${item(target).name} · $direction"
    }
}

internal fun Floorplan.centerOf(target: PlanElement): Double = when (target) {
    is PlanElement.Wall -> geometry.length(target.id) / 2
    is PlanElement.Aperture -> opening(target).offsetM
    is PlanElement.Item -> item(target).offset(geometry)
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

private fun Geometry.project(wall: String, p: Point) = when (wall) {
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

// Cerca il centro più vicino che lasci libero l’intero intervallo dell’apertura.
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

internal fun Floorplan.insertOpening(wall: String, type: String): Opening? {
    if (openings.size >= 256) return null
    val width = if (type == "door") 0.9 else minOf(1.2, geometry.length(wall))
    val center = freeCenter(wall, width, geometry.length(wall) / 2) ?: return null
    val prefix = if (type == "door") "D" else "WIN"
    val id = generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { candidate ->
        openings.none { it.id == candidate }
    }
    return Opening(id, wall, center, width, type)
}

// Trasla l’ancora originale, così il punto afferrato non salta al centro al primo movimento.
internal fun Floorplan.move(target: PlanElement, delta: Point): Floorplan? {
    val shape = geometry
    val initial = wallOf(target)
    val anchor = shape.onWall(initial, centerOf(target)) + delta
    val wall = directions.keys.minBy { shape.distance(it, anchor) }
    val length = shape.length(wall)
    val desired = round(shape.project(wall, anchor) * 100) / 100
    return when (target) {
        is PlanElement.Wall -> null
        is PlanElement.Aperture -> {
            val current = opening(target)
            val center = freeCenter(wall, current.widthM, desired, current.id) ?: return null
            replace(current.copy(wallId = wall, offsetM = center, needsReview = false))
        }
        is PlanElement.Item -> {
            val current = item(target)
            val across = if (wall == "W1" || wall == "W3") shape.depthM else shape.widthM
            if (current.wM > length || current.dM > across) return null
            val center = desired.coerceIn(current.wM / 2, length - current.wM / 2)
            replace(shape.placeFurniture(current.id, current.type, wall, center,
                current.wM, current.dM, current.hM, current.confidence))
        }
    }
}
