// A SCANNED 3D MODEL (Bryan, Nov 29: "Live depth scan in AR Measure", "Several scans per item", "Keep colors"): a
// triangle mesh in meters, in ARCore's world space (+Y up), with one color per vertex. Built by Tsdf + SurfaceNets
// from the phone's depth, saved as GLB (MeshFiles), measured on by SurfacePath, tapped on by Picking.
package com.bpclare.armeasure.scan

import com.bpclare.armeasure.geo.V3

class Mesh(
    /** x, y, z per vertex, meters. */
    val positions: FloatArray,
    /** r, g, b per vertex, 0..255 stored as signed bytes (read with `toInt() and 0xFF`). */
    val colors: ByteArray,
    /** Three vertex indices per triangle, counter-clockwise seen from outside (the side the camera saw). */
    val triangles: IntArray,
) {
    init {
        require(positions.size % 3 == 0 && colors.size == positions.size && triangles.size % 3 == 0)
    }

    val vertexCount get() = positions.size / 3
    val triangleCount get() = triangles.size / 3

    fun vertex(i: Int) = V3(positions[3 * i].toDouble(), positions[3 * i + 1].toDouble(), positions[3 * i + 2].toDouble())

    /** The color of a vertex packed as 0xRRGGBB. */
    fun color(i: Int) = ((colors[3 * i].toInt() and 0xFF) shl 16) or ((colors[3 * i + 1].toInt() and 0xFF) shl 8) or (colors[3 * i + 2].toInt() and 0xFF)

    companion object {
        val EMPTY = Mesh(FloatArray(0), ByteArray(0), IntArray(0))
    }
}
