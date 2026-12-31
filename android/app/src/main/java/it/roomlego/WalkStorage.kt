package it.roomlego

import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class WalkTarget(val scope: String, val building: String, val name: String)
internal data class WalkPhoto(val frame: Frame, val jpeg: ByteArray)

private val walkFiles = Mutex()

// The only durable copy is a confirmed, complete draft. The marker is created
// before any photos, so a process death before retain() leaves a removable folder.
internal suspend fun saveWalk(
    files: File, storage: Store, target: WalkTarget, room: Dimensions, photos: List<WalkPhoto>
): String = walkFiles.withLock {
    require(target.scope.isNotBlank() && target.building.isNotBlank() && target.name.isNotBlank() &&
        target.name.length <= 100 && !target.name.startsWith("TEST ·") && photos.size in WALK_MIN..WALK_MAX)
    val id = UUID.randomUUID().toString()
    val frames = photos.map { it.frame }
    val metadata = Metadata(id, target.building, target.name, room,
        requireNotNull(frames.first().camera).fov, frames, mode = WALK_MODE)
    metadata.validateCapture()
    val draft = Draft(target.scope, id, target.building, target.name, json.toJson(metadata), frames.size, false)
    val local = json.toJsonTree(metadata).asJsonObject.apply {
        addProperty("synthetic", false)
        getAsJsonArray("frames").forEachIndexed { index, entry ->
            entry.asJsonObject.addProperty("pose_source", "arcore")
            entry.asJsonObject.addProperty("bytes", photos[index].jpeg.size)
        }
    }
    val directory = File(files, "bursts/$id")
    if (!directory.mkdirs()) throw IOException()
    try {
        if (!File(directory, ".walk").createNewFile()) throw IOException()
        for ((index, photo) in photos.withIndex()) {
            File(directory, "f$index.jpg").writeBytes(photo.jpeg)
        }
        File(directory, "metadata.json").writeText(local.toString())
        validateDraft(draft, target.scope, target.building, local, directory)
        multipart(metadata, directory)
        storage.retain(draft)
        id
    } catch (failure: Exception) {
        directory.deleteRecursively()
        throw failure
    }
}

internal suspend fun cleanWalkFolders(files: File, storage: Store) = walkFiles.withLock {
    val folders = File(files, "bursts").listFiles()?.filter { File(it, ".walk").isFile }.orEmpty()
    if (folders.isEmpty()) return@withLock
    val retained = storage.draftIds().toSet()
    folders.filterNot { it.name in retained }.forEach { it.deleteRecursively() }
}
