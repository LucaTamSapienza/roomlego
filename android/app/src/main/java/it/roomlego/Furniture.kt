package it.roomlego

val furnitureNames = linkedMapOf(
    "desk" to "Scrivania",
    "chair" to "Sedia",
    "table" to "Tavolo",
    "sofa" to "Divano",
    "bed" to "Letto",
    "bookshelf" to "Libreria",
    "cabinet" to "Mobile"
)

internal fun Geometry.defaultFurniture(id: String, type: String, wall: String): Furniture {
    val (width, depth, height) = when (type) {
        "desk" -> Triple(1.2, 0.6, 0.75)
        "chair" -> Triple(0.45, 0.45, 0.9)
        "table" -> Triple(1.4, 0.8, 0.75)
        "sofa" -> Triple(2.0, 0.9, 0.85)
        "bed" -> Triple(1.6, 2.0, 0.5)
        "bookshelf" -> Triple(0.8, 0.3, 1.8)
        "cabinet" -> Triple(1.0, 0.5, 1.2)
        else -> error("Tipo di arredo sconosciuto.")
    }
    return placeFurniture(id, type, wall, length(wall) / 2, width, depth, height)
}

// Le coordinate sono il centro dell'ingombro. La larghezza segue il muro.
data class Furniture(
    val id: String,
    val type: String,
    val wallId: String,
    val xM: Double,
    val yM: Double,
    val wM: Double,
    val dM: Double,
    val hM: Double,
    val confidence: Double,
    val needsReview: Boolean = false
) {
    val name get() = furnitureNames[type] ?: type
    val angle get() = (wallId.last().digitToInt() - 1) * 90

    fun offset(shape: Geometry) = when (wallId) {
        "W1" -> xM
        "W2" -> yM
        "W3" -> shape.widthM - xM
        "W4" -> shape.depthM - yM
        else -> error("Parete sconosciuta")
    }

    fun rebase(from: Geometry, to: Geometry): Furniture = when (wallId) {
        "W2" -> if (from.widthM == to.widthM) this else copy(xM = to.widthM - (from.widthM - xM))
        "W3" -> copy(
            xM = if (from.widthM == to.widthM) xM else to.widthM - (from.widthM - xM),
            yM = if (from.depthM == to.depthM) yM else to.depthM - (from.depthM - yM)
        )
        "W4" -> if (from.depthM == to.depthM) this else copy(yM = to.depthM - (from.depthM - yM))
        else -> this
    }

    fun footprint(placement: Placement): Bounds {
        val center = Point(xM, yM)
        val half = Point(wM / 2, dM / 2).rotate(angle)
        return placement.bounds(center - half, center + half)
    }

    fun validate(shape: Geometry) {
        require(listOf(wM, dM, hM).all { it > 0 && it <= 10000 }) { "$name · Controlla le dimensioni." }
        val tolerance = 0.001 + 1e-9
        val sideWall = wallId == "W2" || wallId == "W4"
        val spanX = if (sideWall) dM else wM
        val spanY = if (sideWall) wM else dM
        val clearanceX = minOf(xM, shape.widthM - xM) - spanX / 2
        val clearanceY = minOf(yM, shape.depthM - yM) - spanY / 2
        require(minOf(clearanceX, clearanceY) >= -tolerance) {
            "$name · $wallId esce dalla stanza. Correggi centro o dimensioni."
        }
    }
}

fun Geometry.placeFurniture(
    id: String, type: String, wall: String, offset: Double, width: Double, depth: Double, height: Double,
    confidence: Double = 0.0
): Furniture {
    val center = onWall(wall, offset) + Point(0.0, depth / 2).rotate((wall.last().digitToInt() - 1) * 90)
    return Furniture(id, type, wall, center.x, center.y, width, depth, height, confidence)
}

internal data class FurnitureDuplicate(val keep: Furniture, val remove: Furniture, val overlap: Double)

// Conserva posizione e ordine originali degli arredi rimossi fino al salvataggio.
internal fun mergeFurnitureEdits(
    originals: List<Furniture>, updated: List<Furniture>, removedIds: Set<String>,
    originalShape: Geometry, displayShape: Geometry
): List<Furniture> {
    val changes = updated.associateBy { it.id }.toMutableMap()
    val existing = originals.mapNotNull { original ->
        if (original.id in removedIds) return@mapNotNull original
        val item = changes.remove(original.id) ?: return@mapNotNull null
        if (original.rebase(originalShape, displayShape) == item) original
        else item.rebase(displayShape, originalShape)
    }
    return existing + changes.values.map { it.rebase(displayShape, originalShape) }
}

private fun Bounds.sharedFraction(other: Bounds): Double {
    val width = minOf(right, other.right) - maxOf(left, other.left)
    val depth = minOf(bottom, other.bottom) - maxOf(top, other.top)
    if (width <= 0 || depth <= 0) return 0.0
    val smallerArea = minOf(this.width * this.depth, other.width * other.depth)
    return (width * depth / smallerArea).coerceAtMost(1.0)
}

internal fun furnitureDuplicates(items: List<Furniture>): List<FurnitureDuplicate> {
    val placement = Placement("local")
    val ranked = items.filter { it.confidence > 0 }
        .sortedWith(compareByDescending<Furniture> { it.confidence }.thenBy { it.id })
    val retained = mutableListOf<Pair<Furniture, Bounds>>()
    return buildList {
        for (item in ranked) {
            val bounds = item.footprint(placement)
            // Confronta solo con gli arredi già conservati, anche nelle catene di sovrapposizioni.
            val match = retained.firstNotNullOfOrNull { (keep, footprint) ->
                if (keep.type != item.type) return@firstNotNullOfOrNull null
                val overlap = bounds.sharedFraction(footprint)
                if (overlap >= 0.8 - 1e-12) FurnitureDuplicate(keep, item, overlap) else null
            }
            if (match == null) retained.add(item to bounds) else add(match)
        }
    }
}
