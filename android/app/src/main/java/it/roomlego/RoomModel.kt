package it.roomlego

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Page { HOME, SETTINGS, BUILDING, NEW, CAPTURE, EDIT, LAYOUT, LAB }

data class Shot(val file: File, val pose: Pose, val source: String)
data class Review(val shot: Shot, val image: Bitmap)

data class Ui(
    val uid: String,
    val demo: Boolean,
    val servers: Servers,
    val page: Page = Page.HOME,
    val buildings: List<Building> = emptyList(),
    val detail: Detail? = null,
    val drafts: List<Draft> = emptyList(),
    val captures: List<SavedCapture> = emptyList(),
    val selected: String? = null,
    val openIn3D: Boolean = false,
    val layout: Layout? = null,
    val burst: Burst? = null,
    val reference: Bitmap? = null,
    val review: Review? = null,
    val reviewDraftId: String? = null,
    val publishedId: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val conflict: Boolean = false,
    val failed: Boolean = false,
    val listenerError: String? = null,
    val layoutDraft: Layout? = null,
    val report: List<Measurement> = emptyList(),
    val hasCsv: Boolean = false,
    val progress: String? = null,
    val remoteUpdate: String? = null,
    val updateSequence: Long = 0,
    val checkedServers: Map<String, Boolean> = emptyMap(),
    val notifications: Boolean = false
) {
    val scope get() = "${if (demo) "demo" else "firebase"}:$uid:${servers.cloud}"
    val room get() = detail?.rooms?.find { it.requestId == selected }
    fun allowsTestImages(buildingId: String?) = BuildConfig.DEBUG && (demo || buildingId?.startsWith("smoke_") == true)
    val canUseTestImages get() = allowsTestImages(detail?.buildingId)
    val archivedEdit get() = detail?.localEdits?.find {
        room?.let { current -> current.confirmed && current.sameRoom(it) && it.authorUid == uid } == true
    }
}

class RoomModel(private val app: Application) : AndroidViewModel(app) {
    private val storage = Room.databaseBuilder(app, LocalDb::class.java, "roomlego.db").build().store()
    private val prefs = app.getSharedPreferences("roomlego", 0)
    private val auth = FirebaseApp.getApps(app).firstOrNull()?.let { FirebaseAuth.getInstance(it) }
    val firebaseReady get() = auth != null
    private fun addresses(demo: Boolean): Servers {
        val initial = if (demo) {
            Servers("http://127.0.0.1:8000", "http://127.0.0.1:8080", "http://127.0.0.1:8001")
        } else Servers(BuildConfig.FIREBASE_EDGE, BuildConfig.FIREBASE_API, BuildConfig.FIREBASE_VISION)
        val prefix = if (demo) "" else "firebase_"
        return Servers(prefs.getString("${prefix}edge", initial.edge)!!,
            prefs.getString("${prefix}cloud", initial.cloud)!!,
            prefs.getString("${prefix}vision", initial.vision)!!)
    }
    private val demoUid = prefs.getString("demo", null)?.takeIf { it in demoUsers }
    private val flow = MutableStateFlow(Ui(
        demoUid ?: auth?.currentUser?.uid.orEmpty(), demoUid != null,
        addresses(demoUid != null), notifications = prefs.getBoolean("notifications", false)
    ))
    val state = flow.asStateFlow()
    private val ui get() = flow.value

    init {
        viewModelScope.launch(Dispatchers.IO) {
            File(app.filesDir, "bursts").listFiles()?.filter { it.name.startsWith(".video-") }
                ?.forEach { it.deleteRecursively() }
        }
        if (ui.uid.isNotEmpty()) runTask { loadHome() }
    }

    private fun update(next: Ui) {
        flow.value = next
    }

