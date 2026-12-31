package it.roomlego

import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val STRIDE = 3 * Float.SIZE_BYTES + 4

internal class Mesh3D(
    val layer: Layer3D, val outward: Point?, val vertices: ByteBuffer,
    val spans: Map<Int, IntRange>
)

// Un solo buffer per tipo di superficie e orientamento, con intervalli per isolare una stanza.
private fun Scene3D.meshes(): List<Mesh3D> = groups.groupBy { it.layer to it.outward }.map { (key, frames) ->
    val vertices = ByteBuffer.allocateDirect(frames.sumOf { it.blocks.size } * 30 * STRIDE)
        .order(ByteOrder.nativeOrder())
    val spans = mutableMapOf<Int, IntRange>()
    for (frame in frames) {
        val first = vertices.position() / STRIDE
        for (block in frame.blocks) writeBlock(vertices, block)
        spans[frame.room] = first until vertices.position() / STRIDE
    }
    vertices.flip()
    Mesh3D(key.first, key.second, vertices, spans)
}

private fun Scene3D.writeBlock(vertices: ByteBuffer, block: Volume3D) {
    val x0 = (block.base.left - center.x).toFloat()
    val x1 = (block.base.right - center.x).toFloat()
    val y0 = (block.base.top - center.y).toFloat()
    val y1 = (block.base.bottom - center.y).toFloat()
    val z0 = (block.bottom - middle).toFloat()
    val z1 = (block.top - middle).toFloat()
    val red = block.color shr 16 and 255
    val green = block.color shr 8 and 255
    val blue = block.color and 255

    fun vertex(x: Float, y: Float, z: Float, light: Float) {
        vertices.putFloat(x).putFloat(y).putFloat(z)
        vertices.put((red * light).toInt().toByte())
        vertices.put((green * light).toInt().toByte())
        vertices.put((blue * light).toInt().toByte())
        vertices.put(0)
    }

    // Luce diffusa dall'alto a sinistra e ombra di contatto alla base dei volumi.
    fun side(ax: Float, ay: Float, bx: Float, by: Float, light: Float) {
        val lower = light * if (block.bottom == 0.0) 0.76f else 0.93f
        vertex(ax, ay, z0, lower)
        vertex(bx, by, z0, lower)
        vertex(bx, by, z1, light)
        vertex(ax, ay, z0, lower)
        vertex(bx, by, z1, light)
        vertex(ax, ay, z1, light)
    }

    side(x0, y0, x1, y0, 0.91f)
    side(x1, y0, x1, y1, 0.76f)
    side(x1, y1, x0, y1, 0.85f)
    side(x0, y1, x0, y0, 0.95f)
    // La camera è sempre sopra la scena. Le facce inferiori non sono visibili.
    vertex(x0, y0, z1, 1f)
    vertex(x1, y0, z1, 1f)
    vertex(x1, y1, z1, 1f)
    vertex(x0, y0, z1, 1f)
    vertex(x1, y1, z1, 1f)
    vertex(x0, y1, z1, 1f)
}

internal class PreparedScene(val scene: Scene3D) {
    val meshes = scene.meshes()
}

internal class Renderer3D(private val failed: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile var view = View3D()
    @Volatile var background = 0xE9EDF5
    @Volatile var frame: PreparedScene? = null
    private var active: PreparedScene? = null
    private var buffers = IntArray(0)
    private var matrix = -1
    private var aspect = 1f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LESS)
        val program = glCreateProgram()
        val vertex = shader(GL_VERTEX_SHADER, """
            uniform mat4 projection;
            attribute vec3 position;
            attribute vec3 color;
            varying lowp vec3 shade;
            void main() {
                shade = color;
                gl_Position = projection * vec4(position, 1.0);
            }
        """.trimIndent())
        val fragment = shader(GL_FRAGMENT_SHADER, """
            varying lowp vec3 shade;
            void main() {
                gl_FragColor = vec4(shade, 1.0);
            }
        """.trimIndent())
        glAttachShader(program, vertex)
        glAttachShader(program, fragment)
        glBindAttribLocation(program, 0, "position")
        glBindAttribLocation(program, 1, "color")
        glLinkProgram(program)
        glDeleteShader(vertex)
        glDeleteShader(fragment)
        glUseProgram(program)
        matrix = glGetUniformLocation(program, "projection")
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        active = null
        buffers = IntArray(0)
        checkGl()
    }

    private fun upload(next: PreparedScene) {
        if (buffers.isNotEmpty()) glDeleteBuffers(buffers.size, buffers, 0)
        val meshes = next.meshes
        buffers = IntArray(meshes.size)
        glGenBuffers(buffers.size, buffers, 0)
        for ((i, mesh) in meshes.withIndex()) {
            glBindBuffer(GL_ARRAY_BUFFER, buffers[i])
            glBufferData(GL_ARRAY_BUFFER, mesh.vertices.remaining(), mesh.vertices, GL_STATIC_DRAW)
        }
        active = next
        checkGl()
    }

    private fun checkGl() {
        if (matrix < 0 || glGetError() != GL_NO_ERROR) {
            matrix = -1
            failed()
        }
    }

    private fun shader(type: Int, source: String): Int {
        val id = glCreateShader(type)
        glShaderSource(id, source)
        glCompileShader(id)
        return id
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        glViewport(0, 0, width, height)
        aspect = width.coerceAtLeast(1).toFloat() / height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        val bg = background
        glClearColor((bg shr 16 and 255) / 255f, (bg shr 8 and 255) / 255f, (bg and 255) / 255f, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if (matrix < 0) return
        val next = frame ?: return
        if (active !== next) upload(next)
        if (matrix < 0) return
        val scene = next.scene
        val meshes = next.meshes
        val current = view
        glUniformMatrix4fv(matrix, 1, false, scene.projection(current, aspect), 0)
        for ((i, mesh) in meshes.withIndex()) {
            if (!current.shows(mesh.layer, mesh.outward)) continue
            val span = if (current.room == null) null else mesh.spans[current.room] ?: continue
            glBindBuffer(GL_ARRAY_BUFFER, buffers[i])
            glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0)
            glVertexAttribPointer(1, 3, GL_UNSIGNED_BYTE, true, STRIDE, 3 * Float.SIZE_BYTES)
            glDrawArrays(GL_TRIANGLES, span?.first ?: 0, span?.count() ?: mesh.vertices.limit() / STRIDE)
        }
    }
}
