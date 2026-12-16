package com.crafts3d.ph.engine

import android.opengl.GLES30
import java.nio.FloatBuffer

/**
 * Radial-depth shader for a point-light cubemap. Each of the six cubemap faces
 * uses a 90-degree view-projection matrix; the fragment shader stores normalized
 * distance from the light rather than projected face depth.
 */
internal class PointShadowDepthProgram {
    private var programId = 0
    private var positionLocation = -1
    private var viewProjectionLocation = -1
    private var modelLocation = -1
    private var lightPositionLocation = -1
    private var farPlaneLocation = -1

    val isReady: Boolean
        get() = programId != 0 && positionLocation >= 0 && viewProjectionLocation >= 0 &&
            modelLocation >= 0 && lightPositionLocation >= 0 && farPlaneLocation >= 0

    fun create(): Boolean {
        destroy()
        val vertex = compile(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER) ?: return false
        val fragment = compile(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER) ?: run {
            GLES30.glDeleteShader(vertex)
            return false
        }
        val linked = GLES30.glCreateProgram()
        if (linked == 0) {
            GLES30.glDeleteShader(vertex)
            GLES30.glDeleteShader(fragment)
            return false
        }
        GLES30.glAttachShader(linked, vertex)
        GLES30.glAttachShader(linked, fragment)
        GLES30.glBindAttribLocation(linked, 0, "aPosition")
        GLES30.glLinkProgram(linked)
        GLES30.glDeleteShader(vertex)
        GLES30.glDeleteShader(fragment)
        val status = IntArray(1)
        GLES30.glGetProgramiv(linked, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            GLES30.glDeleteProgram(linked)
            return false
        }
        programId = linked
        positionLocation = GLES30.glGetAttribLocation(programId, "aPosition")
        viewProjectionLocation = GLES30.glGetUniformLocation(programId, "uLightViewProjection")
        modelLocation = GLES30.glGetUniformLocation(programId, "uModel")
        lightPositionLocation = GLES30.glGetUniformLocation(programId, "uLightPosition")
        farPlaneLocation = GLES30.glGetUniformLocation(programId, "uFarPlane")
        if (!isReady) destroy()
        return isReady
    }

    fun begin(viewProjection: FloatArray, lightPosition: FloatArray, farPlane: Float): Boolean {
        if (!isReady || viewProjection.size != 16 || lightPosition.size != 3 ||
            viewProjection.any { !it.isFinite() } || lightPosition.any { !it.isFinite() } ||
            !farPlane.isFinite() || farPlane <= 0f) return false
        GLES30.glUseProgram(programId)
        GLES30.glUniformMatrix4fv(viewProjectionLocation, 1, false, viewProjection, 0)
        GLES30.glUniform3fv(lightPositionLocation, 1, lightPosition, 0)
        GLES30.glUniform1f(farPlaneLocation, farPlane)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        return true
    }

    fun draw(positionBuffer: FloatBuffer, vertexCount: Int, modelMatrix: FloatArray, mode: Int = GLES30.GL_TRIANGLES) {
        check(isReady) { "Point shadow depth program is not ready." }
        require(modelMatrix.size == 16) { "Model matrix must contain 16 values." }
        require(vertexCount >= 0) { "Vertex count cannot be negative." }
        if (vertexCount == 0) return
        GLES30.glUniformMatrix4fv(modelLocation, 1, false, modelMatrix, 0)
        positionBuffer.position(0)
        GLES30.glEnableVertexAttribArray(positionLocation)
        GLES30.glVertexAttribPointer(positionLocation, 3, GLES30.GL_FLOAT, false, 0, positionBuffer)
        GLES30.glDrawArrays(mode, 0, vertexCount)
        GLES30.glDisableVertexAttribArray(positionLocation)
    }

    fun end() {
        if (positionLocation >= 0) GLES30.glDisableVertexAttribArray(positionLocation)
        GLES30.glUseProgram(0)
    }

    fun destroy() {
        if (programId != 0) GLES30.glDeleteProgram(programId)
        programId = 0
        positionLocation = -1
        viewProjectionLocation = -1
        modelLocation = -1
        lightPositionLocation = -1
        farPlaneLocation = -1
    }

    private fun compile(type: Int, source: String): Int? {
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
        private const val VERTEX_SHADER = """#version 300 es
            layout(location = 0) in vec3 aPosition;
            uniform mat4 uLightViewProjection;
            uniform mat4 uModel;
            out vec3 vWorldPosition;
            void main() {
                vec4 worldPosition = uModel * vec4(aPosition, 1.0);
                vWorldPosition = worldPosition.xyz;
                gl_Position = uLightViewProjection * worldPosition;
            }
        """
        private const val FRAGMENT_SHADER = """#version 300 es
            precision highp float;
            in vec3 vWorldPosition;
            uniform vec3 uLightPosition;
            uniform float uFarPlane;
            void main() {
                gl_FragDepth = clamp(length(vWorldPosition - uLightPosition) / uFarPlane, 0.0, 1.0);
            }
        """
    }
}
