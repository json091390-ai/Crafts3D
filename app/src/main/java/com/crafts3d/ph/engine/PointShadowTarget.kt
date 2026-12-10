package com.crafts3d.ph.engine

import android.opengl.GLES30

/**
 * Depth cubemap framebuffer for omnidirectional point-light shadows.
 * All calls must run on the GLSurfaceView GL thread. The caller restores the
 * framebuffer and viewport after each face pass.
 */
internal class PointShadowTarget(
    private val resolution: Int = DEFAULT_RESOLUTION
) {
    var framebufferId: Int = 0
        private set
    var depthCubemapId: Int = 0
        private set
    var isReady: Boolean = false
        private set

    init {
        require(resolution > 0) { "Shadow-map resolution must be positive." }
    }

    fun create(): Boolean {
        destroy()
        val textures = IntArray(1)
        val framebuffers = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        GLES30.glGenFramebuffers(1, framebuffers, 0)
        if (textures[0] == 0 || framebuffers[0] == 0) {
            if (textures[0] != 0) GLES30.glDeleteTextures(1, textures, 0)
            if (framebuffers[0] != 0) GLES30.glDeleteFramebuffers(1, framebuffers, 0)
            return false
        }
        depthCubemapId = textures[0]
        framebufferId = framebuffers[0]

        val previousFramebuffer = IntArray(1)
        val previousTexture = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, previousFramebuffer, 0)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_CUBE_MAP, previousTexture, 0)
        try {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, depthCubemapId)
            for (face in 0 until FACE_COUNT) {
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face, 0,
                    GLES30.GL_DEPTH_COMPONENT24, resolution, resolution, 0,
                    GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
                )
            }
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_NONE)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebufferId)
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X, depthCubemapId, 0
            )
            GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
            GLES30.glReadBuffer(GLES30.GL_NONE)
            isReady = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) ==
                GLES30.GL_FRAMEBUFFER_COMPLETE
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previousFramebuffer[0])
            GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, previousTexture[0])
        }
        if (!isReady) destroy()
        return isReady
    }

    fun bindFaceForDepthPass(faceIndex: Int) {
        check(isReady && framebufferId != 0) { "Point shadow target is not ready." }
        require(faceIndex in 0 until FACE_COUNT) { "Cubemap face index must be 0..5." }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebufferId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + faceIndex, depthCubemapId, 0
        )
        check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            "Point shadow cubemap face $faceIndex is incomplete."
        }
        GLES30.glViewport(0, 0, resolution, resolution)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
    }

    fun destroy() {
        if (depthCubemapId != 0) GLES30.glDeleteTextures(1, intArrayOf(depthCubemapId), 0)
        if (framebufferId != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(framebufferId), 0)
        depthCubemapId = 0
        framebufferId = 0
        isReady = false
    }

    companion object {
        const val FACE_COUNT = 6
        const val DEFAULT_RESOLUTION = 512
    }
}
