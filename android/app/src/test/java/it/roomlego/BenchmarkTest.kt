package it.roomlego

import java.io.File
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BenchmarkTest {
    @get:Rule val folder = TemporaryFolder()

    private val source = Metadata("original", DEMO_BUILDING, "TEST", Dimensions(4.0, 3.0), 60.0,
        List(8) { Frame(it, "f$it.jpg", it * 45.0, 1.0, -3.2) })

    @Test
    fun eachTargetHasFreshIdAndOnlyCloudResizedUsesReducedFiles() {
        verifyTargets(source, synthetic = true)
    }

    @Test
    fun allTargetsKeepCalibration() {
        verifyTargets(source.copy(calibration = Calibration(1.5, 1.2, 1.0, 0.2)), synthetic = false)
    }

    private fun verifyTargets(metadata: Metadata, synthetic: Boolean) {
        val original = folder.newFolder()
        val temp = File(original, "reduced")
        for (frame in source.frames) File(original, frame.filename).writeBytes(ByteArray(4096))
        MockWebServer().use { server ->
            val calls = java.util.concurrent.atomic.AtomicInteger()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val raw = request.body.clone().readUtf8()
                    val id = raw.substringAfter("\"request_id\":\"").substringBefore('"')
                    val mode = if (calls.getAndIncrement() == 0) "edge" else "cloud"
                    val reply = """{"request_id":"$id","processed_on":"$mode","telemetry":{
                        "input_bytes":${request.bodySize},"cloud_json_bytes":0,"server_decode_ms":1.1,
                        "server_inference_ms":23.3,"server_fusion_ms":0.1,"server_cloud_sync_ms":0}}"""
                    return MockResponse().setBody(reply)
                        .setHeader("X-RoomLego-First-Inference", "0")
                        .setHeader("X-RoomLego-Auth-Ms", "14.3")
                        .setHeader("X-RoomLego-Backend", "opencv")
                }
            }
            val host = server.url("/").toString().trimEnd('/')
            val servers = Servers(host, host, host)
            val api = Api(servers)
            var resized = 0
            val rows = Target.entries.map { target ->
                runBenchmark(api, servers, "demo-luca", metadata, original, temp, synthetic, target, 1) { _, output ->
                    output.writeBytes(ByteArray(256))
                    resized++
                }
            }
            assertEquals(8, resized)
            assertFalse(temp.exists())
            assertEquals(3, rows.map { it.runId }.distinct().size)
            assertTrue(rows.last().sent!! < rows.first().sent!!)
            for (row in rows) {
                val request = server.takeRequest()
                assertEquals(0, request.sequenceNumber)
                assertEquals("/v1/reconstruct", request.path)
                assertEquals("1", request.getHeader("X-RoomLego-Benchmark"))
                assertEquals("Bearer demo-luca", request.getHeader("Authorization"))
                val raw = request.body.readUtf8()
                assertTrue(raw.contains("\"request_id\":\"${row.runId}\""))
                assertTrue(raw.contains("\"roll_deg\":-3.2"))
                if (metadata.calibration == null) assertFalse(raw.contains("\"calibration\""))
                else assertTrue(raw.contains("\"calibration\":${json.toJson(metadata.calibration)}"))
                assertEquals("200", row.status)
                assertEquals("original", row.burstId)
                assertEquals(request.bodySize, row.sent)
                assertEquals("opencv", row.backend)
                assertEquals(23.3, row.inferenceMs!!, 0.0)
                assertEquals(Measurement.HEADER.split(',').size, row.csv().split(',').size)
                assertFalse(row.csv().contains("demo-luca"))
                assertEquals(14.3, row.authMs!!, 0.0)
                if (row.target == Target.EDGE) assertNull(row.wanBytes)
                else assertEquals(row.sent!! + row.received!!, row.wanBytes)
            }
        }
    }

    @Test
    fun oldCsvIsPreservedWithUnknownSessionFields() {
        val file = folder.newFile()
        val row = Measurement("burst", "run", 2, Target.EDGE, true).csv().split(',').take(18).joinToString(",")
        val original = Measurement.ORIGINAL_HEADER + "\n" + row + "\n"
        file.writeText(original)
        repeat(2) { prepareCsv(file) }
        assertEquals(listOf(Measurement.HEADER, row + ",".repeat(7)), file.readLines())
        file.writeText("other\nsample")
        assertThrows(IllegalArgumentException::class.java) { prepareCsv(file) }
        assertEquals("other\nsample", file.readText())
    }

    @Test
    fun sessionBindsOriginalImagesAndPosesAcrossNetworks() {
        val original = folder.newFolder()
        for (frame in source.frames) File(original, frame.filename).writeBytes(ByteArray(128))
        val prod = Servers("https://edge.example", "https://api.example", "https://vision.run.app")
        fun trial(data: Metadata, demo: Boolean = false) =
            trialSession(data, original, prod, demo, TrialNetwork.WIFI)
        val first = trial(source)
        val next = trial(source.copy(requestId = "other", roomName = "another"), true)
        assertNotEquals(first.id, next.id)
        assertEquals("cloud-run", first.deployment)
        assertEquals("local", next.deployment)
        assertEquals(64, first.fingerprint.length)
        assertEquals(first.fingerprint, next.fingerprint)
        assertNotEquals(first.fingerprint, trial(source.copy(captureFovDeg = 59.0)).fingerprint)
        assertNotEquals(first.fingerprint, trial(source.copy(calibration = Calibration(1.45, 2.0, 1.5))).fingerprint)
        File(original, "f0.jpg").writeBytes(ByteArray(128) { 1 })
        assertNotEquals(first.fingerprint, trial(source).fingerprint)
        assertEquals(Target.entries.toSet(), (1..3).map { trialOrder(it).first() }.toSet())
        for (i in 1..5) assertEquals(Target.entries.toSet(), trialOrder(i).toSet())
    }

    @Test
    fun benchmarkReportsOneFailurePerRunEvenWithImmediateRetryHeader() {
        val original = folder.newFolder()
        for (frame in source.frames) File(original, frame.filename).writeBytes(ByteArray(128))
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
            server.enqueue(MockResponse().setResponseCode(500))
            val host = server.url("/").toString().trimEnd('/')
            val servers = Servers(host, host, host)
            val row = runBenchmark(Api(servers), servers, "demo-luca", source, original,
                File(original, "temp"), true, Target.EDGE, 1) { _, _ -> error("resize") }
            assertEquals("503", row.status)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun benchmarkRejectsSixteenFramesBeforeAnyRequest() {
        val video = source.copy(frames = List(16) { Frame(it, "f$it.jpg", videoAngle(it), 0.0) })
        val original = folder.newFolder()
        MockWebServer().use { server ->
            val url = server.url("/").toString().trimEnd('/')
            val servers = Servers(url, url, url)
            for (target in Target.entries) {
                assertThrows(IllegalArgumentException::class.java) {
                    runBenchmark(Api(servers), servers, "demo", video, original, File(original, "tmp"),
                        false, target, 1) { _, _ -> error("resize") }
                }
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun multipartAcceptsExactlyTwentyMiBIncludingHeaders() {
        val original = folder.newFolder()
        for (frame in source.frames) File(original, frame.filename).writeBytes(ByteArray(1))
        val first = File(original, "f0.jpg")
        java.io.RandomAccessFile(first, "rw").use { file ->
            // Keep the number of digits in this part's Content-Length constant.
            file.setLength(LIMIT - 65536)
            val total = multipart(source, original).contentLength()
            file.setLength(file.length() + LIMIT - total)
            assertEquals(LIMIT, multipart(source, original).contentLength())
            file.setLength(file.length() + 1)
            assertThrows(IllegalArgumentException::class.java) { multipart(source, original) }
        }
    }

    @Test
    fun noRequestIfMultipartTooLarge() {
        val original = folder.newFolder()
        for (frame in source.frames) File(original, frame.filename).writeBytes(ByteArray(1))
        java.io.RandomAccessFile(File(original, "f0.jpg"), "rw").use { it.setLength(LIMIT) }
        MockWebServer().use { server ->
            val host = server.url("/").toString().trimEnd('/')
            val servers = Servers(host, host, host)
            val row = runBenchmark(Api(servers), servers, "demo-luca", source, original,
                File(original, "temp"), false, Target.CLOUD_RAW, 1) { _, _ -> error("resize") }
            assertEquals(0, server.requestCount)
            assertNull(row.sent)
            assertEquals("IllegalArgumentException", row.status)
        }
    }

    @Test
    fun visionRequiresHttpsOutsideDemoAndCachedNameMatchesLayout() {
        assertThrows(IllegalArgumentException::class.java) {
            Servers.parse("https://edge.example", "https://api.example", false, "http://127.0.0.1:8001")
        }
        val building = Building(DEMO_BUILDING, "Casa demo", listOf("luca", "giovanni"))
        val cached = Detail(building.buildingId, building.name, building.members, emptyList(), null)
        val migrated = cached.copy(layout = cached.emptyLayout()).canonical(building.canonical(true))
        assertEquals("Appartamento Demo", migrated.name)
        assertEquals(migrated.name, migrated.layout!!.name)
        assertEquals(building, building.canonical(false))
    }
}
