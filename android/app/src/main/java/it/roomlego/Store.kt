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

    @Query("SELECT * FROM Draft WHERE scope = :scope AND buildingId = :building")
    suspend fun drafts(scope: String, building: String): List<Draft>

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

// L'Edge gestisce il retry dopo la ricevuta. Le correzioni dell'autore
// restano locali fino alla conferma o all'arrivo di una versione pubblicata.
fun Detail.merge(local: Detail?): Detail {
    var merged = this
    for (saved in local?.rooms.orEmpty()) {
        val remote = rooms.find { it.requestId == saved.requestId }
        if (remote == null && saved.syncStatus == "PENDING_SYNC") {
            merged = merged.withRoom(saved)
        } else if (remote != null && !remote.confirmed && !saved.confirmed) {
            merged = merged.withRoom(saved.copy(syncStatus = remote.syncStatus))
        }
    }
    return merged
}
