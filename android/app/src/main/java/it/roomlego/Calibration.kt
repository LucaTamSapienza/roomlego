package it.roomlego

data class SampleSize(val widthM: Double, val depthM: Double, val heightM: Double) {
    fun fits(cameraHeightM: Double) =
        widthM in 0.2..2.5 && depthM in 0.2..2.5 && heightM in 0.2..2.5 && heightM < cameraHeightM
}

data class Calibration(
    val cameraHeightM: Double,
    val xM: Double,
    val yM: Double,
    val radiusM: Double = 0.0,
    val classroom: Boolean = false,
    val desk: SampleSize? = null,
    val chair: SampleSize? = null
) {
    fun issue(room: Dimensions): String? {
        if (cameraHeightM !in 0.8..2.2) return "Inserisci l’altezza dell’obiettivo tra 0,8 e 2,2 m."
        if (radiusM !in 0.0..0.8) return "Inserisci un raggio tra 0 e 0,8 m."
        if (!fitsBetweenWalls(xM, room.width) || !fitsBetweenWalls(yM, room.depth)) {
            return "Lascia tra il punto di rotazione e ogni parete più spazio del raggio."
        }
        if (!classroom && (desk != null || chair != null)) return "I campioni sono disponibili solo in aula."
        if (desk?.fits(cameraHeightM) == false || chair?.fits(cameraHeightM) == false) {
            return "Per ogni campione inserisci tre misure tra 0,2 e 2,5 m. L’altezza deve essere inferiore a quella dell’obiettivo."
        }
        return null
    }

    private fun fitsBetweenWalls(position: Double, length: Double): Boolean {
        if (!position.isFinite() || !length.isFinite() || position <= radiusM) return false
        // Decimal arithmetic keeps a circle tangent to the far wall outside the valid range.
        return position.toBigDecimal() + radiusM.toBigDecimal() < length.toBigDecimal()
    }
}
