// A 3D FILE BECOMES ONE OF THE ITEM'S SCANS (Bryan, Dec 12: the Pika's files, "Yes, build it now"). The original file
// is copied into the item's folder untouched (it is sent with the scan); the model AR Measure turns and measures on is
// written beside it as GLB in meters, like a phone scan. Changing the file's units rebuilds that GLB from the original
// and rescales what was already measured on it, so a saved length follows the corrected size.
package com.bpclare.armeasure.scan

import com.bpclare.armeasure.data.Scan
import com.bpclare.armeasure.data.Store
import com.bpclare.armeasure.geo.V3
import java.io.File
import java.io.IOException

object ModelStore {
    /** Adds the model in [src] (a file named [name] where it came from) to the item as a new scan. [work]: a scratch folder. */
    fun add(store: Store, itemId: String, src: File, name: String, work: File, now: Long = System.currentTimeMillis()): Scan {
        val type = MeshImport.typeOf(name) ?: throw IOException(MeshImport.UNSUPPORTED)
        store.get(itemId) ?: throw IOException("The item is gone.")
        val id = Store.newId()
        val original = "s-$id-original.$type"
        val kept = store.file(itemId, original)
        src.copyTo(kept, overwrite = true)
        try {
            val model = MeshImport.modelIn(kept, name, work)
            val survey = MeshImport.survey(model)
            val units = MeshImport.guessUnits(survey)
            val got = MeshImport.load(model, units, survey)
            val title = name.substringAfterLast('/').substringBeforeLast('.').ifBlank { "3D file" }
            val file = "s-$id.glb"
            store.file(itemId, file).outputStream().buffered().use { MeshFiles.writeGlb(got.mesh, it, title) }
            val scan = Scan(
                id, title, file, got.mesh.vertexCount, got.mesh.triangleCount, now,
                source = original, units = units.name, detailMeters = got.detailMeters,
            )
            store.update(itemId) { it.copy(scans = it.scans + scan) } ?: throw IOException("The item is gone.")
            return scan
        } catch (e: Exception) {
            kept.delete()
            throw e
        } finally {
            work.deleteRecursively()
        }
    }

    /** The scan's model, read again from its original file in [units]; measurements on it are scaled to match. */
    fun setUnits(store: Store, itemId: String, scanId: String, units: FileUnits, work: File): Scan {
        val item = store.get(itemId) ?: throw IOException("The item is gone.")
        val scan = item.scans.find { it.id == scanId } ?: throw IOException("The scan is gone.")
        val source = scan.source ?: throw IOException("This scan was made by the phone; it has no file units.")
        val was = scan.units?.let { runCatching { FileUnits.valueOf(it) }.getOrNull() } ?: FileUnits.MM
        if (was == units) return scan
        try {
            val got = MeshImport.load(MeshImport.modelIn(store.file(itemId, source), source, work), units)
            store.file(itemId, scan.file).outputStream().buffered().use { MeshFiles.writeGlb(got.mesh, it, scan.name) }
            val ratio = units.meters / was.meters
            val changed = scan.copy(
                units = units.name, detailMeters = got.detailMeters,
                vertices = got.mesh.vertexCount, triangles = got.mesh.triangleCount,
            )
            store.update(itemId) { i ->
                i.copy(
                    scans = i.scans.map { if (it.id == scanId) changed else it },
                    measurements = i.measurements.map { m ->
                        if (m.scanId != scanId) m
                        else m.copy(arMeters = m.arMeters?.times(ratio), points = m.points.map { p -> V3(p.x * ratio, p.y * ratio, p.z * ratio) })
                    },
                )
            }
            return changed
        } finally {
            work.deleteRecursively()
        }
    }

    /** The model's overall size, meters: the box around it along x, y and z, largest first. */
    fun size(mesh: Mesh): DoubleArray {
        if (mesh.vertexCount == 0) return DoubleArray(3)
        val lo = DoubleArray(3) { Double.MAX_VALUE }
        val hi = DoubleArray(3) { -Double.MAX_VALUE }
        for (i in 0 until mesh.vertexCount) for (k in 0 until 3) {
            val v = mesh.positions[3 * i + k].toDouble()
            if (v < lo[k]) lo[k] = v
            if (v > hi[k]) hi[k] = v
        }
        return DoubleArray(3) { hi[it] - lo[it] }.sortedArrayDescending()
    }
}
