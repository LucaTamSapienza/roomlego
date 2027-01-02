package it.roomlego

import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val STRIDE = 3 * Float.SIZE_BYTES + 4
private const val VERTICES_PER_BLOCK = 30

internal class Mesh3D(
    val layer: Layer3D, val outward: Point?, val vertices: ByteBuffer,
    val spans: Map<Int, IntRange>, private val targets: List<PlanElement?>
) {
    val vertexCount = vertices.limit() / STRIDE

    fun writeSelection(mask: ByteBuffer, selection: Set<PlanElement>) {
        for (target in targets) {
            val selected: Byte = if (target != null && target in selection) 255.toByte() else 0
            repeat(VERTICES_PER_BLOCK) { mask.put(selected) }
        }
    }
}

// Un solo buffer per tipo di superficie e orientamento, con intervalli per isolare una stanza.
private fun Scene3D.meshes(): List<Mesh3D> = groups.groupBy { it.layer to it.outward }.map { (key, frames) ->
    val blocks = frames.sumOf { it.blocks.size }
    val vertices = ByteBuffer.allocateDirect(blocks * VERTICES_PER_BLOCK * STRIDE)
        .order(ByteOrder.nativeOrder())
    val targets = ArrayList<PlanElement?>(blocks)
    val spans = mutableMapOf<Int, IntRange>()
    for (frame in frames) {
        val first = vertices.position() / STRIDE
        for (block in frame.blocks) {
            writeBlock(vertices, block)
            targets.add(block.target)
        }
        spans[frame.room] = first until vertices.position() / STRIDE
    }
    vertices.flip()
    Mesh3D(key.first, key.second, vertices, spans, targets)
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
        vertices.put((light * 255).toInt().toByte())
    }

    // Luce diffusa dall'alto a sinistra e ombra di contatto alla base dei volumi.
    fun side(ax: Float, ay: Float, bx: Float, by: Float, light: Float) {
        val lower = light * if (block.bottom == 0.0) 0.83f else 0.94f
        vertex(ax, ay, z0, lower)
        vertex(bx, by, z0, lower)
        vertex(bx, by, z1, light)
        vertex(ax, ay, z0, lower)
        vertex(bx, by, z1, light)
        vertex(ax, ay, z1, light)
    }

    side(x0, y0, x1, y0, 0.94f)
    side(x1, y0, x1, y1, 0.81f)
    side(x1, y1, x0, y1, 0.90f)
    side(x0, y1, x0, y0, 0.97f)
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
    val vertexCount = meshes.sumOf { it.vertexCount }
}

