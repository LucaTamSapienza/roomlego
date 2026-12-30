package it.roomlego

import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val files get() = File(folder.root, "files")
    private val privateFiles get() = File(folder.root, "no_backup")
    private val scope = "demo:alice:api"
    private val building = "house"
    private val archive get() = CaptureArchive(files, privateFiles, scope, building)
    private fun work(id: String) = File(files, "bursts/$id")

    private fun fixture(synthetic: Boolean = false, calibration: Calibration? = null, video: Boolean = false): Draft {
        val id = UUID.randomUUID().toString()
        val frames = List(if (video) VIDEO_FRAME_COUNT else FRAME_COUNT) {
            Frame(it, "f$it.jpg", if (video) videoAngle(it) else targetAngle(it).toDouble(), 0.0)
        }
        val metadata = Metadata(id, building, "Studio", Dimensions(4.0, 3.0), 60.0, frames, calibration = calibration)
        val draft = Draft(scope, id, building, metadata.roomName, json.toJson(metadata), frames.size, synthetic)
        val local = JsonParser.parseString(draft.manifest).asJsonObject
        local.addProperty("synthetic", synthetic)
        work(id).mkdirs()
        for (frame in frames) {
            val image = File(work(id), frame.filename)
            image.writeBytes(byteArrayOf(1, frame.index.toByte(), 2))
            local["frames"].asJsonArray[frame.index].asJsonObject.apply {
                addProperty("bytes", image.length())
                addProperty("target_deg", frame.azimuthDeg)
                if (video) addProperty("elapsed_ns", 1_000_000_000L + frame.index)
                addProperty("pose_source", if (synthetic) "synthetic" else if (video) "video" else "tap")
            }
        }
        if (!synthetic) local.recordClosure(2.5, true)
        File(work(id), "metadata.json").writeText(local.toString())
        return if (synthetic) draft else draft.withClosure(2.5, true)
    }

    @Test
    fun copySurvivesWorkCleanupAndReplayIsIndependent() {
        val draft = fixture()
        val source = work(draft.requestId)
        File(source, "metadata.json").appendText("\n")
        val original = source.listFiles()!!.associate { it.name to it.readBytes() }
        assertTrue(archive.list().isEmpty())
        val capture = archive.save(draft)
        assertThrows(IllegalArgumentException::class.java) { archive.save(draft) }
        val saved = privateFiles.walk().single { it.name == draft.requestId }
        val pending = File(saved.parentFile, ".pending-${UUID.randomUUID()}")
        pending.mkdir()
        File(pending, "f0.jpg").writeBytes(byteArrayOf(1))
        assertEquals(listOf(capture), archive.list())
        assertFalse(pending.exists())
        assertEquals(original.keys, saved.list()!!.toSet())
        original.forEach { (name, bytes) -> assertArrayEquals(bytes, File(saved, name).readBytes()) }
        val first = archive.replay(capture)
        assertNotEquals(draft.requestId, first.requestId)
        assertEquals(draft.copy(requestId = first.requestId, manifest = first.manifest), first)
        assertArrayEquals(original.getValue("metadata.json"), File(source, "metadata.json").readBytes())
        source.deleteRecursively()
        val second = archive.replay(archive.list().single())
        assertNotEquals(first.requestId, second.requestId)
        val local = JsonParser.parseString(File(work(second.requestId), "metadata.json").readText()).asJsonObject
        validateDraft(second, scope, building, local, work(second.requestId))
        assertTrue(second.partialClosure)
        assertEquals(2.5, second.closureDegrees!!, 0.0)
        archive.delete(capture.id)
        assertTrue(archive.list().isEmpty())
        assertTrue(work(first.requestId).isDirectory)
        assertTrue(work(second.requestId).isDirectory)
    }

    @Test
    fun videoLogStaysInExplicitPrivateCopyAndReplayKeepsEdgeContract() {
        val draft = fixture()
        val source = work(draft.requestId)
        val file = File(source, "metadata.json")
        val local = JsonParser.parseString(file.readText()).asJsonObject
        local["frames"].asJsonArray.forEach { it.asJsonObject.addProperty("pose_source", "video") }
        file.writeText(local.toString())
        val log = "elapsed_ns,type,x,y,z,w,frame,variance\n123,gyro_rad_s,1,2,3,,,\n"
        val capture = archive.save(draft, log)
        val saved = privateFiles.walk().single { it.name == draft.requestId }
        assertEquals(log, File(saved, "sensors.csv").readText())
        assertFalse(File(source, "sensors.csv").exists())
        val replay = archive.replay(capture)
        assertFalse(File(work(replay.requestId), "sensors.csv").exists())
        assertEquals(draft.readMetadata().copy(requestId = replay.requestId), replay.readMetadata())
        val replayFile = File(work(replay.requestId), "metadata.json")
        val replayLocal = JsonParser.parseString(replayFile.readText()).asJsonObject
        validateDraft(replay, scope, building, replayLocal, work(replay.requestId))
        archive.save(replay)
        assertFalse(File(saved.parentFile, "${replay.requestId}/sensors.csv").exists())
    }

    @Test
    fun videoArchiveReplaysAllFramesAndKeepsLocalTimestampsOutOfMultipart() {
        val draft = fixture(video = true)
        assertTrue(draft.complete)
        assertFalse(draft.resumable)
        val capture = archive.save(draft)
        assertNotNull(archive.reviewFrame(capture.id, 15))
        assertNull(archive.reviewFrame(capture.id, 16))
        val replay = archive.replay(capture)
        assertEquals(16, replay.count)
        assertEquals(2.5, replay.closureDegrees!!, 0.0)
        val folder = work(replay.requestId)
        val local = JsonParser.parseString(File(folder, "metadata.json").readText()).asJsonObject
        val frames = local["frames"].asJsonArray
        assertEquals(1_000_000_015L, frames[15].asJsonObject["elapsed_ns"].asLong)
        val metadata = validateDraft(replay, scope, building, local, folder)
        val body = multipart(metadata, folder)
        assertEquals(17, body.parts.size)
        val wire = okio.Buffer()
        body.writeTo(wire)
        val payload = wire.readUtf8()
        assertFalse(payload.contains("elapsed_ns"))
        assertFalse(payload.contains("target_deg"))
        assertTrue(payload.contains("f15.jpg"))
        assertTrue(body.contentLength() < LIMIT)
        frames[15].asJsonObject.addProperty("elapsed_ns", 1_000_000_014L)
        assertThrows(IllegalArgumentException::class.java) {
            validateDraft(replay, scope, building, local, folder)
        }
    }

    @Test
    fun lateClosureUpdatesOnlyTheMatchingArchive() {
        val draft = fixture()
        val capture = archive.save(draft)
        val updated = draft.withClosure(3.75)
        assertThrows(IllegalArgumentException::class.java) {
            archive.saveClosure(updated.copy(scope = "other"))
        }
        assertEquals(2.5, archive.replay(capture).closureDegrees!!, 0.001)
        archive.saveClosure(updated)
        val replay = archive.replay(capture)
        assertEquals(3.75, replay.closureDegrees!!, 0.001)
        assertFalse(replay.partialClosure)
        archive.delete(capture.id)
        assertThrows(IOException::class.java) { archive.saveClosure(updated) }
        assertTrue(archive.list().isEmpty())
    }

    @Test
    fun replayPreservesBothClassroomSamplesAndRotationPoint() {
        val calibration = Calibration(1.5, 1.2, 2.0, 0.25, true,
            SampleSize(1.0, 0.5, 0.75), SampleSize(0.4, 0.5, 0.9))
        val draft = fixture(calibration = calibration)
        val replay = archive.replay(archive.save(draft))
        assertEquals(draft.readMetadata().copy(requestId = replay.requestId), replay.readMetadata())
        val local = JsonParser.parseString(File(work(replay.requestId), "metadata.json").readText()).asJsonObject
        assertEquals(calibration, validateDraft(replay, scope, building, local, work(replay.requestId)).calibration)
    }

    @Test
    fun isolationAndSyntheticReplay() {
        val draft = fixture(true)
        val capture = archive.save(draft)
        for ((account, house) in listOf("firebase:alice:api" to building, "demo:bob:api" to building,
            "demo:alice:other" to building, scope to "other")) {
            val other = CaptureArchive(files, privateFiles, account, house)
            assertTrue(other.list().isEmpty())
            assertThrows(IOException::class.java) { other.replay(capture) }
            assertThrows(IllegalArgumentException::class.java) { other.save(draft) }
            other.delete(capture.id)
        }
        assertTrue(archive.replay(archive.list().single()).synthetic)
        assertThrows(IllegalArgumentException::class.java) { archive.delete("../anything") }
    }

    @Test
    fun reviewReadsOnlyMatchingVoluntaryCopyAndRequestedFrame() {
        val draft = fixture()
        val id = draft.requestId
        assertNull(archive.reviewFrame(id, 3))
        archive.save(draft)
        val saved = privateFiles.walk().single { it.name == id }
        assertEquals(File(saved, "f3.jpg"), archive.reviewFrame(id, 3))
        assertNull(archive.reviewFrame(id, 8))
        assertNull(archive.reviewFrame("../anything", 3))
        assertNull(CaptureArchive(files, privateFiles, "demo:bob:api", building).reviewFrame(id, 3))
        assertNull(CaptureArchive(files, privateFiles, scope, "other").reviewFrame(id, 3))
        File(saved, "f3.jpg").writeBytes(byteArrayOf(1))
        assertNull(archive.reviewFrame(id, 3))
        assertEquals(File(saved, "f7.jpg"), archive.reviewFrame(id, 7))
        archive.delete(id)
        assertNull(archive.reviewFrame(id, 7))
    }

    @Test
    fun incompleteOrDamagedCopiesCannotBeReused() {
        val draft = fixture()
        assertThrows(IllegalArgumentException::class.java) { archive.save(draft.copy(count = 7)) }
        val image = File(work(draft.requestId), "f7.jpg")
        image.writeText("")
        assertThrows(IllegalArgumentException::class.java) { archive.save(draft) }
        assertTrue(archive.list().isEmpty())
        val valid = fixture()
        val capture = archive.save(valid)
        val saved = privateFiles.walk().single { it.name == valid.requestId }
        File(saved, "f0.jpg").delete()
        assertThrows(IllegalArgumentException::class.java) { archive.replay(capture) }
        File(saved, "metadata.json").delete()
        assertNull(archive.list().single().name)
        archive.delete(capture.id)
        assertTrue(archive.list().isEmpty())
    }
}
