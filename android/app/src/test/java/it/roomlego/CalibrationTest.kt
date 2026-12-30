package it.roomlego

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CalibrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val room = Dimensions(4.0, 3.0)
    private val center = Calibration(1.45, 2.0, 1.5)
    private val size = SampleSize(1.2, 0.6, 0.75)

    @Test
    fun standardAndSyntheticOmitCalibrationAndCalibratedUsesOnlyContractKeys() {
        fun metadata(settings: Calibration?, synthetic: Boolean = false) =
            Burst(folder.root, "casa", "Studio", 4.0, 3.0, synthetic, settings).metadata
        assertFalse(json.toJsonTree(metadata(null)).asJsonObject.has("calibration"))
        assertFalse(json.toJsonTree(metadata(null, true)).asJsonObject.has("calibration"))
        assertThrows(IllegalArgumentException::class.java) { metadata(center, true) }
        val ordinary = JsonParser.parseString("""{
            "camera_height_m":1.45,"x_m":2,"y_m":1.5,"radius_m":0,"classroom":false
        }""")
        assertEquals(ordinary, json.toJsonTree(metadata(center)).asJsonObject["calibration"])
        val settings = center.copy(classroom = true, radiusM = 0.3, chair = size)
        val classroom = JsonParser.parseString("""{
            "camera_height_m":1.45,"x_m":2,"y_m":1.5,"radius_m":0.3,"classroom":true,
            "chair":{"width_m":1.2,"depth_m":0.6,"height_m":0.75}
        }""")
        assertEquals(classroom, json.toJsonTree(metadata(settings)).asJsonObject["calibration"])
    }

    @Test
    fun radiusMustStayStrictlyInsideAllWallsEvenAtZero() {
        for (r in listOf(0.0, 0.5)) {
            val settings = center.copy(radiusM = r)
            assertNotNull(settings.copy(xM = r).issue(room))
            assertNotNull(settings.copy(yM = r).issue(room))
            assertNotNull(settings.copy(xM = room.width - r).issue(room))
            assertNotNull(settings.copy(yM = room.depth - r).issue(room))
            assertNull(settings.copy(xM = r + 0.001).issue(room))
        }
        assertNotNull(center.copy(xM = 2.8, radiusM = 0.3).issue(Dimensions(3.1, 3.0)))
        assertNull(center.copy(radiusM = 0.8).issue(room))
        assertNotNull(center.copy(radiusM = 0.801).issue(room))
        assertNotNull(center.copy(radiusM = -0.01).issue(room))
        assertNotNull(center.copy(xM = Double.NaN).issue(room))
        assertNotNull(center.copy(yM = Double.POSITIVE_INFINITY).issue(room))
    }

    @Test
    fun lensAndSamplesUseInclusiveBoundsExceptForSampleHeightComparedWithLens() {
        for (height in listOf(0.8, 2.2)) assertNull(center.copy(cameraHeightM = height).issue(room))
        for (height in listOf(0.799, 2.201, Double.NaN)) assertNotNull(center.copy(cameraHeightM = height).issue(room))
        assertNotNull(center.copy(desk = size).issue(room))
        assertNotNull(center.copy(chair = size).issue(room))
        val classroom = center.copy(classroom = true)
        assertNull(classroom.issue(room))
        assertNull(classroom.copy(desk = SampleSize(0.2, 2.5, 0.2), chair = size).issue(room))
        for (bad in listOf(size.copy(widthM = 0.19), size.copy(depthM = 2.51),
            size.copy(heightM = 0.19), size.copy(heightM = 1.45), size.copy(heightM = 1.5))) {
            assertNotNull(classroom.copy(desk = bad).issue(room))
            assertNotNull(classroom.copy(chair = bad).issue(room))
        }
    }
}
