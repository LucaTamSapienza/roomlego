package it.roomlego

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert

@Entity(primaryKeys = ["scope", "id"])
data class Snapshot(val scope: String, val id: String, val data: String)

@Entity(primaryKeys = ["scope", "requestId"])
data class Draft(
    val scope: String,
    val requestId: String,
    val buildingId: String,
    val name: String,
    val manifest: String,
    val count: Int,
    val synthetic: Boolean
)

@Dao
interface Store {
    @Query("SELECT data FROM Snapshot WHERE scope = :scope AND id = :id")
    suspend fun read(scope: String, id: String): String?

    @Upsert
    suspend fun write(snapshot: Snapshot)

    @Query("DELETE FROM Snapshot WHERE scope = :scope AND id = :id")
    suspend fun forget(scope: String, id: String)

    @Transaction
    suspend fun published(snapshot: Snapshot, draftId: String) {
        write(snapshot)
        forget(snapshot.scope, draftId)
    }

    @Query("SELECT * FROM Draft WHERE scope = :scope AND buildingId = :building")
    suspend fun drafts(scope: String, building: String): List<Draft>

    @Query("SELECT * FROM Draft WHERE scope = :scope AND count = :frames")
    suspend fun trialDrafts(scope: String, frames: Int): List<Draft>

    @Upsert
    suspend fun retain(draft: Draft)

    @Query("DELETE FROM Draft WHERE scope = :scope AND requestId = :id")
    suspend fun remove(scope: String, id: String)

    @Transaction
    suspend fun received(snapshot: Snapshot, requestId: String) {
        write(snapshot)
        remove(snapshot.scope, requestId)
    }
}

@Database(entities = [Snapshot::class, Draft::class], version = 1, exportSchema = false)
abstract class LocalDb : RoomDatabase() {
    abstract fun store(): Store
}

const val DEMO_NAME = "Appartamento Demo"

fun Building.canonical(demo: Boolean) =
    if (demo && buildingId == DEMO_BUILDING) copy(name = DEMO_NAME) else this

fun Detail.canonical(building: Building) = copy(
    name = building.name, members = building.members,
    layout = layout?.copy(name = building.name, members = building.members)
)

// L'Edge gestisce il retry dopo la ricevuta. Le correzioni dell'autore
// restano locali fino alla conferma o all'arrivo di una versione pubblicata.
fun Floorplan.sameRoom(other: Floorplan) = requestId == other.requestId &&
    roomId == other.roomId && buildingId == other.buildingId && authorUid == other.authorUid

fun Detail.merge(local: Detail?, uid: String? = null): Detail {
    if (local == null || local.buildingId != buildingId) return this
    var merged = copy(localEdits = local.localEdits?.filter {
        it.buildingId == buildingId && (uid == null || it.authorUid == uid)
    })
    for (saved in local.rooms + local.trash.orEmpty()) {
        if (saved.buildingId != buildingId || (uid != null && saved.authorUid != uid)) continue
        val archived = trash.orEmpty().find { it.requestId == saved.requestId }
        val remote = archived ?: rooms.find { it.requestId == saved.requestId }
        require(remote == null || remote.sameRoom(saved)) {
            "Identità della stanza incoerente. Dati locali conservati."
        }
        if (remote == null && saved in local.trash.orEmpty()) continue
        if (remote == null && !saved.confirmed &&
            (saved.syncStatus == "PENDING_SYNC" || !saved.review.isNullOrEmpty() || saved.openings.any { it.confirmed } ||
                local.localEdits.orEmpty().any { it.sameRoom(saved) })) {
            merged = merged.withRoom(saved)
        } else if (remote != null && !remote.confirmed && !saved.confirmed) {
            // Keep the author's draft, including a pending name, through trash and restore.
            val synced = saved.copy(syncStatus = remote.syncStatus, revision = remote.revision)
            if (archived != null) {
                merged = merged.copy(trash = merged.trash.orEmpty().map {
                    if (it.sameRoom(synced)) synced else it
                })
            } else {
                merged = if (local.localEdits.orEmpty().any { it.sameRoom(saved) }) {
                    merged.withEdit(synced)
                } else merged.withRoom(synced)
            }
        }
    }
    return merged
}
