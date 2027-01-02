package it.roomlego

private val tabletopItems = setOf("monitor", "computer", "printer", "tv")
private val supports = setOf("desk", "teacher_desk", "student_desk", "table", "counter",
    "nightstand", "dresser", "bookcase_low")

internal fun supportHeight(item: Furniture, objects: List<Furniture>): Double {
    if (item.type !in tabletopItems) return 0.0
    val support = objects.singleOrNull { candidate ->
        if (candidate.type !in supports) return@singleOrNull false
        val relative = Point(item.xM - candidate.xM, item.yM - candidate.yM)
            .rotate((360 - candidate.angle) % 360)
        kotlin.math.abs(relative.x) <= candidate.wM / 2 && kotlin.math.abs(relative.y) <= candidate.dM / 2
    }
    return support?.hM ?: 0.0
}

internal fun addFurniture3D(
    volumes: MutableList<Volume3D>, placement: Placement, item: Furniture, ceiling: Double = 2.8,
    outward: Point? = null, support: Double = 0.0, room: Int = 0
) {
    val center = Point(item.xM, item.yM)
    val lift = if (furnitureCatalog[item.type]?.suspended == true) {
        minOf(if (item.type == "projection_screen") 1.15 else 0.9, (ceiling - item.hM).coerceAtLeast(0.0))
    } else if (support + item.hM <= ceiling) support else 0.0
    fun point(u: Double, v: Double) = center +
        Point((u - 0.5) * item.wM, (v - 0.5) * item.dM).rotate(item.angle)
    for (part in furnitureParts(item.type)) {
        val b = part.base
        val footprint = placement.bounds(point(b.left, b.top), point(b.right, b.bottom))
        volumes += Volume3D(footprint, lift + part.bottom * item.hM, lift + part.top * item.hM,
            part.color, outward, Layer3D.FURNITURE, room)
    }
}

// The plan and the 3D scene share the same local parts, ordered from bottom to top.
private val models by lazy { furnitureCatalog.keys.associateWith(::buildParts) }
internal fun furnitureParts(type: String) = models[type] ?: buildParts(type)