    private fun runTask(upload: Boolean = false, action: suspend () -> Unit) {
        if (ui.busy) return
        update(ui.copy(busy = true, message = null, failed = false))
        viewModelScope.launch {
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                val message = when (error) {
                    is FirebaseNetworkException -> "Firebase irraggiungibile. Ripristina Internet e riprova."
                    is HttpFailure, is IllegalArgumentException -> error.message ?: "Dati non validi. Verifica le modifiche."
                    is IOException -> if (upload) "Invio interrotto. Verifica la rete."
                        else "Connessione o file indisponibile. Riprova."
                    else -> "Operazione fallita. Controlla accesso e configurazione."
                }
                val conflict = ui.conflict || (error as? HttpFailure)?.status == 409
                val feedback = if (upload) uploadFeedback(message, conflict) else message
                update(ui.copy(message = feedback, conflict = conflict, failed = true))
            } finally {
                update(ui.copy(busy = false, progress = null))
            }
        }
    }

    private suspend fun token(): String {
        if (ui.demo && ui.uid in demoUsers) return "demo-${ui.uid}"
        val user = auth?.currentUser
        require(user != null && user.uid == ui.uid) { "Accedi di nuovo." }
        return user.getIdToken(false).await().token
            ?: throw IllegalArgumentException("Token Firebase indisponibile. Verifica la connessione e riprova.")
    }

    private fun api(initial: Boolean = false) =
        Api(Servers.parse(ui.servers.edge, ui.servers.cloud, ui.demo, ui.servers.vision), initial)

    private suspend fun loadHome() {
        val cached = storage.read(ui.scope, "buildings")
        val list = cached?.let { json.fromJson(it, Buildings::class.java).buildings }.orEmpty()
        val buildings = if (cached == null && ui.demo && ui.uid != "outsider") {
            listOf(Building(DEMO_BUILDING, DEMO_NAME, listOf("luca", "giovanni")))
        } else list.map { it.canonical(ui.demo) }
        update(ui.copy(buildings = buildings))
        if (buildings.isEmpty() && !ui.demo) refreshOnOpen()
    }

    private suspend fun refreshOnOpen() {
        try {
            refreshBuilding(initial = true)
        } catch (failure: Exception) {
            if (failure is HttpFailure || (failure !is IOException && failure !is FirebaseNetworkException)) throw failure
            update(ui.copy(message = "Server irraggiungibile. Le bozze locali restano disponibili. Riprova con Aggiorna.",
                failed = true))
        }
    }

    fun loginDemo(uid: String) = runTask {
        require(uid in demoUsers) { "Utente demo non disponibile." }
        auth?.signOut()
        prefs.edit().putString("demo", uid).apply()
        update(Ui(uid, true, addresses(true), busy = true))
        loadHome()
    }

    fun login(email: String, password: String) = runTask {
        val firebase = requireNotNull(auth) { "Firebase non configurato." }
        val user = firebase.signInWithEmailAndPassword(email.trim(), password).await().user!!
        prefs.edit().remove("demo").apply()
        update(Ui(user.uid, false, addresses(false), busy = true, notifications = prefs.getBoolean("notifications", false)))
        loadHome()
    }

    fun resetPassword(email: String) = runTask {
        val firebase = requireNotNull(auth) { "Firebase non configurato." }
        val address = email.trim()
        require(validResetEmail(address)) { "Inserisci un indirizzo email valido." }
        val failure = try {
            firebase.sendPasswordResetEmail(address).await()
            null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            error
        }
        update(ui.copy(message = passwordResetMessage(failure)))
    }

    fun logout() {
        if (ui.busy) return
        auth?.signOut()
        prefs.edit().remove("demo").apply()
        update(Ui("", false, addresses(false)))
    }

    fun configure(edge: String, cloud: String, vision: String) = runTask {
        val servers = Servers.parse(edge, cloud, ui.demo, vision)
        val prefix = if (ui.demo) "" else "firebase_"
        prefs.edit().putString("${prefix}edge", servers.edge).putString("${prefix}cloud", servers.cloud)
            .putString("${prefix}vision", servers.vision).apply()
        update(Ui(ui.uid, ui.demo, servers, busy = true, notifications = ui.notifications))
        if (ui.uid.isNotEmpty()) loadHome()
    }

    fun checkServers() = runTask {
        val api = api()
        val status = withContext(Dispatchers.IO) {
            listOf("Edge" to ui.servers.edge, "Cloud" to ui.servers.cloud, "Vision" to ui.servers.vision)
                .filter { it.second.isNotEmpty() }.associate { (name, url) ->
                    name to runCatching { api.health(url) }.isSuccess
                }
        }
        update(ui.copy(checkedServers = status))
    }

    fun refresh() = runTask { refreshBuilding() }

    fun refreshRoom(plan: Floorplan) = runTask {
        if (plan != ui.room) saveDraft(plan)
        refreshBuilding()
    }

    private suspend fun refreshBuilding(initial: Boolean = false) {
        val editing = if (ui.page == Page.EDIT) ui.room else null
        val sequence = ui.updateSequence
        val api = api(initial)
        val token = if (initial) withTimeoutOrNull(5_000) { token() } ?: throw IOException() else token()
        val detail = ui.detail
        if (detail == null) {
            val buildings = withContext(Dispatchers.IO) { api.buildings(token) }.map { it.canonical(ui.demo) }
            storage.write(Snapshot(ui.scope, "buildings", json.toJson(Buildings(buildings))))
            update(ui.copy(buildings = buildings, conflict = false, message = if (initial) null else "Edifici aggiornati."))
        } else {
            val remote = withContext(Dispatchers.IO) { api.detail(token, detail.buildingId) }
            require(remote.buildingId == detail.buildingId && ui.uid in remote.members) { "Accesso negato." }
            val building = Building(remote.buildingId, remote.name, remote.members).canonical(ui.demo)
            val merged = remote.canonical(building).merge(detail, ui.uid)
            val released = detail.rooms.any { pending ->
                pending.authorUid == ui.uid && pending.syncStatus == "PENDING_SYNC" &&
                    merged.rooms.any { it.sameRoom(pending) && it.syncStatus == "SYNCED" }
            }
            val current = editing?.let { original ->
                requireNotNull(merged.rooms.find { it.sameRoom(original) }) {
                    "Stanza assente dal Cloud. La copia locale è conservata."
                }
            }
            val list = ui.buildings.map { if (it.buildingId == building.buildingId) building else it }
            storage.write(Snapshot(ui.scope, "buildings", json.toJson(Buildings(list))))
            saveDetail(merged)
            val draft = ui.layoutDraft
            val stale = draft != null && draft.version != (merged.layout?.version ?: 0)
            val message = when {
                current?.confirmed == true -> "Stanza pubblicata · v1. Confronta la bozza locale."
                current?.syncStatus == "SYNCED" -> "Proposta sincronizzata. Verifica e pubblica."
                current != null -> "L’Edge deve ancora sincronizzare la proposta. Riprova più tardi."
                stale -> "Nuova versione Cloud. La bozza 2D locale è conservata."
                released -> "Proposta sincronizzata. Apri la stanza per verificare e pubblicare."
                initial -> null
                else -> "Stanze e planimetria aggiornate."
            }
            update(ui.copy(page = if (current != null) Page.EDIT else Page.BUILDING,
                layout = null, selected = current?.requestId, conflict = false,
                buildings = list, remoteUpdate = ui.remoteUpdate.takeIf { sequence != ui.updateSequence },
                message = message))
        }
    }

    private fun snapshot(detail: Detail) = Snapshot(ui.scope, "building:${detail.buildingId}", json.toJson(detail))

    private suspend fun saveDetail(detail: Detail) {
        storage.write(snapshot(detail))
        update(ui.copy(detail = detail))
    }

    internal data class CachedBuilding(val detail: Detail, val draft: Layout?, val downloaded: Boolean)

    internal suspend fun cachedBuilding(scope: String, building: Building) = withContext(Dispatchers.IO) {
        val cached = storage.read(scope, "building:${building.buildingId}")
        val detail = cached?.let { json.fromJson(it, Detail::class.java).canonical(building) }
            ?: Detail(building.buildingId, building.name, building.members, emptyList(), null)
        val draft = storage.read(scope, layoutKey(detail))?.let {
            json.fromJson(it, Layout::class.java).copy(name = building.name, members = building.members)
        }
        CachedBuilding(detail, draft, cached != null)
    }

    fun createBuilding(input: String, requestId: String) = runTask {
        val name = input.trim()
        require(ui.page == Page.HOME && name.validRoomName()) { "Inserisci un nome da 1 a 128 caratteri." }
        val api = api()
        val token = token()
        val created = withContext(Dispatchers.IO) { api.createBuilding(token, name, requestId) }
        require(created.name == name && created.members == listOf(ui.uid) &&
            created.buildingId.matches(Regex("bldg_[a-f0-9]{32}"))) { "Risposta dell’edificio non valida." }
        val list = ui.buildings.filterNot { it.buildingId == created.buildingId } + created
        storage.write(Snapshot(ui.scope, "buildings", json.toJson(Buildings(list))))
        update(ui.copy(buildings = list, conflict = false))
        loadBuilding(created, refresh = false)
        storage.write(snapshot(ui.detail!!))
    }

    fun openLab() = runTask {
        require(ui.page == Page.HOME && ui.uid.isNotEmpty())
        val drafts = storage.trialDrafts(ui.scope, FRAME_COUNT).availableForTrials(ui)
        update(ui.copy(page = Page.LAB, drafts = drafts, hasCsv = csvFile().isFile))
    }

    fun open(building: Building) = runTask { loadBuilding(building) }

    private suspend fun loadBuilding(building: Building, refresh: Boolean = true) {
        require(building in ui.buildings && ui.uid in building.members) { "Accesso negato per questo edificio." }
        val (detail, draft) = cachedBuilding(ui.scope, building)
        update(ui.copy(page = Page.BUILDING, detail = detail, layoutDraft = draft, captures = emptyList(),
            drafts = storage.drafts(ui.scope, building.buildingId), hasCsv = csvFile().isFile))
        val archive = archive()
        val captures = withContext(Dispatchers.IO) { archive.list() }
        update(ui.copy(captures = captures))
        if (refresh && detail.rooms.isEmpty()) refreshOnOpen()
    }

    fun go(page: Page) {
        if (ui.busy) return
        ui.review?.shot?.file?.delete()
        val detail = ui.detail
        update(ui.copy(page = page, openIn3D = false, reviewDraftId = null, publishedId = null, checkedServers = emptyMap(),
            message = null, failed = false, conflict = false, burst = null, selected = null,
            review = null, reference = null,
            detail = if (page == Page.HOME) null else detail,
            drafts = if (page == Page.HOME) emptyList() else ui.drafts,
            captures = if (page == Page.HOME) emptyList() else ui.captures,
            layout = if (page == Page.LAYOUT) ui.layoutDraft ?: detail?.layout ?: detail?.emptyLayout() else null,
            layoutDraft = if (page == Page.HOME) null else ui.layoutDraft,
            remoteUpdate = if (page == Page.HOME) null else ui.remoteUpdate,
            listenerError = if (page == Page.HOME) null else ui.listenerError))
    }

    internal fun manage(room: Floorplan, action: RoomAction, name: String? = null) = runTask {
        val detail = ui.detail!!
        val change = detail.changeFor(room, action, name, ui.uid, ui.layoutDraft)
        if (action == RoomAction.RENAME && !room.confirmed) {
            saveDetail(detail.withEdit(room.copy(roomName = change.roomName!!)))
            update(ui.copy(message = "Nome salvato. Pubblica la stanza per condividerlo."))
            return@runTask
        }
        val api = api()
        val token = token()
        try {
            val result = withContext(Dispatchers.IO) { api.changeRoom(token, room, change) }
            saveDetail(detail.applyChange(room, change, result))
        } catch (failure: HttpFailure) {
            throw failure
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            update(ui.copy(conflict = true, failed = true,
                message = "Esito incerto. Aggiorna l’edificio prima di riprovare."))
            return@runTask
        }
        val message = when (action) {
            RoomAction.RENAME -> "Stanza rinominata."
            RoomAction.TRASH -> "Stanza spostata nel cestino."
            RoomAction.RESTORE -> "Stanza ripristinata."
        }
        update(ui.copy(message = message))
    }

    fun edit(room: Floorplan, in3D: Boolean = false) {
        if (!ui.busy) update(ui.copy(page = Page.EDIT, selected = room.requestId, openIn3D = in3D,
            message = null, failed = false, conflict = false))
    }

    fun start(name: String, width: Double, depth: Double, synthetic: Boolean, calibration: Calibration?) = runTask {
        require(!synthetic || ui.canUseTestImages) { "Immagini di test indisponibili per questo edificio." }
        val burst = Burst(app.filesDir, ui.detail!!.buildingId, name, width, depth, synthetic, calibration)
        if (synthetic) {
            withContext(Dispatchers.IO) { generateTestBurst(burst) }
            retain(burst)
        } else update(ui.copy(page = Page.CAPTURE, burst = burst))
    }

    fun resume(draft: Draft) = runTask {
        require(draft in ui.drafts) { "Bozza non disponibile. Riapri l’edificio." }
        val building = ui.detail!!.buildingId
        val scope = ui.scope
        val (burst, reference) = withContext(Dispatchers.IO) {
            try {
                val session = Burst.resume(app.filesDir, draft, scope, building)
                for (frame in session.metadata.frames.drop(1)) {
                    thumbnail(File(session.directory, frame.filename)).recycle()
                }
                session to thumbnail(File(session.directory, "f0.jpg"))
            } catch (failure: Exception) {
                throw IllegalArgumentException("Bozza incompleta o danneggiata. Controlla le foto locali.", failure)
            }
        }
        update(ui.copy(page = Page.CAPTURE, burst = burst, reference = reference))
    }

    fun align(pose: Pose) {
        if (ui.busy || ui.reference == null || ui.burst?.count in setOf(FRAME_COUNT, VIDEO_FRAME_COUNT)) return
        ui.burst!!.align(pose)
        update(ui.copy(reference = null, message = null))
    }

    fun repeatShot() {
        val review = ui.review ?: return
        review.shot.file.delete()
        update(ui.copy(review = null, message = null))
    }

    override fun onCleared() {
        ui.review?.shot?.file?.delete()
        super.onCleared()
    }

    fun capture(session: Burst, shot: Shot) {
        if (session !== ui.burst || ui.busy || ui.review != null || session.count >= FRAME_COUNT) {
            shot.file.delete()
            return
        }
        runTask {
            try {
                val preview = withContext(Dispatchers.IO) {
                    if (checkPhoto(shot.file)) null else thumbnail(shot.file)
                }
                if (preview == null) saveShot(session, shot)
                else update(ui.copy(review = Review(shot, preview)))
            } finally {
                if (ui.review?.shot !== shot) shot.file.delete()
            }
        }
    }

    fun accept(review: Review) = runTask {
        if (ui.review !== review) return@runTask
        update(ui.copy(review = null))
        try {
            saveShot(ui.burst!!, review.shot)
        } finally {
            review.shot.file.delete()
        }
    }

    private suspend fun saveShot(session: Burst, shot: Shot) {
        withContext(Dispatchers.IO) { session.save(shot.file, shot.pose, shot.source) }
        retain(session)
    }

    internal fun captureVideo(session: Burst, result: VideoResult) = runTask {
        if (ui.burst !== session || session.count != 0) return@runTask
        val saved = withContext(Dispatchers.IO + NonCancellable) {
            val output = session.saveVideo(result)
            try {
                storage.retain(draftFor(output))
            } catch (failure: Exception) {
                output.directory.deleteRecursively()
                throw failure
            }
            output
        }
        val draft = draftFor(saved)
        update(ui.copy(burst = saved, drafts = ui.drafts + draft))
        if (result.log != null) {
            val capture = withContext(Dispatchers.IO) {
                runCatching { archive().save(draft, result.log) }.getOrNull()
            }
            update(if (capture != null) {
                ui.copy(captures = listOf(capture) + ui.captures, message = "Copia privata e log sensori salvati.")
            } else {
                ui.copy(failed = true, message = "16 foto salvate. Copia privata e log sensori non salvati.")
            })
        }
        showClosure(saved)
    }

    private fun draftFor(burst: Burst) = Draft(ui.scope, burst.id, burst.metadata.buildingId, burst.name,
        json.toJson(burst.metadata), burst.count, burst.synthetic)

    private suspend fun retain(burst: Burst) {
        val draft = draftFor(burst)
        storage.retain(draft)
        val drafts = ui.drafts.filterNot { it.requestId == draft.requestId } + draft
        update(ui.copy(drafts = drafts))
        showClosure(burst)
    }

    private suspend fun showClosure(burst: Burst) {
        if (burst.count !in setOf(FRAME_COUNT, VIDEO_FRAME_COUNT)) return
        val reference = if (burst.synthetic) null else withContext(Dispatchers.IO) {
            runCatching { thumbnail(File(burst.directory, "f0.jpg")) }.getOrNull()
        }
        if (reference != null) update(ui.copy(reference = reference))
        else finishCapture(burst.id, if (burst.synthetic) "8 immagini di test salvate." else "${burst.count} foto salvate. Prima foto non disponibile per il controllo.")
    }

    fun closeTurn(pose: Pose?) = runTask {
        val session = ui.burst ?: return@runTask
        require(session.count in setOf(FRAME_COUNT, VIDEO_FRAME_COUNT) && ui.reference != null) { "Controllo di chiusura non disponibile." }
        val message = if (pose == null) "${session.count} foto salvate. Controllo saltato." else {
            val origin = requireNotNull(session.origin) { "Posa iniziale mancante. Salta il controllo." }
            val degrees = closureError(origin, pose)
            val draft = ui.drafts.single { it.requestId == session.id }.withClosure(degrees, session.resumed)
            withContext(Dispatchers.IO) { session.saveClosure(degrees) }
            storage.retain(draft)
            update(ui.copy(drafts = ui.drafts.map { if (it.requestId == draft.requestId) draft else it }))
            val archived = ui.captures.any { it.id == draft.requestId }
            val copied = !archived || withContext(Dispatchers.IO) {
                runCatching { archive().saveClosure(draft) }.isSuccess
            }
            closureSummary(degrees, session.resumed) +
                if (copied) "" else " · Scarto salvato solo nella bozza."
        }
        finishCapture(session.id, message)
    }

    private fun finishCapture(id: String, message: String) {
        update(ui.copy(page = Page.BUILDING, burst = null, reference = null,
            reviewDraftId = id, message = message))
    }

    internal fun reviewDraft(draft: Draft?) {
        if (ui.busy || ui.page != Page.BUILDING) {
            return
        }
        if (draft != null && (!draft.complete || draft !in ui.drafts || draft.scope != ui.scope ||
                draft.buildingId != ui.detail?.buildingId)) {
            return
        }
        update(ui.copy(reviewDraftId = draft?.requestId, message = null, failed = false))
    }

    internal suspend fun draftImage(draft: Draft, frame: Int, small: Boolean): Bitmap? {
        if (ui.page != Page.BUILDING || draft.scope != ui.scope || draft.buildingId != ui.detail?.buildingId ||
            draft !in ui.drafts || frame !in 0 until draft.count) {
            return null
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val dir = folder(draft)
                require(dir.canonicalFile.parentFile == File(app.filesDir, "bursts").canonicalFile)
                val file = File(dir, "f$frame.jpg")
                require(file.canonicalFile.parentFile == dir.canonicalFile)
                thumbnail(file, if (small) 192 else 960)
            }.getOrNull()
        }
    }

    private fun folder(draft: Draft) = File(app.filesDir, "bursts/${draft.requestId}")

    internal suspend fun savedScans(home: Ui): Map<Building, List<SavedCapture>> {
        require(home.page == Page.HOME && home.scope == ui.scope && home.uid.isNotEmpty() &&
            (home.demo || auth?.currentUser?.uid == home.uid)) { "Accedi di nuovo." }
        return withContext(Dispatchers.IO) {
            home.buildings.filter { home.uid in it.members }.associateWith { building ->
                CaptureArchive(app.filesDir, app.noBackupFilesDir, home.scope, building.buildingId).list()
            }.filterValues { it.isNotEmpty() }
        }
    }

    private fun archive(building: String = ui.detail!!.buildingId): CaptureArchive {
        require(ui.uid.isNotEmpty() && (ui.demo || auth?.currentUser?.uid == ui.uid)) { "Accedi di nuovo." }
        return CaptureArchive(app.filesDir, app.noBackupFilesDir, ui.scope, building)
    }

    fun saveCapture(draft: Draft) = runTask {
        require(draft in ui.drafts && draft.complete &&
            ui.detail!!.rooms.none { it.requestId == draft.requestId }) { "Bozza non disponibile." }
        val archive = archive()
        val capture = withContext(Dispatchers.IO) {
            try {
                archive.save(draft)
            } catch (error: Exception) {
                throw IllegalArgumentException("Copia fallita. Controlla gli scatti e lo spazio libero.", error)
            }
        }
        update(ui.copy(captures = listOf(capture) + ui.captures, message = "Copia privata salvata. Puoi inviare la bozza."))
    }

    fun deleteCapture(capture: SavedCapture, source: Building? = null) = runTask {
        val archive = if (source == null) {
            require(capture in ui.captures)
            archive()
        } else {
            require(ui.page == Page.HOME && source in ui.buildings && ui.uid in source.members)
            archive(source.buildingId).also { store ->
                require(withContext(Dispatchers.IO) { capture in store.list() }) { "Copia non disponibile." }
            }
        }
        withContext(Dispatchers.IO) { archive.delete(capture.id) }
        update(ui.copy(captures = ui.captures - capture, message = "Copia eliminata."))
    }

    fun replayCapture(capture: SavedCapture, source: Building? = null) = runTask {
        if (source != null) {
            require(ui.page == Page.HOME)
            loadBuilding(source, refresh = false)
        }
        require(capture in ui.captures && (!capture.synthetic || ui.canUseTestImages)) { "Copia non disponibile." }
        val archive = archive()
        val draft = withContext(Dispatchers.IO + NonCancellable) {
            val replay = try {
                archive.replay(capture)
            } catch (error: Exception) {
                throw IllegalArgumentException("Prova fallita. Controlla la copia e lo spazio libero.", error)
            }
            try {
                storage.retain(replay)
            } catch (error: Exception) {
                folder(replay).deleteRecursively()
                throw error
            }
            replay
        }
        update(ui.copy(drafts = ui.drafts + draft, message = "Nuova bozza locale creata. Puoi inviarla all’Edge."))
    }

    fun discard(draft: Draft) = runTask {
        withContext(Dispatchers.IO) { check(folder(draft).deleteRecursively()) }
        storage.remove(ui.scope, draft.requestId)
        update(ui.copy(drafts = ui.drafts - draft))
    }

    fun upload(draft: Draft) = runTask(upload = true) {
        require(draft in ui.drafts && draft.complete && draft.scope == ui.scope &&
            draft.buildingId == ui.detail?.buildingId) { "Bozza incompleta o non disponibile per questo edificio." }
        if (ui.detail!!.rooms.any { it.requestId == draft.requestId }) {
            update(ui.copy(message = "Proposta già presente. Puoi eliminare le foto locali."))
            return@runTask
        }
        val metadata = draft.readMetadata()
        require(metadata.requestId == draft.requestId && metadata.buildingId == draft.buildingId &&
            metadata.frames.size == draft.count) { "Dati della bozza incoerenti." }
        val api = api()
        val token = token()
        update(ui.copy(message = "Invio di ${draft.count} foto all’Edge. Attendi la ricostruzione."))
        val room = withContext(Dispatchers.IO) { api.reconstruct(token, metadata, folder(draft)) }
        require(room.requestId == draft.requestId && room.buildingId == ui.detail!!.buildingId &&
            room.authorUid == ui.uid && room.syncStatus in setOf("SYNCED", "PENDING_SYNC") &&
            room.roomId.isNotBlank() && room.roomName.isNotBlank() && !room.confirmed && room.version == 0 &&
            room.geometry.widthM > 0 && room.geometry.depthM > 0 &&
            room.openings.all { it.wallId in setOf("W1", "W2", "W3", "W4") } &&
            room.furniture.all { it.wallId in setOf("W1", "W2", "W3", "W4") }) {
            "Risposta dell’Edge incoerente."
        }
        val detail = ui.detail!!.withRoom(room)
        storage.received(snapshot(detail), draft.requestId)
        update(ui.copy(detail = detail, drafts = ui.drafts - draft, page = Page.EDIT, selected = room.requestId, openIn3D = false, reviewDraftId = null,
            message = if (room.syncStatus == "PENDING_SYNC") "Proposta salvata. L’Edge riproverà a inviare il JSON."
                else "Proposta sincronizzata. Verifica la stanza prima di pubblicare."))
        val removed = withContext(Dispatchers.IO) { folder(draft).deleteRecursively() }
        if (!removed) update(ui.copy(message = "Pianta ricevuta. Alcuni file locali sono rimasti sul dispositivo."))
    }

    private suspend fun saveDraft(plan: Floorplan) {
        val current = ui.room
        require(plan.authorUid == ui.uid && !plan.confirmed && current != null &&
            !current.confirmed && current.sameRoom(plan) && current.syncStatus == plan.syncStatus) {
            "La stanza è cambiata. Verifica lo stato prima di salvare."
        }
        saveDetail(ui.detail!!.withEdit(plan))
    }

    fun saveRoom(plan: Floorplan, exit: Boolean = false) = runTask {
        saveDraft(plan)
        update(ui.copy(page = if (exit) Page.BUILDING else Page.EDIT,
            selected = if (exit) null else plan.requestId, message = "Modifiche salvate sul dispositivo."))
    }

    fun publishRoom(plan: Floorplan) = runTask {
        saveDraft(plan)
        val payload = plan.forPublication()
        val api = api()
        val token = token()
        try {
            val saved = withContext(Dispatchers.IO) { api.confirm(token, payload) }
            require(saved.confirmed && saved.version == 1 && saved.sameRoom(plan)) {
                "Risposta di pubblicazione incoerente."
            }
            saveDetail(ui.detail!!.published(saved))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: HttpFailure) {
            throw failure
        } catch (failure: Exception) {
            // La richiesta può essere riuscita anche se la risposta o la scrittura locale falliscono.
            update(ui.copy(conflict = true, failed = true,
                message = "Conferma incerta. Ricarica dal Cloud per verificare la versione."))
            return@runTask
        }
        update(ui.copy(page = Page.BUILDING, selected = null, publishedId = plan.requestId, message = null))
    }

    fun dismissEditorMessage() {
        if (ui.page == Page.EDIT && !ui.busy) update(ui.copy(message = null, failed = false))
    }

    fun discardArchivedEdit() = runTask {
        val detail = ui.detail!!
        val archived = ui.archivedEdit ?: return@runTask
        saveDetail(detail.copy(localEdits = detail.localEdits.orEmpty() - archived))
    }

    private fun layoutKey(detail: Detail) = "layout-draft:${detail.buildingId}"

    fun changeLayout(layout: Layout) = runTask {
        storage.write(Snapshot(ui.scope, layoutKey(ui.detail!!), json.toJson(layout)))
        update(ui.copy(layout = layout, layoutDraft = layout))
    }

    fun restoreLayout() = runTask {
        val detail = ui.detail!!
        storage.forget(ui.scope, layoutKey(detail))
        update(ui.copy(layout = detail.layout ?: detail.emptyLayout(), layoutDraft = null, conflict = false))
    }

    fun saveLayout() = runTask {
        val layout = ui.layout!!
        require(layout.rooms.all { p -> ui.detail!!.rooms.any { it.roomId == p.roomId && it.confirmed } }) {
            "Una stanza non è più disponibile. Ripristina la planimetria."
        }
        require(ui.layoutDraft == layout && layout.version == (ui.detail!!.layout?.version ?: 0)) {
            "La bozza si basa su una versione precedente."
        }
        val api = api()
        val token = token()
        val saved = withContext(Dispatchers.IO) { api.save(token, layout) }
        require(saved.version == layout.version + 1 && saved.buildingId == layout.buildingId) {
            "Risposta incoerente. Aggiorna dal Cloud per verificare la planimetria."
        }
        val detail = ui.detail!!.copy(layout = saved)
        storage.published(snapshot(detail), layoutKey(detail))
        update(ui.copy(detail = detail, layout = saved, layoutDraft = null,
            message = "Planimetria salvata · v${saved.version}"))
    }

    private fun csvFile(): File {
        val id = java.security.MessageDigest.getInstance("SHA-256").digest(ui.scope.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(app.filesDir, "benchmark-$id.csv")
    }

    fun export(uri: Uri) = runTask {
        withContext(Dispatchers.IO) {
            val destination = app.contentResolver.openOutputStream(uri) ?: throw IOException()
            destination.use { out -> csvFile().inputStream().use { it.copyTo(out) } }
        }
        update(ui.copy(message = "CSV esportato."))
    }

    fun benchmark(draft: Draft?, repeats: Int, network: TrialNetwork) = runTask {
        require(ui.page == Page.LAB && repeats in setOf(1, 5)) { "Controlla il numero di prove nel laboratorio." }
        require(ui.servers.vision.isNotBlank()) { "Configura Cloud Vision in Server." }
        require(if (draft == null) ui.demo else draft in ui.drafts && draft.count == FRAME_COUNT) {
            "Scegli una bozza completa di 8 foto."
        }
        val api = api()
        val token = token()
        val csv = csvFile()
        val temp = withContext(Dispatchers.IO) { java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "lab").toFile() }
        try {
            val fixture = if (draft == null) withContext(Dispatchers.IO) {
                Burst(temp, ui.detail?.buildingId ?: ui.buildings.firstOrNull { ui.uid in it.members }?.buildingId ?: DEMO_BUILDING, "TEST · Benchmark", 4.0, 3.0, true).also(::generateTestBurst)
            } else null
            val metadata = fixture?.metadata ?: draft!!.readMetadata()
            if (draft != null) {
                require(draft.scope == ui.scope && draft.buildingId == metadata.buildingId &&
                    draft.requestId == metadata.requestId) { "La bozza non corrisponde alla scansione." }
            }
            val pictures = fixture?.directory ?: folder(draft!!)
            val session = withContext(Dispatchers.IO) {
                val context = trialSession(metadata, pictures, ui.servers, ui.demo, network)
                prepareCsv(csv)
                context
            }
            update(ui.copy(report = emptyList()))
            for (repeat in 1..repeats) for (target in trialOrder(repeat)) {
                update(ui.copy(progress = "${target.label} · prova $repeat/$repeats"))
                val measurement = withContext(Dispatchers.IO) {
                    val result = runBenchmark(api, ui.servers, token, metadata, pictures, File(temp, "reduced"),
                        draft?.synthetic ?: true, target, repeat, session, ::resizeJpeg)
                    csv.appendText(result.csv() + "\n")
                    result
                }
                update(ui.copy(report = ui.report + measurement, hasCsv = true))
            }
        } finally {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { temp.deleteRecursively() }
        }
    }

    fun listenerFailed(scope: String, building: String) {
        if (ui.scope == scope && ui.detail?.buildingId == building) {
            update(ui.copy(listenerError = "Avvisi interrotti. Aggiorna l’edificio e riaprilo per riattivarli."))
        }
    }

    fun remoteChanged(scope: String, building: String, message: String): Boolean {
        if (ui.scope != scope || ui.detail?.buildingId != building || ui.demo ||
            auth?.currentUser?.uid != ui.uid) return false
        update(ui.copy(remoteUpdate = message, updateSequence = ui.updateSequence + 1))
        return ui.notifications
    }

    fun setNotifications(enabled: Boolean) {
        prefs.edit().putBoolean("notifications", enabled).apply()
        update(ui.copy(notifications = enabled))
    }
}
