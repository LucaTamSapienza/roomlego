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
