package com.crafts3d.ph.engine

import android.opengl.GLES30

/**
 * Owns the depth-only framebuffer used by the directional shadow pass.
 *
 * All methods must be called on the GL thread. The caller is responsible for
 * restoring the viewport and framebuffer binding after the depth pass.
 */
internal class DirectionalShadowTarget(
    private val resolution: Int = DEFAULT_RESOLUTION
) {
    var framebufferId: Int = 0
        private set
    var depthTextureId: Int = 0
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
        val texture = textures[0]
        val framebuffer = framebuffers[0]
        if (texture == 0 || framebuffer == 0) {
            if (texture != 0) GLES30.glDeleteTextures(1, textures, 0)
            if (framebuffer != 0) GLES30.glDeleteFramebuffers(1, framebuffers, 0)
            return false
        }

        depthTextureId = texture
        framebufferId = framebuffer

        // Resource creation is also a GL operation: preserve the caller's bindings
        // instead of assuming framebuffer 0 and an unbound 2D texture.
        val previousFramebuffer = IntArray(1)
        val previousTexture = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, previousFramebuffer, 0)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, previousTexture, 0)
        try {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTextureId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_NONE)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
                resolution, resolution, 0, GLES30.GL_DEPTH_COMPONENT,
                GLES30.GL_UNSIGNED_INT, null
            )

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebufferId)
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                GLES30.GL_TEXTURE_2D, depthTextureId, 0
            )
            GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
            GLES30.glReadBuffer(GLES30.GL_NONE)
            isReady = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) ==
                GLES30.GL_FRAMEBUFFER_COMPLETE
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previousFramebuffer[0])
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, previousTexture[0])
        }

        if (!isReady) destroy()
        return isReady
    }

    fun bindForDepthPass() {
        check(isReady && framebufferId != 0) { "Directional shadow target is not ready." }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebufferId)
        GLES30.glViewport(0, 0, resolution, resolution)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
    }

    fun unbind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun destroy() {
        if (depthTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(depthTextureId), 0)
        }
        if (framebufferId != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(framebufferId), 0)
        }
        depthTextureId = 0
        framebufferId = 0
        isReady = false
    }

    companion object {
        const val DEFAULT_RESOLUTION = 1024
    }
}
