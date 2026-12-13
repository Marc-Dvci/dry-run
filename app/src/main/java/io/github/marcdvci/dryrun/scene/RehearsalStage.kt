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
    val context = androidx.compose.ui.platform.LocalContext.current
    val out = remember { java.io.File(context.getExternalFilesDir(null), "dump.txt").also { it.writeText("") } }
    fun f(v: Vector3) = "%.4f,%.4f,%.4f".format(java.util.Locale.US, v.x, v.y, v.z)
    DisposableEffect(Unit) {
        val planes =
            PlaneTrackingManager.subscribeAnchorUpdate { u ->
                val a = u.anchor
                val p = a.transform.position
                val q = a.transform.quaternion
                val o = root.convertPositionFrom(Vector3.ZERO, null)
                out.appendText("P|${u.event}|${a.anchorUUID}|${a.semantics}|${a.planeOrientation}|${f(p)}|${q.x},${q.y},${q.z},${q.w}|${a.boundingBoxSize.x},${a.boundingBoxSize.y}|" + a.vertices.joinToString(";") { f(it) } + "|" + a.indices.joinToString(",") + "\n")
                if (false) Log.i(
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
                val q = a.transform.quaternion
                out.appendText("M|${u.event}|${a.anchorUUID}|${a.semantics.groupingBy { it }.eachCount()}||${f(p)}|${q.x},${q.y},${q.z},${q.w}|${f(a.boundingBoxSize)}|" + a.vertices.joinToString(";") { f(it) } + "|" + a.indices.joinToString(",") + "\n")
                if (false) Log.i(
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
