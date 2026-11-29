// LIVE 3D SCAN, the fusion (Bryan, Nov 29: "Live depth scan in AR Measure"): every frame ARCore gives a depth image
// and the camera's pose; Tsdf folds them into one volume of small cubes (voxels) that each remember how far they are
// from the nearest surface seen, and SurfaceNets turns that volume into the colored mesh. Pure Kotlin, no Android.
//
// How it works (a truncated signed distance field, as in KinectFusion and InfiniTAM):
// - The volume is sparse: 8x8x8-voxel blocks, made only where a surface was seen, kept in a hash map keyed by packed
//   block coordinates. Each block holds primitive arrays (distance, weight, color, color weight) per voxel.
// - Per frame, each valid depth pixel is back-projected; the ray through it is walked over the band
//   [d - truncation, d + truncation] in one-voxel steps to make the blocks it crosses, and its 1 cm coverage cell is
//   marked. Then every voxel of every block in view is projected into the depth image and updated with the projective
//   distance: the surface's depth along the view axis (bilinear between the 4 nearest pixels) minus the voxel's
//   depth along the view axis, positive in front of the surface (toward the camera), clamped to the truncation.
//   Voxels far in front of the surface get +1 each time they are seen, which carves away surfaces that have moved.
// - Distances are stored NORMALIZED: sdf / truncation, in [-1, 1]. Unseen voxels hold +1 with weight 0.
// - Each observation has weight 1; the value is a running average and the weight stops growing at maxWeight, so a
//   long-held surface can still be carved in about maxWeight frames.
package com.bpclare.armeasure.scan

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One depth frame. depthMm: row-major width*height, millimeters, 0 = no reading. confidence: same size, 0..255 (null = all trusted).
 *  fx, fy, cx, cy: pinhole intrinsics in THIS image's pixels. */
class DepthFrame(val width: Int, val height: Int, val depthMm: ShortArray, val confidence: ByteArray?, val fx: Float, val fy: Float, val cx: Float, val cy: Float) {
    init {
        require(width > 0 && height > 0 && depthMm.size >= width * height)
        require(confidence == null || confidence.size >= width * height)
    }
}

/** Thread safety: integrate, coverage and extract lock the Tsdf, so they may be called from different threads. */
class Tsdf(val voxel: Float = 0.005f, val truncation: Float = 0.02f, val minDepth: Float = 0.15f, val maxDepth: Float = 2.5f, val minConfidence: Int = 128, val maxWeight: Float = 64f) {
    init {
        require(voxel > 0f && truncation >= voxel && maxDepth > minDepth && minDepth > 0f && maxWeight >= 1f)
    }

    internal val blocks = ArrayList<VoxelBlock>()
    private val blockIndex = LongIntMap()
    private val covered = LongIntMap()
    private var frameNo = 0
    private var depthBuf = FloatArray(0)
    private var colorBuf = IntArray(0)

    /** How many 1 cm cells are covered (cheap). */
    val coveredCells: Int
        @Synchronized get() = covered.size

