package io.github.marcdvci.dryrun.sense

import android.util.Log
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import io.github.marcdvci.dryrun.core.RoomBuilder
import io.github.marcdvci.dryrun.core.ScanPiece
import io.github.marcdvci.dryrun.core.ScanPlane
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.core.Vec3
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Collects what PICO scene understanding reports about the room and hands it to the engine once it has
 * gone quiet. Only shapes and labels are read; the app never sees a camera image.
 */
class RoomScanner {
    private val pieces = LinkedHashMap<UUID, List<ScanPiece>>()
    private val planes = LinkedHashMap<UUID, ScanPlane>()
    private var subscriptions: List<Cancellable> = emptyList()
    private var lastNews = 0L

    fun start() {
        subscriptions =
            listOf(
                MeshTrackingManager.subscribeAnchorUpdate { u ->
                    if (u.event == AnchorUpdate.Event.REMOVED) pieces.remove(u.anchor.anchorUUID)
                    else pieces[u.anchor.anchorUUID] = u.anchor.toPieces()
                    lastNews = System.nanoTime()
                },
                PlaneTrackingManager.subscribeAnchorUpdate { u ->
                    if (u.event == AnchorUpdate.Event.REMOVED) planes.remove(u.anchor.anchorUUID)
                    else planes[u.anchor.anchorUUID] = u.anchor.toPlane()
                    lastNews = System.nanoTime()
                },
            )
        lastNews = System.nanoTime()
        MeshTrackingManager.start()
        PlaneTrackingManager.start()
    }

    fun stop() {
        subscriptions.forEach { it.cancel() }
        subscriptions = emptyList()
        MeshTrackingManager.stop()
        PlaneTrackingManager.stop()
    }

    /** Waits until nothing new has arrived for a moment, then builds the room. Null when no floor was seen. */
    suspend fun room(onProgress: (Map<String, Int>) -> Unit): ScannedRoom? {
        val begun = System.nanoTime()
        while (true) {
            delay(250)
            onProgress(pieces.values.flatten().groupingBy { it.label }.eachCount())
            val quiet = (System.nanoTime() - lastNews) / 1e9
            val waited = (System.nanoTime() - begun) / 1e9
            val hasFloor = pieces.values.any { p -> p.any { it.label == "FLOOR" } }
            if (hasFloor && quiet > QUIET || waited > PATIENCE) break
        }
        val seen = pieces.values.flatten()
        val flat = planes.values.toList()
        return withContext(Dispatchers.Default) {
            val t = System.nanoTime()
            RoomBuilder(seen, flat).build("This room").also {
                Log.i(TAG, "room from ${seen.size} pieces in ${(System.nanoTime() - t) / 1_000_000} ms: ${it?.room?.obstacles?.size} obstacles")
            }
        }
    }

    private fun MeshAnchor.toPieces(): List<ScanPiece> {
        val at = transform.position
        val turn = transform.quaternion
        val world = vertices.map { it.placed(at, turn) }
        if (world.isEmpty() || indices.size < 3) return emptyList()
        val labels = semantics
        val triangles = indices
        // One anchor may hold several things; each label becomes a piece of its own.
        val byLabel = LinkedHashMap<String, ArrayList<Int>>()
        for (i in 0 until triangles.size / 3) {
            val label = labels.getOrNull(triangles[i * 3])?.name ?: "UNKNOWN"
            byLabel.getOrPut(label) { ArrayList() }.apply { for (k in 0..2) add(triangles[i * 3 + k]) }
        }
        return byLabel.map { (label, list) -> ScanPiece("$anchorUUID-$label", label, world, list.toIntArray()) }
    }

    private fun PlaneAnchor.toPlane() =
        ScanPlane(
            anchorUUID.toString(),
            semantics.name,
            vertices.map { it.placed(transform.position, transform.quaternion) },
            planeOrientation != PlaneOrientation.VERTICAL,
        )

    private fun Vector3.placed(at: Vector3, turn: Quat): Vec3 {
        val p = turn.rotateVector(this)
        return Vec3((p.x + at.x).toDouble(), (p.y + at.y).toDouble(), (p.z + at.z).toDouble())
    }

    private companion object {
        const val TAG = "DryRun"
        const val QUIET = 1.6
        const val PATIENCE = 14.0
    }
}
