package it.roomlego

import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20.*
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame as ArFrame
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A full-screen camera preview. Only the GPU texture is used, no image is acquired. */
internal class MeasureCamera {
    private fun buffer() = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val vertices = buffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        rewind()
    }
    private val uv = buffer()
    private val program = glCreateProgram()
    val texture = IntArray(1).also { glGenTextures(1, it, 0) }.first()

    private fun attach(type: Int, source: String) {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        glAttachShader(program, shader)
        glDeleteShader(shader)
    }

    init {
        glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture)
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        attach(GL_VERTEX_SHADER, """
            attribute vec2 aPos;
            attribute vec2 aUV;
            varying vec2 uv;
            void main(){ uv = aUV; gl_Position = vec4(aPos,0.,1.); }
        """.trimIndent())
        attach(GL_FRAGMENT_SHADER, """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES camera;
            varying vec2 uv;
            void main(){ gl_FragColor = texture2D(camera,uv); }
        """.trimIndent())
        glBindAttribLocation(program, 0, "aPos")
        glBindAttribLocation(program, 1, "aUV")
        glLinkProgram(program)
        val linked = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, linked, 0)
        check(linked[0] == GL_TRUE)
    }

    fun draw(frame: ArFrame) {
        vertices.rewind()
        uv.rewind()
        frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
            vertices, Coordinates2d.TEXTURE_NORMALIZED, uv)
        vertices.rewind()
        uv.rewind()
        glUseProgram(program)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture)
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, vertices)
        glVertexAttribPointer(1, 2, GL_FLOAT, false, 0, uv)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }
}