internal class Renderer3D(private val failed: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile var view = View3D()
    @Volatile var background = 0xE9EDF5
    @Volatile var gridStep = 0f
    private var grid: FloatBuffer? = null
    private var gridSpacing = 0f
    private var viewportWidth = 0
    private var viewportHeight = 0
    private var pointSize = -1
    private val identity = FloatArray(16).apply { android.opengl.Matrix.setIdentityM(this, 0) }
    @Volatile var frame: PreparedScene? = null
    @Volatile var selection: Set<PlanElement> = emptySet()
    private var active: PreparedScene? = null
    private var buffers = IntArray(0)
    private val selectionBuffer = IntArray(1)
    private var mask: ByteBuffer? = null
    private var uploadedSelection: Set<PlanElement>? = null
    private var matrix = -1
    private var aspect = 1f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LESS)
        val program = glCreateProgram()
        val vertex = shader(GL_VERTEX_SHADER, """
            uniform mat4 projection;
            uniform float pointSize;
            attribute vec3 position;
            attribute vec4 color;
            attribute float selected;
            varying lowp vec3 shade;
            void main() {
                // Cobalto #2049D9, con ombre leggibili anche sul fondo scuro.
                vec3 cobalt = vec3(32.0, 73.0, 217.0) / 255.0;
                vec3 highlight = mix(cobalt, vec3(0.38, 0.52, 1.0), color.a);
                shade = mix(color.rgb, highlight, selected);
                gl_PointSize = pointSize;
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
        glBindAttribLocation(program, 2, "selected")
        glLinkProgram(program)
        glDeleteShader(vertex)
        glDeleteShader(fragment)
        glUseProgram(program)
        matrix = glGetUniformLocation(program, "projection")
        pointSize = glGetUniformLocation(program, "pointSize")
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        glGenBuffers(1, selectionBuffer, 0)
        uploadedSelection = null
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
        uploadedSelection = null
        checkGl()
    }

    // Un byte per vertice, nello stesso ordine dei buffer statici. La camera non richiede aggiornamenti.
    private fun updateSelection(scene: PreparedScene, selected: Set<PlanElement>) {
        if (selected == uploadedSelection) return
        if (selected.isEmpty()) {
            glDisableVertexAttribArray(2)
            glVertexAttrib1f(2, 0f)
        } else {
            val bytes = mask?.takeIf { it.capacity() >= scene.vertexCount }
                ?: ByteBuffer.allocateDirect(scene.vertexCount).also { mask = it }
            bytes.clear()
            for (mesh in scene.meshes) mesh.writeSelection(bytes, selected)
            bytes.flip()
            glBindBuffer(GL_ARRAY_BUFFER, selectionBuffer[0])
            glBufferData(GL_ARRAY_BUFFER, bytes.remaining(), bytes, GL_DYNAMIC_DRAW)
            glEnableVertexAttribArray(2)
        }
        uploadedSelection = selected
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
        viewportWidth = width
        viewportHeight = height
        grid = null
        aspect = width.coerceAtLeast(1).toFloat() / height.coerceAtLeast(1)
    }

    // One point per dot, behind the scene. No translucent Android overlay over the furniture.
    private fun drawGrid() {
        val step = gridStep
        if (step < 1f || viewportWidth == 0 || viewportHeight == 0) return
        if (grid == null || gridSpacing != step) {
            val xCount = (viewportWidth / (2 * step)).toInt()
            val yCount = (viewportHeight / (2 * step)).toInt()
            val bytes = (2 * xCount + 1) * (2 * yCount + 1) * 2 * Float.SIZE_BYTES
            val points = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (y in -yCount..yCount) for (x in -xCount..xCount) {
                points.put(2 * x * step / viewportWidth).put(2 * y * step / viewportHeight)
            }
            points.rewind()
            grid = points
            gridSpacing = step
        }
        val points = grid ?: return
        glDisable(GL_DEPTH_TEST)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glDisableVertexAttribArray(1)
        glDisableVertexAttribArray(2)
        glVertexAttrib1f(2, 0f)
        glVertexAttrib4f(1, .847f, .851f, .839f, 1f)
        glUniformMatrix4fv(matrix, 1, false, identity, 0)
        glUniform1f(pointSize, maxOf(1f, step * .07f))
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, points)
        glDrawArrays(GL_POINTS, 0, points.capacity() / 2)
        glEnableVertexAttribArray(1)
        if (!uploadedSelection.isNullOrEmpty()) glEnableVertexAttribArray(2)
        glEnable(GL_DEPTH_TEST)
    }

    override fun onDrawFrame(gl: GL10?) {
        val bg = background
        glClearColor((bg shr 16 and 255) / 255f, (bg shr 8 and 255) / 255f, (bg and 255) / 255f, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if (matrix < 0) return
        val next = frame ?: return
        if (active !== next) upload(next)
        if (matrix < 0) return
        val selected = selection
        updateSelection(next, selected)
        if (matrix < 0) return
        drawGrid()
        val scene = next.scene
        val meshes = next.meshes
        val current = view
        glUniformMatrix4fv(matrix, 1, false, scene.projection(current, aspect), 0)
        var offset = 0
        for ((i, mesh) in meshes.withIndex()) {
            val first = offset
            offset += mesh.vertexCount
            if (!current.shows(mesh.layer, mesh.outward)) continue
            val span = if (current.room == null) null else mesh.spans[current.room] ?: continue
            if (selected.isNotEmpty()) {
                glBindBuffer(GL_ARRAY_BUFFER, selectionBuffer[0])
                glVertexAttribPointer(2, 1, GL_UNSIGNED_BYTE, true, 0, first)
            }
            glBindBuffer(GL_ARRAY_BUFFER, buffers[i])
            glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0)
            glVertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, STRIDE, 3 * Float.SIZE_BYTES)
            glDrawArrays(GL_TRIANGLES, span?.first ?: 0, span?.count() ?: mesh.vertexCount)
        }
    }
}
