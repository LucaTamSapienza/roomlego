package it.roomlego

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureTest {
    @get:Rule val folder = TemporaryFolder()

    private val id = "13ea6ea1-6562-414f-98b9-7dd547bdeb17"
    private val scope = "demo:utente:api"
    private val building = "casa"
    private val directory get() = File(folder.root, "bursts/$id")

    private fun draft(count: Int): Pair<Draft, JsonObject> {
        val frames = List(count) { index ->
            Frame(index, "f$index.jpg", targetAngle(index).toDouble(), 2.0, -1.0)
        }
        val metadata = Metadata(id, building, "Studio", Dimensions(4.0, 3.0), 57.0, frames)
        val draft = Draft(scope, id, building, "Studio", json.toJson(metadata), count, false)
        val local = JsonParser.parseString(draft.manifest).asJsonObject
        local.addProperty("synthetic", false)
        directory.mkdirs()
        for (frame in frames) {
            val image = File(directory, frame.filename)
            image.writeText("foto ${frame.index}")
            local.getAsJsonArray("frames")[frame.index].asJsonObject.apply {
                addProperty("bytes", image.length())
                addProperty("target_deg", targetAngle(frame.index))
                addProperty("pose_source", if (frame.index == 0) "tap" else "capture_start")
            }
        }
        return draft to JsonParser.parseString(local.toString()).asJsonObject
    }

    private fun restore(draft: Draft, local: JsonObject) =
        Burst.restore(folder.root, draft, scope, building, local)

    @Test
    fun calibratedDraftResumesAndRejectsMismatchedOrIncompleteSettings() {
        val (draft, local) = draft(2)
        val settings = Calibration(1.6, 1.2, 1.0, 0.25, true, SampleSize(1.0, 0.5, 0.75))
        val stored = JsonParser.parseString(draft.manifest).asJsonObject
        stored.add("calibration", json.toJsonTree(settings))
        local.add("calibration", json.toJsonTree(settings))
        val calibrated = draft.copy(manifest = stored.toString())
        assertEquals(settings, restore(calibrated, local).metadata.calibration)
        assertThrows(IllegalArgumentException::class.java) { restore(draft, local) }
        val data = stored["calibration"].asJsonObject
        data.remove("radius_m")
        assertThrows(IllegalArgumentException::class.java) { draft.copy(manifest = stored.toString()).readMetadata() }
        data.addProperty("radius_m", 0.25)
        data["desk"].asJsonObject.remove("height_m")
        assertThrows(IllegalArgumentException::class.java) { draft.copy(manifest = stored.toString()).readMetadata() }
    }

    @Test
    fun sharpnessBoundary() {
        assertFalse(isSharp(79.99))
        assertTrue(isSharp(80.0))
        assertTrue(isSharp(100.0))
    }

    @Test
    fun closureSurvivesDraftReloadAndStaysOutsideMetadata() {
        val (complete, _) = draft(FRAME_COUNT)
        assertNull(complete.closureDegrees)
        val measured = complete.withClosure(7.5)
        val restored = json.fromJson(json.toJson(measured), Draft::class.java)
        assertEquals(7.5, restored.closureDegrees!!, 0.0)
        assertFalse(restored.partialClosure)
        assertTrue(complete.withClosure(3.0, resumed = true).partialClosure)
        assertFalse(restored.resumable)
        val metadata = json.fromJson(restored.manifest, Metadata::class.java)
        assertEquals(complete.manifest, json.toJson(metadata))
        assertEquals(8, metadata.frames.size)
        assertFalse(File(directory, "f8.jpg").exists())
        assertThrows(IllegalArgumentException::class.java) { draft(7).first.withClosure(7.5) }
        assertThrows(IllegalArgumentException::class.java) { complete.copy(synthetic = true).withClosure(7.5) }
    }

    @Test
    fun partialDraftsKeepMetadataAndOnlyAlignOnce() {
        for (count in 1 until FRAME_COUNT) {
            val (draft, local) = draft(count)
            val burst = restore(draft, local)
            assertTrue(burst.resumed)
            assertEquals(draft.manifest, json.toJson(burst.metadata))
            assertNull(burst.origin)
            val first = Pose(310.0, 2.0, -1.0)
            burst.align(first)
            assertEquals(first, burst.origin)
            assertEquals(count, burst.count)
            assertEquals(draft.manifest, json.toJson(burst.metadata))
            assertEquals("foto 0", File(directory, "f0.jpg").readText())
            assertFalse(File(directory, "f$count.jpg").exists())
            assertThrows(IllegalStateException::class.java) { burst.align(first) }
            if (count == 2) {
                assertEquals(90, targetAngle(burst.count))
                assertEquals(90.0, Pose(40.0, 0.0, 0.0).relativeTo(burst.origin!!), 0.001)
            }
        }
    }

    @Test
    fun rejectWrongAccountBuildingOrDraftKind() {
        val (draft, local) = draft(2)
        for (wrong in listOf(
            draft.copy(scope = "altro"), draft.copy(buildingId = "altro"), draft.copy(name = "Altro"),
            draft.copy(synthetic = true), draft.copy(count = 0), draft.copy(count = 8), draft.copy(count = 1)
        )) {
            assertThrows(IllegalArgumentException::class.java) { restore(wrong, local) }
        }
    }

    @Test
    fun rejectMismatchedManifestAndInvalidIndices() {
        val (draft, local) = draft(2)
        val entry = local.getAsJsonArray("frames")[1].asJsonObject
        entry.addProperty("index", 0)
        assertThrows(IllegalArgumentException::class.java) { restore(draft, local) }
        val stored = JsonParser.parseString(draft.manifest).asJsonObject
        stored.getAsJsonArray("frames")[1].asJsonObject.addProperty("index", 0)
        assertThrows(IllegalArgumentException::class.java) { restore(draft.copy(manifest = stored.toString()), local) }
    }

    @Test
    fun rejectMissingTruncatedOrConflictingFiles() {
        val (draft, local) = draft(2)
        val image = File(directory, "f1.jpg")
        File(directory, "f2.jpg").writeText("altro scatto")
        assertThrows(IllegalArgumentException::class.java) { restore(draft, local) }
        File(directory, "f2.jpg").delete()
        image.writeText("foto")
        assertThrows(IllegalArgumentException::class.java) { restore(draft, local) }
        image.delete()
        assertThrows(IllegalArgumentException::class.java) { restore(draft, local) }
        assertEquals("foto 0", File(directory, "f0.jpg").readText())
    }
}
