// THE 3D MODEL ON SCREEN: an orbit camera (turn, zoom, move) and a GL renderer drawing the scan in its own colors with
// a light from the viewer, so the shape reads. The camera's matrices are worked out on the UI thread (OrbitCamera) and
// handed to the renderer, so taps and the drawn surface line use exactly what is on screen.
package com.bpclare.armeasure.scan

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.bpclare.armeasure.geo.V3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Where the viewer looks from: turned by yaw and pitch round a target, at a distance; all in the scan's meters. */
data class OrbitCamera(val target: V3, val yaw: Double, val pitch: Double, val distance: Double) {
    val eye: V3 get() = V3(
        target.x + distance * cos(pitch) * sin(yaw),
        target.y + distance * sin(pitch),
        target.z + distance * cos(pitch) * cos(yaw),
    )

    fun view(): FloatArray = FloatArray(16).also {
        val e = eye
        Matrix.setLookAtM(it, 0, e.x.toFloat(), e.y.toFloat(), e.z.toFloat(), target.x.toFloat(), target.y.toFloat(), target.z.toFloat(), 0f, 1f, 0f)
    }

    fun projection(w: Int, h: Int): FloatArray = FloatArray(16).also {
        Matrix.perspectiveM(it, 0, 45f, w.toFloat() / max(1, h), (distance * 0.02).toFloat(), (distance * 20).toFloat())
    }

    fun turned(dx: Float, dy: Float) = copy(yaw = yaw - dx * 0.008, pitch = (pitch + dy * 0.008).coerceIn(-1.45, 1.45))

    fun zoomed(factor: Float) = copy(distance = (distance / factor).coerceIn(0.05, 20.0))

    /** Moved sideways and up with the fingers (pixels on a screen h pixels tall). */
    fun moved(dx: Float, dy: Float, h: Int): OrbitCamera {
        val k = distance * 0.83 / max(1, h) // 45 degree view: the screen height covers about 0.83 x distance
        val right = V3(cos(yaw), 0.0, -sin(yaw))
        val up = V3(-sin(pitch) * sin(yaw), cos(pitch), -sin(pitch) * cos(yaw))
        return copy(target = target - right * (dx * k) + up * (dy * k))
    }

    /** The ray from the eye through a point on the screen (pixels), for a tap. */
    fun ray(x: Float, y: Float, w: Int, h: Int): Pair<V3, V3> {
        val vp = FloatArray(16)
        Matrix.multiplyMM(vp, 0, projection(w, h), 0, view(), 0)
        val inv = FloatArray(16)
        Matrix.invertM(inv, 0, vp, 0)
        fun unproject(z: Float): V3 {
            val nx = 2f * x / w - 1f
            val ny = 1f - 2f * y / h
            val out = FloatArray(4)
            Matrix.multiplyMV(out, 0, inv, 0, floatArrayOf(nx, ny, z, 1f), 0)
            return V3((out[0] / out[3]).toDouble(), (out[1] / out[3]).toDouble(), (out[2] / out[3]).toDouble())
        }
        val near = unproject(-1f)
        val far = unproject(1f)
        val d = far - near
        return near to d * (1.0 / d.length())
    }

    companion object {
        /** A camera framing the whole mesh, looking at it from the side the scan was taken from. */
        fun framing(mesh: Mesh): OrbitCamera {
            if (mesh.vertexCount == 0) return OrbitCamera(V3(0.0, 0.0, 0.0), 0.0, 0.3, 1.0)
            val p = mesh.positions
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            for (i in 0 until mesh.vertexCount) {
                minX = minOf(minX, p[3 * i]); maxX = maxOf(maxX, p[3 * i])
                minY = minOf(minY, p[3 * i + 1]); maxY = maxOf(maxY, p[3 * i + 1])
                minZ = minOf(minZ, p[3 * i + 2]); maxZ = maxOf(maxZ, p[3 * i + 2])
            }
            val c = V3((minX + maxX) / 2.0, (minY + maxY) / 2.0, (minZ + maxZ) / 2.0)
            val r = sqrt(((maxX - minX) * (maxX - minX) + (maxY - minY) * (maxY - minY) + (maxZ - minZ) * (maxZ - minZ)).toDouble()) / 2
            return OrbitCamera(c, 0.0, 0.25, max(0.2, r * 2.6))
        }
    }
}