    /** Fuses one frame. cameraToWorld: column-major 4x4 (ARCore Camera.getPose().toMatrix), OpenGL camera: +X right, +Y up,
     *  looking down -Z, with "right" and "up" relative to the depth image's readout (u right, v down).
     *  color(u, v): packed 0xRRGGBB for a depth-image pixel (u, v), or null for no color (store gray 0x808080). */
    @Synchronized
    fun integrate(frame: DepthFrame, cameraToWorld: FloatArray, color: ((Int, Int) -> Int)? = null) {
        require(cameraToWorld.size >= 16)
        val w = frame.width
        val h = frame.height
        val n = w * h
        if (depthBuf.size < n) {
            depthBuf = FloatArray(n)
            colorBuf = IntArray(n)
        }
        frameNo++
        val m = cameraToWorld
        val r00 = m[0]; val r10 = m[1]; val r20 = m[2]
        val r01 = m[4]; val r11 = m[5]; val r21 = m[6]
        val r02 = m[8]; val r12 = m[9]; val r22 = m[10]
        val tx = m[12]; val ty = m[13]; val tz = m[14]
        val invFx = 1f / frame.fx
        val invFy = 1f / frame.fy
        val blockSize = voxel * BLOCK
        val invBlock = 1f / blockSize
        val conf = frame.confidence
        val depth = frame.depthMm
        val dBuf = depthBuf
        val cBuf = colorBuf
        var lastKey = -1L

        // 1. Valid pixels: depth in meters (0 = skip), color, coverage, and the blocks along each ray's band.
        for (v in 0 until h) {
            val yn = -(v + 0.5f - frame.cy) * invFy
            for (u in 0 until w) {
                val idx = v * w + u
                dBuf[idx] = 0f
                val raw = depth[idx].toInt() and 0xFFFF
                if (raw == 0) continue
                if (conf != null && (conf[idx].toInt() and 0xFF) < minConfidence) continue
                val d = raw * 0.001f
                if (d < minDepth || d > maxDepth) continue
                dBuf[idx] = d
                cBuf[idx] = if (color == null) GRAY else color(u, v)
                val xn = (u + 0.5f - frame.cx) * invFx
                // The world step per meter of view depth: R * (xn, yn, -1).
                val dx = r00 * xn + r01 * yn - r02
                val dy = r10 * xn + r11 * yn - r12
                val dz = r20 * xn + r21 * yn - r22
                covered.add(packKey(ifloor((tx + dx * d) * 100f), ifloor((ty + dy * d) * 100f), ifloor((tz + dz * d) * 100f)))
                val step = voxel / sqrt(dx * dx + dy * dy + dz * dz)
                var s = d - truncation
                val end = d + truncation + step * 0.5f
                while (s <= end) {
                    val bx = ifloor((tx + dx * s) * invBlock)
                    val by = ifloor((ty + dy * s) * invBlock)
                    val bz = ifloor((tz + dz * s) * invBlock)
                    val key = packKey(bx, by, bz)
                    if (key != lastKey) {
                        lastKey = key
                        var bi = blockIndex.get(key)
                        if (bi < 0) {
                            bi = blocks.size
                            blocks.add(VoxelBlock(bx, by, bz))
                            blockIndex.put(key, bi)
                        }
                        blocks[bi].stamp = frameNo
                    }
                    s += step
                }
            }
        }

        // 2. Every block in view: the ones just touched, and older ones inside the view (for carving).
        val halfDiag = blockSize * 0.8660254f
        val fMax = max(frame.fx, frame.fy)
        for (b in blocks) {
            if (b.stamp != frameNo) {
                val qx = (b.bx * BLOCK + 4) * voxel - tx
                val qy = (b.by * BLOCK + 4) * voxel - ty
                val qz = (b.bz * BLOCK + 4) * voxel - tz
                val z = -(r02 * qx + r12 * qy + r22 * qz)
                if (z + halfDiag < minDepth || z - halfDiag > maxDepth + truncation) continue
                if (z - halfDiag > 0.01f) {
                    val pu = frame.fx * (r00 * qx + r10 * qy + r20 * qz) / z + frame.cx
                    val pv = frame.cy - frame.fy * (r01 * qx + r11 * qy + r21 * qz) / z
                    val margin = fMax * halfDiag / (z - halfDiag) + 1f
                    if (pu < -margin || pu > w + margin || pv < -margin || pv > h + margin) continue
                    // Wholly hidden behind the surface at its center pixel: nothing to update.
                    if (pu >= 0f && pu < w && pv >= 0f && pv < h) {
                        val dc = dBuf[pv.toInt() * w + pu.toInt()]
                        if (dc > 0f && z - halfDiag > dc + truncation * 2f) continue
                    }
                }
            }
            integrateBlock(b, frame, m)
        }
    }

