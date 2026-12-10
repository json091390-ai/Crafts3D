package com.crafts3d.ph.engine

/**
 * Per-GL-context cache for completed shadow depth passes.
 *
 * Signatures cover scene/light revisions, target identity, selected shadow
 * light and pass-specific projection inputs. A signature is committed only
 * after its depth pass completes successfully.
 */
internal enum class ShadowPassKind { DIRECTIONAL, POINT, SPOT }

internal class ShadowPerformanceManager {
    private val completedSignatures = mutableMapOf<ShadowPassKind, List<Long>>()

    fun needsRender(kind: ShadowPassKind, signature: List<Long>): Boolean =
        completedSignatures[kind] != signature

    fun markRendered(kind: ShadowPassKind, signature: List<Long>) {
        completedSignatures[kind] = signature.toList()
    }

    fun invalidate(kind: ShadowPassKind) {
        completedSignatures.remove(kind)
    }

    fun invalidateAll() {
        completedSignatures.clear()
    }
}
