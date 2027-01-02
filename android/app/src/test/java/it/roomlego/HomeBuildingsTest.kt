package it.roomlego

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class HomeBuildingsTest {
    @Test fun createSendsOnlyNameAndStableRequestId() {
        MockWebServer().use { server ->
            val api = Api(Servers("", server.url("/").toString().trimEnd('/')))
            val created = Building("bldg_new", "Università", listOf("alice"))
            repeat(2) {
                server.enqueue(MockResponse().setBody(json.toJson(created)))
                assertEquals(created, api.createBuilding("demo", created.name, "new-request"))
                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertEquals("/v1/buildings", request.path)
                assertEquals("Bearer demo", request.getHeader("Authorization"))
                assertEquals(mapOf("name" to "Università", "request_id" to "new-request"),
                    json.fromJson(request.body.readUtf8(), Map::class.java))
            }
        }
    }

    @Test fun labelsReflectRealCopyCount() {
        assertEquals("Nessuna copia su questo telefono", savedCountLabel(0))
        assertEquals("1 copia su questo telefono", savedCountLabel(1))
        assertEquals("2 copie su questo telefono", savedCountLabel(2))
    }

    @Test fun globalTrialsRespectMembershipAccountServerAndFrameCount() {
        val ui = Ui("alice", true, Servers("edge", "cloud"), buildings = listOf(
            Building("a", "Casa", listOf("alice")),
            Building("b", "Casa", listOf("alice", "bob")),
            Building("c", "Scuola", listOf("bob"))
        ))
        val a = Draft(ui.scope, "one", "a", "Studio", "{}", FRAME_COUNT, false)
        val b = a.copy(buildingId = "b", requestId = "two")
        val drafts = listOf(a, b, a.copy(buildingId = "c"), b.copy(buildingId = "removed"),
            a.copy(scope = ui.copy(uid = "bob").scope), a.copy(scope = ui.copy(demo = false).scope),
            a.copy(scope = ui.copy(servers = Servers("edge", "other")).scope),
            b.copy(count = 5), b.copy(count = VIDEO_FRAME_COUNT))
        assertEquals(listOf(a, b), drafts.availableForTrials(ui))
    }
}