/** Draws the mesh with its vertex colors under a light from the viewer. Set [mesh], [view], [proj] from the UI thread. */
class MeshRenderer(private val background: Int) : GLSurfaceView.Renderer {
    @Volatile var mesh: Mesh? = null
        set(v) { field = v; uploaded = false }
    @Volatile var view: FloatArray = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    @Volatile var proj: FloatArray = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    @Volatile private var uploaded = false
    private var program = 0
    private val vbo = IntArray(4)
    private var count = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = link(VS, FS)
        GLES30.glGenBuffers(4, vbo, 0)
        uploaded = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = GLES30.glViewport(0, 0, width, height)

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClearColor(((background shr 16) and 0xFF) / 255f, ((background shr 8) and 0xFF) / 255f, (background and 0xFF) / 255f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val m = mesh ?: return
        if (!uploaded) upload(m)
        if (count == 0) return
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glUseProgram(program)
        val mvp = FloatArray(16)
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uMvp"), 1, false, mvp, 0)
        // The light comes from the viewer: the view matrix's third row is the camera's backward direction.
        val v = view
        GLES30.glUniform3f(GLES30.glGetUniformLocation(program, "uLight"), v[2], v[6], v[10])
        bind(0, "aPos", 3, GLES30.GL_FLOAT, false)
        bind(1, "aNormal", 3, GLES30.GL_FLOAT, false)
        bind(2, "aColor", 3, GLES30.GL_UNSIGNED_BYTE, true)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, vbo[3])
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_INT, 0)
    }

    private fun bind(i: Int, name: String, size: Int, type: Int, norm: Boolean) {
        val at = GLES30.glGetAttribLocation(program, name)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[i])
        GLES30.glEnableVertexAttribArray(at)
        GLES30.glVertexAttribPointer(at, size, type, norm, 0, 0)
    }

    private fun upload(m: Mesh) {
        fun buffer(bytes: Int) = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val pos = buffer(m.positions.size * 4).apply { asFloatBuffer().put(m.positions) }
        val nrm = MeshFiles.normals(m).let { n -> buffer(n.size * 4).apply { asFloatBuffer().put(n) } }
        val col = buffer(m.colors.size).apply { put(m.colors); position(0) }
        val idx = buffer(m.triangles.size * 4).apply { asIntBuffer().put(m.triangles) }
        fun send(target: Int, id: Int, b: ByteBuffer, bytes: Int) {
            GLES30.glBindBuffer(target, id)
            GLES30.glBufferData(target, bytes, b, GLES30.GL_STATIC_DRAW)
        }
        send(GLES30.GL_ARRAY_BUFFER, vbo[0], pos, m.positions.size * 4)
        send(GLES30.GL_ARRAY_BUFFER, vbo[1], nrm, m.positions.size * 4)
        send(GLES30.GL_ARRAY_BUFFER, vbo[2], col, m.colors.size)
        send(GLES30.GL_ELEMENT_ARRAY_BUFFER, vbo[3], idx, m.triangles.size * 4)
        count = m.triangles.size
        uploaded = true
    }

    private companion object {
        const val VS = """
            uniform mat4 uMvp;
            uniform vec3 uLight;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            varying vec3 vColor;
            void main() {
                float lit = 0.4 + 0.6 * abs(dot(normalize(aNormal), normalize(uLight)));
                vColor = aColor * lit;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """
        const val FS = """
            precision mediump float;
            varying vec3 vColor;
            void main() { gl_FragColor = vec4(vColor, 1.0); }
        """

        fun link(vs: String, fs: String): Int {
            fun shader(type: Int, src: String) = GLES30.glCreateShader(type).also { GLES30.glShaderSource(it, src.trimIndent()); GLES30.glCompileShader(it) }
            return GLES30.glCreateProgram().also {
                GLES30.glAttachShader(it, shader(GLES30.GL_VERTEX_SHADER, vs))
                GLES30.glAttachShader(it, shader(GLES30.GL_FRAGMENT_SHADER, fs))
                GLES30.glLinkProgram(it)
            }
        }
    }
}
