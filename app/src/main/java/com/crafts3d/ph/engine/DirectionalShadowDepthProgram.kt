package com.crafts3d.ph.engine

import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.FloatBuffer

/**
 * Minimal GLES30 depth-only renderer for directional shadow maps.
 *
 * Create, use, and destroy this object only on the GLSurfaceView GL thread.
 * The caller owns scene filtering, model matrices, target binding, and viewport
 * restoration. Geometry must be supplied as a triangle-compatible position buffer.
 */
internal class DirectionalShadowDepthProgram {
    private var programId: Int = 0
    private var positionLocation: Int = -1
    private var lightViewProjectionLocation: Int = -1
    private var modelLocation: Int = -1
    private val modelViewProjection = FloatArray(16)

    val isReady: Boolean
        get() = programId != 0 && positionLocation >= 0 &&
            lightViewProjectionLocation >= 0 && modelLocation >= 0

    fun create(): Boolean {
        destroy()
        val vertex = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER) ?: return false
        val fragment = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
            ?: run {
                GLES30.glDeleteShader(vertex)
                return false
            }
        val linkedProgram = GLES30.glCreateProgram()
        if (linkedProgram == 0) {
            GLES30.glDeleteShader(vertex)
            GLES30.glDeleteShader(fragment)
            return false
        }
        GLES30.glAttachShader(linkedProgram, vertex)
        GLES30.glAttachShader(linkedProgram, fragment)
        GLES30.glBindAttribLocation(linkedProgram, POSITION_ATTRIBUTE, "aPosition")
        GLES30.glLinkProgram(linkedProgram)
        GLES30.glDeleteShader(vertex)
        GLES30.glDeleteShader(fragment)

        val status = IntArray(1)
        GLES30.glGetProgramiv(linkedProgram, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            GLES30.glDeleteProgram(linkedProgram)
            return false
        }

        programId = linkedProgram
        positionLocation = GLES30.glGetAttribLocation(programId, "aPosition")
        lightViewProjectionLocation =
            GLES30.glGetUniformLocation(programId, "uLightViewProjection")
        modelLocation = GLES30.glGetUniformLocation(programId, "uModel")
        if (!isReady) destroy()
        return isReady
    }

    /** Begin a depth pass after the caller has bound and cleared its shadow target. */
    fun begin(lightViewProjection: FloatArray): Boolean {
        if (!isReady || lightViewProjection.size != 16 ||
            lightViewProjection.any { !it.isFinite() }) return false
        GLES30.glUseProgram(programId)
        GLES30.glUniformMatrix4fv(
            lightViewProjectionLocation, 1, false, lightViewProjection, 0
        )
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        return true
    }

    /** Draw one caster. The position buffer must contain tightly packed xyz vertices. */
    fun draw(positionBuffer: FloatBuffer, vertexCount: Int, modelMatrix: FloatArray) {
        check(isReady) { "Directional shadow depth program is not ready." }
        require(modelMatrix.size == 16) { "Model matrix must contain 16 values." }
        require(vertexCount >= 0) { "Vertex count cannot be negative." }
        if (vertexCount == 0) return

        Matrix.multiplyMM(modelViewProjection, 0, modelMatrix, 0, IDENTITY, 0)
        GLES30.glUniformMatrix4fv(modelLocation, 1, false, modelMatrix, 0)
        positionBuffer.position(0)
        GLES30.glEnableVertexAttribArray(positionLocation)
        GLES30.glVertexAttribPointer(
            positionLocation, 3, GLES30.GL_FLOAT, false, 0, positionBuffer
        )
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glDisableVertexAttribArray(positionLocation)
    }

    /** Unbind the program; the caller restores its framebuffer and viewport. */
    fun end() {
        GLES30.glDisableVertexAttribArray(positionLocation.coerceAtLeast(0))
        GLES30.glUseProgram(0)
    }

    fun destroy() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
        programId = 0
        positionLocation = -1
        lightViewProjectionLocation = -1
        modelLocation = -1
    }

    private fun compileShader(type: Int, source: String): Int? {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) return null
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES30.glDeleteShader(shader)
            return null
        }
        return shader
    }

    companion object {
        private const val POSITION_ATTRIBUTE = 0
        private val IDENTITY = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        private const val VERTEX_SHADER = """#version 300 es
            layout(location = 0) in vec3 aPosition;
            uniform mat4 uLightViewProjection;
            uniform mat4 uModel;
            void main() {
                gl_Position = uLightViewProjection * uModel * vec4(aPosition, 1.0);
            }
        """
        private const val FRAGMENT_SHADER = """#version 300 es
            precision highp float;
            void main() {
            }
        """
    }
}
