package it.roomlego

import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.hypot

const val WALK_MODE = "walk"
internal const val WALK_MIN = 6
internal const val WALK_MAX = 16
internal const val WALK_BASELINE = .45

data class WalkCamera(
    val xM: Double, val yM: Double, val heightM: Double,
    val fx: Double, val fy: Double, val cx: Double, val cy: Double
) {
    internal val fov get() = Math.toDegrees(2 * atan(.5 / fx))

    internal fun valid(room: Dimensions) =
        xM in 0.0..room.width && yM in 0.0..room.depth && heightM in .4..3.0 &&
            fx in .1..10.0 && fy in .1..10.0 && cx > 0 && cx < 1 && cy > 0 && cy < 1
}

internal fun List<Frame>.baseline(): Double {
    var largest = 0.0
    for (i in indices) {
        val a = requireNotNull(this[i].camera)
        for (j in 0 until i) {
            val b = requireNotNull(this[j].camera)
            largest = maxOf(largest, hypot(a.xM - b.xM, a.yM - b.yM))
        }
    }
    return largest
}

internal fun Metadata.validateCapture() {
    if (mode == "assisted") {
        require(frames.none { it.camera != null }) { "Posa AR in una scansione standard." }
        return
    }
    require(mode == WALK_MODE && calibration == null && frames.size in WALK_MIN..WALK_MAX &&
        declaredDimensionsM.width in .8..100.0 && declaredDimensionsM.depth in .8..100.0 &&
        frames.all { frame ->
            frame.camera?.valid(declaredDimensionsM) == true &&
                frame.azimuthDeg >= 0 && frame.azimuthDeg < 360 &&
                frame.pitchDeg > -90 && frame.pitchDeg < 90 && frame.rollDeg in -180.0..180.0
        } && captureFovDeg > 0 && captureFovDeg < 180 &&
        kotlin.math.abs(captureFovDeg - requireNotNull(frames.first().camera).fov) < 1e-6 &&
        frames.baseline() >= WALK_BASELINE) { "Controlla le foto e le posizioni del Percorso AR." }
}

// The preview transform is used only to choose the pixel rotation. Its crop and
// scale do not apply to the CPU image or to its intrinsics.
internal fun portraitRotation(width: Int, height: Int, rightX: Float, rightY: Float): Int? {
    if (width <= 0 || height <= 0 || !rightX.isFinite() || !rightY.isFinite()) return null
    return when {
        width > height && kotlin.math.abs(rightY) > kotlin.math.abs(rightX) -> if (rightY > 0) 90 else 270
        height > width && kotlin.math.abs(rightX) > kotlin.math.abs(rightY) -> if (rightX > 0) 0 else 180
        else -> null
    }
}

internal data class RawIntrinsics(
    val width: Int, val height: Int,
    val fx: Double, val fy: Double, val cx: Double, val cy: Double
)

// The corner order must preserve the identity of the front and right walls.
internal fun walkDimensions(corners: List<FloorPoint>): Dimensions? {
    val dimensions = floorDimensions(corners) ?: return null
    if (dimensions.width > 100.0 || dimensions.depth > 100.0) return null
    val (a, b, _, d) = corners
    val winding = (b.x - a.x) * (d.z - a.z) - (b.z - a.z) * (d.x - a.x)
    return dimensions.takeIf { winding > 0 }
}

internal data class WalkLook(val x: Double, val y: Double, val height: Double, val yaw: Double, val pitch: Double) {
    fun distance(camera: WalkCamera) = hypot(x - camera.xM, y - camera.yM)
}

// The optical axis is unchanged by the JPEG rotation. Use the same physical
// pose and room axes for the live compass and the saved shot.
internal fun walkLook(room: Dimensions, corners: List<FloorPoint>, pose: FloatArray): WalkLook? {
    if (walkDimensions(corners) == null || pose.size != 16 || pose.any { !it.isFinite() }) return null
    // Fit a horizontal rectangle to all four anchors in the current world frame.
    // The rotation averages the two width vectors and the two depth vectors
    // turned back by 90 degrees. Keep the confirmed dimensions fixed.
    val (a, b, c, d) = corners
    val axisX = b.x + c.x - a.x - d.x + c.z + d.z - a.z - b.z
    val axisZ = b.z + c.z - a.z - d.z - (c.x + d.x - a.x - b.x)
    val length = hypot(axisX, axisZ)
    if (length < 1e-6) return null
    val rightX = axisX / length
    val rightZ = axisZ / length
    val dx = pose[12] - corners.map { it.x }.average()
    val dz = pose[14] - corners.map { it.z }.average()
    val x = room.width / 2 + dx * rightX + dz * rightZ
    val y = room.depth / 2 - dx * rightZ + dz * rightX
    val height = pose[13] - corners.map { it.y }.average()

    val forwardX = -pose[8] * rightX - pose[10] * rightZ
    val forwardY = pose[8] * rightZ - pose[10] * rightX
    val horizontal = hypot(forwardX, forwardY)
    if (horizontal < 1e-6) return null
    val yaw = (Math.toDegrees(atan2(forwardX, -forwardY)) + 360) % 360
    val pitch = Math.toDegrees(atan2(-pose[9].toDouble(), horizontal))
    return WalkLook(x, y, height, yaw, pitch)
}

// ARCore pose is column-major, +X right, +Y up, -Z forward, in raw image axes.
// The same clockwise rotation is applied to the JPEG and to its camera basis.
internal fun walkFrame(
    index: Int, room: Dimensions, corners: List<FloorPoint>, pose: FloatArray,
    raw: RawIntrinsics, rotation: Int
): Frame? {
    if (raw.width <= 0 || raw.height <= 0) return null
    val (x, y, height, yaw, pitch) = walkLook(room, corners, pose) ?: return null
    val fx = raw.fx / raw.width
    val fy = raw.fy / raw.height
    val cx = raw.cx / raw.width
    val cy = raw.cy / raw.height
    val lens = when (rotation) {
        0 -> WalkCamera(x, y, height, fx, fy, cx, cy)
        90 -> WalkCamera(x, y, height, fy, fx, 1 - cy, cx)
        180 -> WalkCamera(x, y, height, fx, fy, 1 - cx, 1 - cy)
        270 -> WalkCamera(x, y, height, fy, fx, cy, 1 - cx)
        else -> return null
    }
    if (!lens.valid(room)) return null

    val rawRight = pose[1].toDouble()
    val rawUp = pose[5].toDouble()
    val roll = when (rotation) {
        0 -> atan2(rawRight, rawUp)
        90 -> atan2(rawUp, -rawRight)
        180 -> atan2(-rawRight, -rawUp)
        else -> atan2(-rawUp, rawRight)
    }
    return Frame(index, "f$index.jpg", yaw, pitch, Math.toDegrees(roll), camera = lens)
}
