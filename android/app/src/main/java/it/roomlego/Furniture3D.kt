package it.roomlego

internal fun addFurniture3D(volumes: MutableList<Volume3D>, placement: Placement, item: Furniture) {
    val center = Point(item.xM, item.yM)
    val wood = 0xBB8658
    val oak = 0xD5A578
    val legs = 0x526970
    val linen = 0xFFF9E9
    val teal = 0x5E9A96

    // Coordinate relative all'ingombro, con il retro sul lato della parete.
    fun part(x: Double, y: Double, z: Double, right: Double, front: Double, top: Double, color: Int) {
        fun point(u: Double, v: Double) = center +
            Point((u - 0.5) * item.wM, (v - 0.5) * item.dM).rotate(item.angle)
        val footprint = placement.bounds(point(x, y), point(right, front))
        volumes += Volume3D(footprint, z * item.hM, top * item.hM, color)
    }

    fun feet(top: Double) {
        for (x in listOf(0.06, 0.86)) for (y in listOf(0.06, 0.86)) {
            part(x, y, 0.0, x + 0.08, y + 0.08, top, legs)
        }
    }

    when (item.type) {
        "desk", "table" -> {
            feet(0.91)
            part(0.0, 0.0, 0.91, 1.0, 1.0, 1.0, oak)
            if (item.type == "desk") {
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
            part(0.0, 0.0, 0.45, 1.0, 1.0, 0.56, 0xD57C58)
            part(0.06, 0.0, 0.56, 0.94, 0.16, 1.0, 0xBE6547)
        }
        "sofa" -> {
            feet(0.12)
            part(0.0, 0.0, 0.12, 1.0, 1.0, 0.39, 0x457775)
            part(0.0, 0.0, 0.39, 1.0, 0.22, 1.0, teal)
            for (x in listOf(0.0, 0.87)) {
                part(x, 0.22, 0.39, x + 0.13, 1.0, 0.76, teal)
            }
            for (x in listOf(0.14, 0.505)) {
                part(x, 0.22, 0.39, x + 0.355, 0.98, 0.54, 0x87BDB4)
                part(x, 0.15, 0.54, x + 0.355, 0.34, 0.94, 0x78AEA7)
            }
            part(0.16, 0.34, 0.54, 0.33, 0.52, 0.79, 0xE6AE62)
        }
        "bed" -> {
            part(0.0, 0.0, 0.0, 1.0, 1.0, 0.42, wood)
            part(0.0, 0.0, 0.42, 1.0, 0.06, 1.0, oak)
            part(0.02, 0.06, 0.42, 0.98, 0.99, 0.78, linen)
            part(0.0, 0.32, 0.61, 1.0, 1.0, 0.89, 0x88A6CD)
            part(0.0, 0.32, 0.89, 1.0, 0.4, 0.94, 0xC6D9ED)
            for (x in listOf(0.05, 0.52)) {
                part(x, 0.09, 0.78, x + 0.43, 0.28, 1.0, 0xFFFEF7)
            }
        }
        "bookshelf" -> {
            part(0.0, 0.0, 0.0, 1.0, 0.1, 1.0, 0x815E48)
            for (x in listOf(0.0, 0.94)) part(x, 0.1, 0.0, x + 0.06, 1.0, 1.0, oak)
            val colors = listOf(0xDB9866, 0x88A6CD, 0xE8D088, teal, linen)
            for (row in 0..4) {
                val z = row * 0.24
                part(0.06, 0.1, z, 0.94, 1.0, z + 0.04, oak)
                if (row == 4) continue
                for (book in 0..6) {
                    val x = 0.09 + book * 0.115
                    val top = z + 0.17 + (book + row) % 3 * 0.025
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
        else -> part(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, 0x8BABB5)
    }
}
