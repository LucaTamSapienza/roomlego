package it.roomlego

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class WalkGeometryTest {
    private val room = Dimensions(4.0, 3.0)
    private val corners = listOf(
        FloorPoint(0.0, 0.0, 0.0), FloorPoint(4.0, 0.0, 0.0),
        FloorPoint(4.0, 0.0, 3.0), FloorPoint(0.0, 0.0, 3.0)
    )
    private val raw = RawIntrinsics(640, 480, 520.0, 510.0, 310.0, 245.0)
    private val identity = floatArrayOf(
        1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1.5f, 2f, 1f
    )

    @Test
    fun portraitOrientationUsesOnlyTheDirectionOfTheRawImageRightEdge() {
        assertEquals(90, portraitRotation(640, 480, 0f, 1200f))
        assertEquals(270, portraitRotation(640, 480, 0f, -1200f))
        assertEquals(0, portraitRotation(480, 640, 800f, 0f))
        assertEquals(180, portraitRotation(480, 640, -800f, 0f))
        assertNull(portraitRotation(640, 480, 500f, 0f))
        assertNull(portraitRotation(480, 640, 0f, 0f))
    }

    @Test
    fun azimuthIsAbsoluteAndRoomCoordinatesFollowTheFourAnchors() {
        val first = requireNotNull(walkFrame(0, room, corners, identity, raw, 90))
        assertEquals(0.0, first.azimuthDeg, 1e-6)
        assertEquals(90.0, first.rollDeg, 1e-6)
        assertEquals(WalkCamera(1.0, 2.0, 1.5, 510.0 / 480.0, 520.0 / 640.0,
            1.0 - 245.0 / 480.0, 310.0 / 640.0), first.camera)
        val moved = corners.map { FloorPoint(12.0 - it.z, 7.0, 5.0 + it.x) }
        val rotated = identity.copyOf().apply {
            this[12] = 10f
            this[13] = 8.5f
            this[14] = 6f
        }
        val second = requireNotNull(walkFrame(1, room, moved, rotated, raw, 90))
        assertEquals(270.0, second.azimuthDeg, 1e-6)
        assertEquals("W4", second.wallHint)
        assertEquals(first.camera, second.camera)
        val walls = listOf(0.0, 90.0, 180.0, 270.0)
        for ((i, yaw) in walls.withIndex()) {
            val angle = Math.toRadians(yaw)
            val pose = identity.copyOf().apply {
                this[0] = cos(angle).toFloat()
                this[2] = sin(angle).toFloat()
                this[8] = -sin(angle).toFloat()
                this[10] = cos(angle).toFloat()
            }
            val frame = requireNotNull(walkFrame(i, room, corners, pose, raw, 90))
            assertEquals(yaw, frame.azimuthDeg, 1e-6)
            assertEquals("W${i + 1}", frame.wallHint)
        }
    }

    @Test
    fun projectedJpegRayMatchesRawCpuRayAtOffCenterPixelsForEveryRotation() {
        val pitch = Math.toRadians(17.0)
        val roll = Math.toRadians(13.0)
        val yaw = Math.toRadians(72.0)
        val right = doubleArrayOf(cos(yaw), 0.0, sin(yaw))
        val up = doubleArrayOf(-sin(yaw) * sin(pitch), cos(pitch), cos(yaw) * sin(pitch))
        val forward = doubleArrayOf(sin(yaw) * cos(pitch), sin(pitch), -cos(yaw) * cos(pitch))
        val pose = identity.copyOf()
        for (i in 0..2) {
            pose[i] = (right[i] * cos(roll) + up[i] * sin(roll)).toFloat()
            pose[i + 4] = (up[i] * cos(roll) - right[i] * sin(roll)).toFloat()
            pose[i + 8] = -forward[i].toFloat()
        }
        for (angle in listOf(0, 90, 180, 270)) {
            val frame = requireNotNull(walkFrame(0, room, corners, pose, raw, angle))
            val camera = requireNotNull(frame.camera)
            assertEquals(72.0, frame.azimuthDeg, 1e-5)
            assertEquals(17.0, frame.pitchDeg, 1e-5)
            assertEquals(listOf(13.0, 103.0, -167.0, -77.0)[angle / 90], frame.rollDeg, 1e-5)
            for ((u, v) in listOf(.2 to .6, .7 to .1, .95 to .9)) {
                val x = (u * raw.width - raw.cx) / raw.fx
                val y = (raw.cy - v * raw.height) / raw.fy
                val ray = DoubleArray(3) { pose[it] * x + pose[4 + it] * y - pose[8 + it] }
                val (px, py) = when (angle) {
                    0 -> u to v
                    90 -> 1 - v to u
                    180 -> 1 - u to 1 - v
                    else -> v to 1 - u
                }
                val a = (px - camera.cx) / camera.fx
                val b = (camera.cy - py) / camera.fy
                val r = Math.toRadians(frame.rollDeg)
                val p = Math.toRadians(frame.pitchDeg)
                val h = a * cos(r) - b * sin(r)
                val z = a * sin(r) + b * cos(r)
                val f = cos(p) - z * sin(p)
                assertEquals(atan2(ray[0], -ray[2]), Math.toRadians(frame.azimuthDeg) + atan2(h, f), 1e-6)
                assertEquals(atan2(ray[1], hypot(ray[0], ray[2])), atan2(sin(p) + z * cos(p), hypot(h, f)), 1e-6)
            }
        }
    }

    @Test
    fun invalidRoomPoseAndIntrinsicsAreRejected() {
        assertNull(walkFrame(0, room, corners.reversed(), identity, raw, 90))
        assertNull(walkFrame(0, room, corners, identity, raw.copy(fx = 0.0), 90))
        assertNull(walkFrame(0, room, corners, identity, raw.copy(cx = Double.NaN), 90))
        for ((axis, value) in listOf(12 to -0.01f, 13 to 3.1f, 13 to .39f, 14 to 3.1f)) {
            val pose = identity.copyOf().apply { this[axis] = value }
            assertNull(walkFrame(0, room, corners, pose, raw, 90))
        }
        val vertical = identity.copyOf().apply { this[9] = -1f; this[10] = 0f }
        assertNull(walkFrame(0, room, corners, vertical, raw, 90))
    }
}
