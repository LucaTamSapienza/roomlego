package it.roomlego

internal enum class FurnitureGroup(val label: String) {
    CLASSROOM("Aula"), OFFICE("Ufficio"), HOME("Casa"), SERVICES("Servizi")
}

internal data class FurnitureSpec(
    val name: String, val group: FurnitureGroup, val width: Double, val depth: Double, val height: Double,
    val suspended: Boolean = false
)

internal val furnitureCatalog = buildMap {
    fun add(id: String, name: String, group: FurnitureGroup, width: Double, depth: Double, height: Double,
        suspended: Boolean = false) {
        put(id, FurnitureSpec(name, group, width, depth, height, suspended))
    }

    val classroom = FurnitureGroup.CLASSROOM
    add("student_desk", "Banco", classroom, 0.70, 0.50, 0.75)
    add("lecture_seat", "Poltroncina da aula", classroom, 0.55, 0.55, 0.90)
    add("teacher_desk", "Cattedra", classroom, 1.60, 0.75, 0.76)
    add("whiteboard", "Lavagna bianca", classroom, 2.0, 0.08, 1.2, true)
    add("blackboard", "Lavagna", classroom, 2.4, 0.10, 1.2, true)
    add("projection_screen", "Schermo di proiezione", classroom, 2.4, 0.12, 1.5, true)
    add("bench", "Panca", classroom, 1.5, 0.38, 0.46)
    add("lectern", "Leggio/podio", classroom, 0.60, 0.45, 1.15)
    add("chair", "Sedia", classroom, 0.45, 0.45, 0.9)
    add("table", "Tavolo", classroom, 1.4, 0.8, 0.75)
    add("stool", "Sgabello", classroom, 0.38, 0.38, 0.65)
    add("piano", "Pianoforte", classroom, 1.5, 0.62, 1.22)

    val office = FurnitureGroup.OFFICE
    add("desk", "Scrivania", office, 1.2, 0.6, 0.75)
    add("office_chair", "Sedia da ufficio", office, 0.62, 0.62, 1.1)
    add("monitor", "Monitor", office, 0.55, 0.20, 0.42)
    add("computer", "Computer fisso", office, 0.20, 0.45, 0.46)
    add("printer", "Stampante", office, 0.44, 0.40, 0.28)
    add("bookshelf", "Libreria", office, 0.8, 0.3, 1.8)
    add("bookcase_low", "Scaffale basso", office, 1.0, 0.35, 0.85)
    add("cabinet", "Mobile", office, 1.0, 0.5, 1.2)
    add("locker", "Armadietto", office, 0.4, 0.5, 1.8)
    add("counter", "Bancone", office, 1.8, 0.65, 1.1)

    val home = FurnitureGroup.HOME
    add("sofa", "Divano", home, 2.0, 0.9, 0.85)
    add("armchair", "Poltrona", home, 0.85, 0.85, 0.88)
    add("coffee_table", "Tavolino", home, 0.9, 0.55, 0.42)
    add("tv", "Televisore", home, 1.12, 0.25, 0.72)
    add("bed", "Letto", home, 1.6, 2.0, 0.5)
    add("nightstand", "Comodino", home, 0.45, 0.4, 0.52)
    add("wardrobe", "Armadio", home, 1.8, 0.6, 2.1)
    add("dresser", "Cassettiera", home, 0.9, 0.48, 0.85)
    add("floor_lamp", "Lampada da terra", home, 0.42, 0.42, 1.65)
    add("plant", "Pianta in vaso", home, 0.5, 0.5, 1.1)

    val services = FurnitureGroup.SERVICES
    add("fridge", "Frigorifero", services, 0.60, 0.68, 1.85)
    add("sink", "Lavello", services, 0.8, 0.6, 0.9)
    add("oven", "Forno", services, 0.6, 0.60, 0.85)
    add("washing_machine", "Lavatrice", services, 0.60, 0.60, 0.85)
    add("radiator", "Termosifone", services, 1.0, 0.14, 0.65)
    add("trash_bin", "Cestino", services, 0.32, 0.32, 0.48)
    add("coat_rack", "Appendiabiti", services, 0.48, 0.48, 1.75)
    add("water_dispenser", "Distributore acqua", services, 0.35, 0.36, 1.35)
}

val furnitureNames = furnitureCatalog.mapValues { it.value.name }

internal fun Geometry.defaultFurniture(id: String, type: String, wall: String): Furniture {
    val spec = furnitureCatalog.getValue(type)
    return placeFurniture(id, type, wall, length(wall) / 2, spec.width, spec.depth, spec.height)
}

// The center is in room coordinates. The wall sets the local axes.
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

// Keep the original position and order of hidden items until save.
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

internal fun Bounds.sharedFraction(other: Bounds): Double {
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
            // Compare only retained items, including chains of overlaps.
            val match = retained.firstNotNullOfOrNull { (keep, footprint) ->
                if (keep.type != item.type) return@firstNotNullOfOrNull null
                val overlap = bounds.sharedFraction(footprint)
                if (overlap >= 0.8 - 1e-12) FurnitureDuplicate(keep, item, overlap) else null
            }
            if (match == null) retained.add(item to bounds) else add(match)
        }
    }
}
