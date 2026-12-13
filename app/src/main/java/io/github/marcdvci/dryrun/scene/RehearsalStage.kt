package io.github.marcdvci.dryrun.scene

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.ui.foundation.content.SpatialView

private const val TAG = "DryRunProbe"

@Composable
fun RehearsalStage() {
    val root = remember { Entity() }
    DisposableEffect(Unit) {
        val planes =
            PlaneTrackingManager.subscribeAnchorUpdate { u ->
                val a = u.anchor
                val p = a.transform.position
                val q = a.transform.quaternion
                val o = root.convertPositionFrom(Vector3.ZERO, null)
                Log.i(
                    TAG,
                    "PLANE ${u.event} ${a.anchorUUID} ${a.semantics} ${a.planeOrientation} pos=${p.x},${p.y},${p.z} " +
                        "rot=${q.x},${q.y},${q.z},${q.w} box=${a.boundingBoxSize.x},${a.boundingBoxSize.y} root=${o.x},${o.y},${o.z} " +
                        "v=" + a.vertices.joinToString(";") { "%.3f,%.3f,%.3f".format(it.x, it.y, it.z) },
                )
            }
        val meshes =
            MeshTrackingManager.subscribeAnchorUpdate { u ->
                val a = u.anchor
                val p = a.transform.position
                Log.i(
                    TAG,
                    "MESH ${u.event} ${a.anchorUUID} pos=${p.x},${p.y},${p.z} box=${a.boundingBoxSize} " +
                        "verts=${a.vertices.size} tris=${a.indices.size / 3} labels=${a.semantics.groupingBy { it }.eachCount()}",
                )
            }
        PlaneTrackingManager.start()
        MeshTrackingManager.start()
        Log.i(TAG, "START plane=${PlaneTrackingManager.state} mesh=${MeshTrackingManager.state}")
        onDispose {
            planes.cancel()
            meshes.cancel()
            PlaneTrackingManager.stop()
            MeshTrackingManager.stop()
        }
    }
    SpatialView(modifier = Modifier.fillMaxSize()) { content, _ -> content.addEntity(root) }
}