    private fun integrateBlock(b: VoxelBlock, frame: DepthFrame, m: FloatArray) {
        val w = frame.width
        val h = frame.height
        val fx = frame.fx; val fy = frame.fy; val cx = frame.cx; val cy = frame.cy
        val dBuf = depthBuf
        val cBuf = colorBuf
        val trunc = truncation
        val invTrunc = 1f / trunc
        val maxW = maxWeight
        val sdf = b.sdf; val wt = b.weight; val rgb = b.rgb; val cw = b.colorWeight
        // Camera coordinates of voxel (0,0,0)'s center, and their change per voxel step along world x, y, z.
        val qx = (b.bx * BLOCK + 0.5f) * voxel - m[12]
        val qy = (b.by * BLOCK + 0.5f) * voxel - m[13]
        val qz = (b.bz * BLOCK + 0.5f) * voxel - m[14]
        val c0x = m[0] * qx + m[1] * qy + m[2] * qz
        val c0y = m[4] * qx + m[5] * qy + m[6] * qz
        val c0z = m[8] * qx + m[9] * qy + m[10] * qz
        val exx = voxel * m[0]; val exy = voxel * m[4]; val exz = voxel * m[8]
        val eyx = voxel * m[1]; val eyy = voxel * m[5]; val eyz = voxel * m[9]
        val ezx = voxel * m[2]; val ezy = voxel * m[6]; val ezz = voxel * m[10]
        val uMax = w - 1f
        val vMax = h - 1f
        var vi = 0
        for (lz in 0 until BLOCK) {
            for (ly in 0 until BLOCK) {
                var px = c0x + ly * eyx + lz * ezx
                var py = c0y + ly * eyy + lz * ezy
                var pz = c0z + ly * eyz + lz * ezz
                for (lx in 0 until BLOCK) {
                    val z = -pz
                    if (z > 0.01f) {
                        val invZ = 1f / z
                        // Continuous image coordinates relative to pixel centers.
                        val fu = fx * px * invZ + cx - 0.5f
                        val fv = cy - fy * py * invZ - 0.5f
                        if (fu >= 0f && fv >= 0f && fu < uMax && fv < vMax) {
                            val iu = fu.toInt()
                            val iv = fv.toInt()
                            val i00 = iv * w + iu
                            val d00 = dBuf[i00]; val d10 = dBuf[i00 + 1]; val d01 = dBuf[i00 + w]; val d11 = dBuf[i00 + w + 1]
                            if (d00 > 0f && d10 > 0f && d01 > 0f && d11 > 0f) {
                                val lo = min(min(d00, d10), min(d01, d11))
                                val hi = max(max(d00, d10), max(d01, d11))
                                if (hi - lo <= trunc) {
                                    val au = fu - iu
                                    val av = fv - iv
                                    val d = (d00 * (1f - au) + d10 * au) * (1f - av) + (d01 * (1f - au) + d11 * au) * av
                                    val dist = d - z
                                    if (dist >= -trunc) {
                                        val t = if (dist >= trunc) 1f else dist * invTrunc
                                        val ow = wt[vi]
                                        sdf[vi] = (sdf[vi] * ow + t) / (ow + 1f)
                                        wt[vi] = min(ow + 1f, maxW)
                                        if (dist < trunc) {
                                            val ci = i00 + (if (au >= 0.5f) 1 else 0) + (if (av >= 0.5f) w else 0)
                                            val c = cBuf[ci]
                                            val ocw = cw[vi]
                                            val k = 1f / (ocw + 1f)
                                            val r3 = vi * 3
                                            rgb[r3] = (rgb[r3] * ocw + ((c shr 16) and 0xFF)) * k
                                            rgb[r3 + 1] = (rgb[r3 + 1] * ocw + ((c shr 8) and 0xFF)) * k
                                            rgb[r3 + 2] = (rgb[r3 + 2] * ocw + (c and 0xFF)) * k
                                            cw[vi] = min(ocw + 1f, maxW)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    px += exx; py += exy; pz += exz
                    vi++
                }
            }
        }
    }

    /** Surface points seen so far, for the live "already scanned" overlay: x,y,z triples, one per occupied 1 cm cell, at most `max` points. */
    @Synchronized
    fun coverage(max: Int = 60_000): FloatArray {
        val n = covered.size
        if (n == 0 || max <= 0) return FloatArray(0)
        val stride = (n + max - 1) / max
        val out = FloatArray(3 * min(n, (n + stride - 1) / stride))
        var seen = 0
        var o = 0
        covered.forEachKey { key ->
            if (seen++ % stride == 0 && o < out.size) {
                out[o++] = (unpackX(key) + 0.5f) * 0.01f
                out[o++] = (unpackY(key) + 0.5f) * 0.01f
                out[o++] = (unpackZ(key) + 0.5f) * 0.01f
            }
        }
        return if (o == out.size) out else out.copyOf(o)
    }

    /** The surface as a mesh (SurfaceNets.extract(this, minWeight)). */
    fun extract(minWeight: Float = 2f): Mesh = SurfaceNets.extract(this, minWeight)

    internal fun block(bx: Int, by: Int, bz: Int): VoxelBlock? {
        val i = blockIndex.get(packKey(bx, by, bz))
        return if (i < 0) null else blocks[i]
    }

    internal companion object {
        const val BLOCK = 8
        const val BLOCK_VOXELS = BLOCK * BLOCK * BLOCK
        const val GRAY = 0x808080
    }
}

/** 8x8x8 voxels; voxel (lx, ly, lz) is at index lx + 8 * (ly + 8 * lz), its center at ((bx * 8 + lx + 0.5) * voxel, ...). */
internal class VoxelBlock(val bx: Int, val by: Int, val bz: Int) {
    /** Normalized truncated distance, sdf / truncation in [-1, 1], positive toward the camera. */
    val sdf = FloatArray(Tsdf.BLOCK_VOXELS) { 1f }
    val weight = FloatArray(Tsdf.BLOCK_VOXELS)
    /** Running-average r, g, b, 0..255. */
    val rgb = FloatArray(3 * Tsdf.BLOCK_VOXELS) { 128f }
    val colorWeight = FloatArray(Tsdf.BLOCK_VOXELS)
    var stamp = 0
}

private const val KEY_OFF = 1 shl 20
private const val KEY_MASK = (1L shl 21) - 1

/** Three signed ints (each within +-2^20) in one Long; never equals -1, the empty slot. */
internal fun packKey(x: Int, y: Int, z: Int): Long =
    (((x + KEY_OFF).toLong() and KEY_MASK) shl 42) or (((y + KEY_OFF).toLong() and KEY_MASK) shl 21) or ((z + KEY_OFF).toLong() and KEY_MASK)

internal fun unpackX(k: Long) = ((k ushr 42) and KEY_MASK).toInt() - KEY_OFF
internal fun unpackY(k: Long) = ((k ushr 21) and KEY_MASK).toInt() - KEY_OFF
internal fun unpackZ(k: Long) = (k and KEY_MASK).toInt() - KEY_OFF

internal fun ifloor(x: Float): Int {
    val i = x.toInt()
    return if (x < i) i - 1 else i
}

/** Open-addressing Long -> Int map (no boxing). get returns -1 when absent. */
internal class LongIntMap(initialCapacity: Int = 1024) {
    private var keys = LongArray(initialCapacity) { EMPTY }
    private var vals = IntArray(initialCapacity)
    var size = 0
        private set

    private fun slot(k: Long, mask: Int): Int {
        var h = k * -0x61c8864680b583ebL
        h = h xor (h ushr 29)
        return h.toInt() and mask
    }

    fun get(k: Long): Int {
        val mask = keys.size - 1
        var i = slot(k, mask)
        while (true) {
            val e = keys[i]
            if (e == k) return vals[i]
            if (e == EMPTY) return -1
            i = (i + 1) and mask
        }
    }

    fun put(k: Long, v: Int) {
        if ((size + 1) * 2 > keys.size) grow()
        val mask = keys.size - 1
        var i = slot(k, mask)
        while (true) {
            val e = keys[i]
            if (e == k) { vals[i] = v; return }
            if (e == EMPTY) { keys[i] = k; vals[i] = v; size++; return }
            i = (i + 1) and mask
        }
    }

    /** Adds k (value 0) if absent. */
    fun add(k: Long) {
        if (get(k) < 0) put(k, 0)
    }

    inline fun forEachKey(f: (Long) -> Unit) {
        val ks = keysArray()
        for (k in ks) if (k != EMPTY) f(k)
    }

    @PublishedApi internal fun keysArray() = keys

    private fun grow() {
        val oldK = keys
        val oldV = vals
        keys = LongArray(oldK.size * 2) { EMPTY }
        vals = IntArray(oldK.size * 2)
        size = 0
        for (i in oldK.indices) if (oldK[i] != EMPTY) put(oldK[i], oldV[i])
    }

    companion object {
        const val EMPTY = -1L
    }
}
