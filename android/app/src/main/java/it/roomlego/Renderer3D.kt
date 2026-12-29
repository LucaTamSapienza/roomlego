package it.roomlego

import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val STRIDE = 6 * Float.SIZE_BYTES

private class Mesh3D(val outward: Point?, val vertices: FloatBuffer)

private fun Scene3D.meshes(): List<Mesh3D> = volumes.groupBy { it.outward }.map { (outward, blocks) ->
    val vertices = ByteBuffer.allocateDirect(blocks.size * 36 * STRIDE)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    for (block in blocks) {
        val x0 = (block.base.left - center.x).toFloat()
        val x1 = (block.base.right - center.x).toFloat()
        val y0 = (block.base.top - center.y).toFloat()
        val y1 = (block.base.bottom - center.y).toFloat()
        val z0 = (block.bottom - middle).toFloat()
        val z1 = (block.top - middle).toFloat()
        val red = (block.color shr 16 and 255) / 255f
        val green = (block.color shr 8 and 255) / 255f
        val blue = (block.color and 255) / 255f

        fun vertex(x: Float, y: Float, z: Float, light: Float) {
            vertices.put(x).put(y).put(z).put(red * light).put(green * light).put(blue * light)
        }

        // Luce diffusa dall'alto a sinistra e ombra di contatto alla base dei volumi.
        fun side(ax: Float, ay: Float, bx: Float, by: Float, light: Float) {
            val lower = light * if (block.bottom == 0.0) 0.82f else 0.96f
            vertex(ax, ay, z0, lower)
            vertex(bx, by, z0, lower)
            vertex(bx, by, z1, light)
            vertex(ax, ay, z0, lower)
            vertex(bx, by, z1, light)
            vertex(ax, ay, z1, light)
        }

        fun horizontal(z: Float, light: Float) {
            vertex(x0, y0, z, light)
            vertex(x1, y0, z, light)
            vertex(x1, y1, z, light)
            vertex(x0, y0, z, light)
            vertex(x1, y1, z, light)
            vertex(x0, y1, z, light)
        }

        side(x0, y0, x1, y0, 0.87f)
        side(x1, y0, x1, y1, 0.73f)
        side(x1, y1, x0, y1, 0.8f)
        side(x0, y1, x0, y0, 0.92f)
        horizontal(z0, 0.62f)
        horizontal(z1, 1f)
    }
    vertices.flip()
    Mesh3D(outward, vertices)
}

internal class Renderer3D(private val scene: Scene3D, private val failed: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile var orbit = Orbit3D()
    private val meshes = scene.meshes()
    private val buffers = IntArray(meshes.size)
    private var matrix = -1
    private var aspect = 1f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        glClearColor(0.09f, 0.16f, 0.18f, 1f)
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
        glGenBuffers(buffers.size, buffers, 0)
        for ((i, mesh) in meshes.withIndex()) {
            glBindBuffer(GL_ARRAY_BUFFER, buffers[i])
            glBufferData(GL_ARRAY_BUFFER, mesh.vertices.remaining() * Float.SIZE_BYTES, mesh.vertices, GL_STATIC_DRAW)
        }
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
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if (matrix < 0) return
        val camera = orbit
        glUniformMatrix4fv(matrix, 1, false, scene.projection(camera, aspect), 0)
        for ((i, mesh) in meshes.withIndex()) {
            if (!camera.visible(mesh.outward)) continue
            glBindBuffer(GL_ARRAY_BUFFER, buffers[i])
            glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0)
            glVertexAttribPointer(1, 3, GL_FLOAT, false, STRIDE, 3 * Float.SIZE_BYTES)
            glDrawArrays(GL_TRIANGLES, 0, mesh.vertices.limit() / 6)
        }
    }
}
