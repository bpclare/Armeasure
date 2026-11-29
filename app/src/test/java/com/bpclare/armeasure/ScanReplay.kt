// REPLAYING A SCAN FROM THE PHONE (for tuning; runs only when asked):
//   ./gradlew testDebugUnitTest --tests '*ScanReplay*' -Preplay=/path/scan-log.zip [-PreplayVoxel=0.006 ...]
// Reads the log ZIP's recording, fuses it with the given settings, and writes the model (GLB) and the numbers into
// app/build/replay/, so settings can be compared on Bryan's real depth before anything changes on his phone.
package com.bpclare.armeasure

import com.bpclare.armeasure.scan.MeshFiles
import com.bpclare.armeasure.scan.ScanRecording
import com.bpclare.armeasure.scan.ScanVolume
import com.bpclare.armeasure.scan.Tsdf
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class ScanReplay {
    @Test fun replay() {
        val path = System.getProperty("replay")
        assumeTrue("replay only with -Preplay=<scan log zip>", !path.isNullOrBlank())
        val out = File(System.getProperty("replayOut") ?: "build/replay").apply { mkdirs() }
        fun prop(k: String, d: Float) = System.getProperty(k)?.toFloatOrNull() ?: d
        // One level when -PreplayVoxel is given (the old way); else the app's two levels, each adjustable.
        val single = System.getProperty("replayVoxel")?.let {
            Tsdf(
                voxel = prop("replayVoxel", 0.005f), truncation = prop("replayTruncation", 0.02f),
                minDepth = prop("replayMinDepth", 0.15f), maxDepth = prop("replayMaxDepth", 2.5f),
                minConfidence = prop("replayMinConfidence", 128f).toInt(),
            )
        }
        val volume = ScanVolume(
            coarse = Tsdf(voxel = prop("replayCoarse", 0.015f), truncation = prop("replayCoarse", 0.015f) * 3, maxDepth = prop("replayMaxDepth", 2.0f), minConfidence = prop("replayMinConfidence", 96f).toInt()),
            fine = Tsdf(voxel = prop("replayFine", 0.005f), truncation = prop("replayFine", 0.005f) * 4, maxDepth = prop("replayFineMaxDepth", 0.65f), minConfidence = prop("replayFineMinConfidence", 160f).toInt()),
        )
        val frames = ZipFile(path).use { z -> z.getInputStream(z.getEntry(ScanRecording.FILE)).use { ScanRecording.read(it) } }
        val t0 = System.currentTimeMillis()
        for (f in frames) {
            val color = f.rgb?.let { a -> { u: Int, v: Int -> a[v * f.frame.width + u] } }
            if (single != null) single.integrate(f.frame, f.pose, color) else volume.integrate(f.frame, f.pose, color)
        }
        val fuseMs = System.currentTimeMillis() - t0
        val mesh = single?.extract(prop("replayMinWeight", 2f)) ?: volume.extract()
        val tsdf = single ?: volume.coarse
        val tag = System.getProperty("replayTag") ?: "replay"
        File(out, "$tag.glb").outputStream().buffered().use { MeshFiles.writeGlb(mesh, it, tag) }
        val report = "frames ${frames.size}, fuse $fuseMs ms, points ${mesh.vertexCount}, triangles ${mesh.triangleCount}, covered ${tsdf.coveredCells}"
        File(out, "$tag.txt").writeText(report + "\n")
        println("REPLAY $tag: $report")
    }
}