private fun buildParts(type: String): List<Volume3D> {
    val volumes = mutableListOf<Volume3D>()
    val wood = 0xB67C51
    val oak = 0xD7AA82
    val legs = 0x595651
    val linen = 0xF5EFE4
    val teal = 0x829680
    val dark = 0x343432
    val steel = 0xA7B3B5
    val white = 0xF0EEE8
    val blue = 0x517CA5

    fun part(x: Double, y: Double, z: Double, right: Double, front: Double, top: Double, color: Int) {
        volumes += Volume3D(Bounds(x, y, right, front), z, top, color)
    }

    fun feet(top: Double) {
        for (x in listOf(0.06, 0.86)) for (y in listOf(0.06, 0.86)) {
            part(x, y, 0.0, x + 0.08, y + 0.08, top, legs)
        }
    }

    when (type) {
        "desk", "table" -> {
            feet(0.91)
            part(0.0, 0.0, 0.91, 1.0, 1.0, 1.0, oak)
            if (type == "desk") {
                part(0.66, 0.04, 0.57, 0.96, 0.96, 0.91, wood)
                for (z in listOf(0.61, 0.77)) {
                    part(0.68, 0.96, z, 0.94, 1.0, z + 0.12, oak)
                    part(0.77, 0.99, z + 0.05, 0.85, 1.0, z + 0.07, legs)
                }
                part(0.24, 0.3, 0.75, 0.32, 0.94, 0.91, wood)
            }
        }
        "chair" -> {
            feet(0.45)
            part(0.0, 0.0, 0.45, 1.0, 1.0, 0.56, 0xDDA377)
            part(0.06, 0.0, 0.56, 0.94, 0.16, 1.0, 0xC48459)
        }
        "sofa" -> {
            feet(0.12)
            part(0.0, 0.0, 0.12, 1.0, 1.0, 0.39, 0x73826D)
            part(0.0, 0.0, 0.39, 1.0, 0.22, 1.0, teal)
            for (x in listOf(0.0, 0.87)) {
                part(x, 0.22, 0.39, x + 0.13, 1.0, 0.76, teal)
            }
            for (index in 0..2) {
                val x = 0.14 + index * 0.243
                part(x, 0.22, 0.39, x + 0.233, 0.98, 0.54, 0xB4C0AF)
                part(x, 0.15, 0.54, x + 0.233, 0.34, 0.94, 0xA5B49F)
            }
            part(0.15, 0.34, 0.54, 0.29, 0.55, 0.85, linen)
            part(0.27, 0.40, 0.54, 0.42, 0.62, 0.81, 0xE29A70)
            part(0.62, 0.34, 0.54, 0.75, 0.55, 0.83, 0x778B70)
            part(0.73, 0.40, 0.54, 0.85, 0.61, 0.81, linen)
        }
        "bed" -> {
            part(0.0, 0.0, 0.0, 1.0, 1.0, 0.42, wood)
            part(0.0, 0.0, 0.42, 1.0, 0.06, 1.0, oak)
            part(0.02, 0.06, 0.42, 0.98, 0.99, 0.78, linen)
            part(0.0, 0.32, 0.61, 1.0, 1.0, 0.89, 0xE5DECF)
            part(0.0, 0.65, 0.89, 1.0, 0.89, 0.94, 0xAAB8AC)
            for (x in listOf(0.05, 0.52)) {
                part(x, 0.09, 0.78, x + 0.43, 0.28, 1.0, 0xFFFEF7)
            }
        }
        "bookshelf", "bookcase_low" -> {
            part(0.0, 0.0, 0.0, 1.0, 0.1, 1.0, 0x815E48)
            for (x in listOf(0.0, 0.94)) part(x, 0.1, 0.0, x + 0.06, 1.0, 1.0, oak)
            val colors = listOf(0xDB9866, 0x88A6CD, 0xE8D088, teal, linen)
            val shelves = if (type == "bookshelf") 4 else 2
            for (row in 0..shelves) {
                val z = row * 0.96 / shelves
                part(0.06, 0.1, z, 0.94, 1.0, z + 0.04, oak)
                if (row == shelves) continue
                for (book in 0..6) {
                    val x = 0.09 + book * 0.115
                    val top = z + (0.17 + (book + row) % 3 * 0.025) * 4 / shelves
                    part(x, 0.14, z + 0.04, x + 0.1, 0.86, top, colors[(row + book) % colors.size])
                }
            }
        }
        "cabinet" -> {
            part(0.0, 0.0, 0.0, 1.0, 0.9, 1.0, wood)
            for (x in listOf(0.01, 0.51)) {
                part(x, 0.9, 0.05, x + 0.48, 0.97, 0.97, 0xC6CDB8)
            }
            for (x in listOf(0.42, 0.54)) {
                part(x, 0.97, 0.46, x + 0.04, 1.0, 0.61, legs)
            }
        }

        "student_desk", "teacher_desk", "bench", "coffee_table" -> {
            val teacher = type == "teacher_desk"
            val bench = type == "bench"
            val top = if (bench) 0.84 else 0.92
            feet(top)
            part(0.0, 0.0, top, 1.0, 1.0, 1.0, if (teacher) wood else oak)
            if (type == "student_desk" || teacher) {
                part(0.09, 0.05, if (teacher) 0.14 else 0.62, 0.91, 0.12, top, if (teacher) wood else legs)
                part(0.02, 0.0, top, 0.98, 0.04, 1.0, wood)
            }
            if (teacher) {
                part(0.70, 0.13, 0.08, 0.94, 0.96, top, oak)
                for (z in listOf(0.16, 0.42, 0.68)) {
                    part(0.71, 0.96, z, 0.93, 1.0, z + 0.22, wood)
                    part(0.78, 0.98, z + 0.12, 0.86, 1.0, z + 0.14, dark)
                }
            }
            if (bench) for (y in listOf(0.32, 0.66)) {
                part(0.0, y, top, 1.0, y + 0.02, 1.0, wood)
            }
            if (type == "coffee_table") part(0.08, 0.08, 0.21, 0.92, 0.92, 0.27, wood)
        }
        "lecture_seat", "armchair", "office_chair", "stool" -> {
            val lecture = type == "lecture_seat"
            val office = type == "office_chair"
            val stool = type == "stool"
            val fabric = when (type) {
                "lecture_seat" -> 0xAD4540
                "armchair" -> 0xDB9F76
                "office_chair" -> dark
                else -> oak
            }
            val seat = when {
                stool -> 0.88
                office -> 0.40
                else -> 0.46
            }
            if (office || lecture) {
                part(0.14, 0.42, 0.0, 0.86, 0.58, 0.08, legs)
                part(0.42, 0.12, 0.0, 0.58, 0.88, 0.08, legs)
                part(0.42, 0.42, 0.08, 0.58, 0.58, seat, steel)
            } else feet(seat)
            if (stool) {
                part(0.09, 0.12, 0.32, 0.91, 0.88, 0.38, legs)
                part(0.0, 0.0, seat, 1.0, 1.0, 1.0, oak)
            } else {
                part(0.08, 0.10, seat, 0.92, 1.0, seat + 0.12, fabric)
                part(0.08, 0.0, seat, 0.92, 0.18, 1.0, fabric)
                part(0.15, 0.18, seat + 0.12, 0.85, 0.24, 0.92, if (lecture) 0xD26450 else legs)
                for (x in listOf(0.0, 0.86)) {
                    part(x, 0.15, if (office) seat else 0.12, x + 0.14, 0.90, 0.71, if (office) legs else fabric)
                    part(x, 0.14, 0.71, x + 0.14, 0.92, 0.76, if (lecture) wood else fabric)
                }
            }
        }
        "lectern" -> {
            part(0.08, 0.04, 0.0, 0.92, 0.96, 0.06, legs)
            part(0.22, 0.24, 0.06, 0.78, 0.72, 0.89, wood)
            part(0.0, 0.0, 0.89, 1.0, 1.0, 0.95, oak)
            part(0.0, 0.0, 0.95, 1.0, 0.14, 1.0, wood)
            part(0.16, 0.25, 0.95, 0.84, 0.86, 0.96, linen)
        }
        "whiteboard", "blackboard", "projection_screen" -> {
            val screen = type == "projection_screen"
            val surface = when (type) {
                "blackboard" -> 0x24584E
                "whiteboard" -> white
                else -> linen
            }
            part(0.0, 0.0, 0.0, 1.0, 0.60, 1.0, if (screen) dark else steel)
            part(0.02, 0.60, 0.04, 0.98, 0.74, 0.96, surface)
            part(0.0, 0.0, 0.0, 1.0, 1.0, 0.04, legs)
            if (screen) {
                part(0.0, 0.0, 0.94, 1.0, 1.0, 1.0, white)
                part(0.46, 0.74, 0.0, 0.54, 1.0, 0.04, dark)
            } else {
                val marker = if (type == "blackboard") linen else blue
                part(0.08, 0.74, 0.04, 0.17, 0.97, 0.065, marker)
                part(0.19, 0.74, 0.04, 0.25, 0.97, 0.065, 0xC56C52)
                part(0.81, 0.74, 0.04, 0.90, 1.0, 0.10, wood)
            }
        }
        "monitor", "tv" -> {
            part(0.20, 0.0, 0.0, 0.80, 1.0, 0.05, legs)
            part(0.44, 0.2, 0.05, 0.56, 0.46, 0.36, steel)
            part(0.0, 0.12, 0.19, 1.0, 0.46, 1.0, dark)
            part(0.03, 0.46, 0.24, 0.97, 0.51, 0.97, if (type == "tv") 0x252526 else blue)
            part(0.47, 0.46, 0.20, 0.53, 0.49, 0.22, teal)
        }
        "computer", "locker" -> {
            val locker = type == "locker"
            part(0.0, 0.0, 0.0, 1.0, 0.94, 1.0, if (locker) steel else dark)
            part(0.05, 0.94, 0.04, 0.95, 0.98, 0.97, if (locker) blue else legs)
            for (z in listOf(0.76, 0.80, 0.84)) part(0.15, 0.98, z, 0.85, 1.0, z + 0.02, dark)
            part(0.74, 0.98, 0.46, 0.84, 1.0, 0.56, if (locker) steel else teal)
        }
        "nightstand", "dresser", "wardrobe", "fridge" -> {
            val fridge = type == "fridge"
            val doors = type == "wardrobe"
            val count = if (type == "dresser") 4 else 2
            val finish = if (fridge) white else oak
            part(0.0, 0.0, 0.0, 1.0, 0.92, 1.0, if (fridge) steel else wood)
            for (index in 0 until count) {
                val a = index.toDouble() / count
                val b = (index + 1.0) / count
                if (doors) {
                    part(a + 0.01, 0.92, 0.02, b - 0.01, 0.97, 0.98, finish)
                    val x = if (index == 0) 0.44 else 0.53
                    part(x, 0.97, 0.38, x + 0.03, 1.0, 0.65, legs)
                } else {
                    part(0.02, 0.92, a + 0.01, 0.98, 0.97, b - 0.01, finish)
                    val x = if (fridge) 0.12 else 0.38
                    val z = (a + b) / 2
                    part(x, 0.97, z, x + 0.24, 1.0, z + 0.035, legs)
                }
            }
        }
        "counter" -> {
            part(0.04, 0.1, 0.0, 0.96, 0.95, 0.93, wood)
            part(0.0, 0.0, 0.93, 1.0, 1.0, 1.0, linen)
            for (x in listOf(0.06, 0.37, 0.68)) part(x, 0.95, 0.08, x + 0.26, 1.0, 0.88, oak)
        }
        "printer" -> {
            part(0.0, 0.0, 0.0, 1.0, 0.88, 0.75, legs)
            part(0.0, 0.0, 0.75, 1.0, 0.86, 0.98, white)
            part(0.08, 0.16, 0.98, 0.82, 0.74, 1.0, steel)
            part(0.12, 0.88, 0.39, 0.88, 1.0, 0.47, linen)
            part(0.87, 0.50, 0.98, 0.96, 0.73, 1.0, blue)
        }
        "sink" -> {
            part(0.0, 0.0, 0.0, 1.0, 1.0, 0.82, wood)
            part(0.0, 0.0, 0.82, 1.0, 1.0, 0.87, steel)
            part(0.12, 0.24, 0.87, 0.88, 0.90, 0.88, legs)
            part(0.45, 0.05, 0.87, 0.55, 0.15, 1.0, dark)
            part(0.45, 0.15, 0.96, 0.55, 0.45, 1.0, steel)
        }
        "oven", "washing_machine" -> {
            part(0.0, 0.0, 0.0, 1.0, 0.90, 1.0, white)
            part(0.0, 0.90, 0.82, 1.0, 1.0, 1.0, steel)
            for (x in listOf(0.15, 0.73)) part(x, 0.93, 0.86, x + 0.12, 1.0, 0.96, dark)
            if (type == "oven") {
                part(0.06, 0.90, 0.10, 0.94, 0.96, 0.79, dark)
                part(0.10, 0.96, 0.69, 0.90, 1.0, 0.74, steel)
            } else {
                for (step in 0..4) {
                    val inset = listOf(0.31, 0.18, 0.12, 0.18, 0.31)[step]
                    val z = 0.14 + step * 0.12
                    part(inset, 0.90, z, 1.0 - inset, 0.98, z + 0.12, legs)
                    part(inset + 0.06, 0.98, z + 0.02, 0.94 - inset, 1.0, z + 0.10, blue)
                }
            }
        }
        "radiator" -> {
            part(0.0, 0.1, 0.10, 1.0, 0.9, 0.90, steel)
            for (i in 0..9) {
                val x = i / 10.0
                part(x, 0.0, 0.0, x + 0.08, 1.0, 1.0, white)
            }
        }
        "plant", "trash_bin" -> {
            val plant = type == "plant"
            val rim = if (plant) 0.34 else 1.0
            part(0.10, 0.10, 0.0, 0.90, 0.90, rim - 0.06, if (plant) 0xD9C6AF else legs)
            part(0.0, 0.0, rim - 0.06, 1.0, 1.0, rim, if (plant) linen else steel)
            part(0.10, 0.10, rim - 0.04, 0.90, 0.90, rim, dark)
            if (plant) {
                part(0.46, 0.46, rim, 0.54, 0.54, 0.85, wood)
                part(0.0, 0.32, 0.44, 1.0, 0.68, 0.70, 0x3D8663)
                part(0.32, 0.0, 0.52, 0.68, 1.0, 0.82, 0x5A9B5B)
                part(0.2, 0.2, 0.70, 0.8, 0.8, 0.92, 0x2F7556)
                part(0.37, 0.37, 0.92, 0.63, 0.63, 1.0, 0x86B755)
            }
        }
        "floor_lamp", "coat_rack" -> {
            part(0.08, 0.08, 0.0, 0.92, 0.92, 0.04, dark)
            part(0.45, 0.45, 0.04, 0.55, 0.55, 1.0, legs)
            if (type == "floor_lamp") {
                part(0.0, 0.0, 0.78, 1.0, 1.0, 0.89, 0xEFE2CD)
                part(0.10, 0.10, 0.89, 0.90, 0.90, 1.0, linen)
            } else {
                part(0.0, 0.43, 0.84, 1.0, 0.57, 0.89, oak)
                part(0.43, 0.0, 0.91, 0.57, 1.0, 0.96, oak)
            }
        }
        "water_dispenser" -> {
            part(0.0, 0.0, 0.0, 1.0, 0.94, 0.72, white)
            part(0.1, 0.94, 0.36, 0.90, 1.0, 0.62, dark)
            part(0.18, 0.94, 0.55, 0.40, 1.0, 0.60, blue)
            part(0.60, 0.94, 0.55, 0.82, 1.0, 0.60, 0xCB513E)
            part(0.38, 0.38, 0.72, 0.62, 0.62, 0.78, legs)
            part(0.12, 0.12, 0.78, 0.88, 0.88, 0.96, 0x69B2D2)
            part(0.20, 0.20, 0.96, 0.80, 0.80, 1.0, blue)
        }
        "piano" -> {
            feet(0.53)
            part(0.0, 0.0, 0.0, 1.0, 0.56, 1.0, dark)
            part(0.0, 0.56, 0.49, 1.0, 1.0, 0.56, dark)
            part(0.04, 0.56, 0.56, 0.96, 1.0, 0.59, linen)
            for (i in 0..13) {
                val x = 0.06 + i * 0.067
                part(x, 0.56, 0.59, x + 0.034, 0.82, 0.63, dark)
            }
            part(0.26, 0.44, 0.73, 0.74, 0.56, 0.91, wood)
        }
        else -> part(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, steel)
    }
    return volumes.sortedBy { it.top }
}
