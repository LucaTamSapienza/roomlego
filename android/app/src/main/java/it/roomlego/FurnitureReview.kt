package it.roomlego

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import java.lang.reflect.Type

data class FurnitureReview(
    val frame: Int, val box: List<Double>, val placement: String, val alternative: String? = null
)

// Un dato facoltativo errato non deve impedire l’apertura dell’intera stanza.
internal class FurnitureReviewReader : JsonDeserializer<Map<String, FurnitureReview>> {
    override fun deserialize(
        value: JsonElement, type: Type, context: JsonDeserializationContext
    ): Map<String, FurnitureReview>? {
        if (!value.isJsonObject) return null
        return buildMap {
            for ((id, entry) in value.asJsonObject.entrySet()) {
                if (!entry.isJsonObject) continue
                val data = entry.asJsonObject
                val frame = data["frame"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                    ?.asString?.toIntOrNull() ?: continue
                if (frame !in 0 until VIDEO_FRAME_COUNT) continue
                val coordinates = data["box"]?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                if (coordinates.size() != 4 || coordinates.any { !it.isJsonPrimitive || !it.asJsonPrimitive.isNumber }) {
                    continue
                }
                val box = coordinates.map { it.asDouble }
                if (box.any { it !in 0.0..1.0 } || box[0] >= box[2] || box[1] >= box[3]) continue
                val placement = data["placement"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString ?: continue
                val alternative = data["alternative"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString?.takeIf { it in furnitureCatalog }
                put(id, FurnitureReview(frame, box, placement, alternative))
            }
        }.takeIf { it.isNotEmpty() }
    }
}

internal fun FurnitureReview.projectBox(image: Bounds): Bounds {
    val (left, top, right, bottom) = box
    return Bounds(
        image.left + left * image.width, image.top + top * image.depth,
        image.left + right * image.width, image.top + bottom * image.depth
    )
}

internal fun FurnitureReview.description(): String = when (placement) {
    "wall_mounted" -> "Oggetto a parete"
    "bottom_cut" -> "Base fuori dall’inquadratura"
    "isolated_crop" -> "Visibile solo al bordo di una foto"
    "side_cut" -> "Lato fuori dall’inquadratura"
    "top_cut" -> "Parte superiore fuori dall’inquadratura"
    "occluded" -> "Oggetto parzialmente coperto"
    "background" -> "Possibile stanza adiacente"
    "outside_room" -> "Posizione stimata fuori dalla stanza"
    "out_of_range" -> "Distanza fuori dall’intervallo di stima"
    "implausible_height" -> "Altezza stimata poco plausibile"
    "no_support" -> "Punto d’appoggio incerto"
    "shared_depth", "shared_front" -> "Distanza stimata da due inquadrature"
    "near_edge" -> "Oggetto vicino al bordo della foto"
    "shared_outline" -> "Contorno ricostruito da più inquadrature"
    "corner_section" -> "Sezione di un divano ad angolo. Verifica entrambi i lati."
    "floor" -> "Posizione stimata dal pavimento"
    "support" -> "Posizione stimata dal piano d’appoggio"
    "depth" -> "Posizione stimata dalla profondità"
    "row" -> "Posizione stimata dalla fila"
    "top" -> "Posizione stimata dal bordo superiore"
    else -> "Verifica la posizione"
}

internal data class FurnitureCheck(
    val item: Furniture,
    val evidence: FurnitureReview?,
    val overlap: Furniture?,
    val invalid: Boolean,
    val outsideOverlap: Boolean
) {
    val alternative get() = evidence?.alternative?.takeIf { it != item.type && it in furnitureCatalog }
    val uncertain get() = invalid || item.needsReview || overlap != null
    val target get() = PlanElement.Item(item.id)
}

internal fun Floorplan.furnitureChecks(invalid: Set<PlanElement>): List<FurnitureCheck> {
    val placement = Placement(roomId)
    val footprints = furniture.associateWith { it.footprint(placement) }
    return furniture.map { item ->
        val bounds = footprints.getValue(item)
        val evidence = review?.get(item.id)
        val overlaps = furniture.filter { other ->
            item.type != other.type && bounds.sharedFraction(footprints.getValue(other)) >= 0.8 - 1e-12
        }
        // A wall-mounted object can legitimately overlap a cabinet in plan.
        // Require independent outside-room flags in the same source photo.
        val outside = if (evidence?.placement == "outside_room" && item.needsReview) {
            overlaps.firstOrNull { other ->
                val source = review?.get(other.id)
                other.needsReview && source?.placement == "outside_room" && source.frame == evidence.frame
            }
        } else null
        FurnitureCheck(item, evidence, outside ?: overlaps.firstOrNull(),
            PlanElement.Item(item.id) in invalid, outside != null)
    }.sortedWith(compareByDescending<FurnitureCheck> { it.invalid }
        .thenByDescending { it.overlap != null }
        .thenByDescending { it.item.needsReview }
        .thenByDescending { it.alternative != null }
        .thenBy { it.item.confidence })
}

internal fun Floorplan.discardFurniture(id: String) = copy(
    furniture = furniture.filterNot { it.id == id },
    review = review?.minus(id)?.takeIf { it.isNotEmpty() }
)

internal fun List<FurnitureCheck>.backgroundGroups() = filter {
    it.item.needsReview && (it.evidence?.placement == "background" || it.outsideOverlap)
}.groupBy { it.evidence!!.frame }.filterValues { it.size >= 2 }

internal fun Floorplan.discardBackground(frame: Int, selection: Set<String>): Floorplan {
    val items = furnitureChecks(emptySet()).backgroundGroups()[frame] ?: return this
    val ids = items.map { it.item.id }.intersect(selection)
    if (ids.isEmpty()) return this
    return copy(furniture = furniture.filterNot { it.id in ids },
        review = review?.minus(ids)?.takeIf { it.isNotEmpty() })
}

internal fun List<FurnitureCheck>.isolatedCrops() = filter {
    it.item.needsReview && it.evidence?.placement == "isolated_crop"
}.sortedBy { it.evidence?.frame }

internal fun Floorplan.discardCrops(selection: Set<String>): Floorplan {
    val ids = furnitureChecks(emptySet()).isolatedCrops().map { it.item.id }.intersect(selection)
    if (ids.isEmpty()) return this
    return copy(furniture = furniture.filterNot { it.id in ids },
        review = review?.minus(ids)?.takeIf { it.isNotEmpty() })
}
