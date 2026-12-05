package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshTopology

/**
 * Pure, transactional entry point for bevel geometry.
 *
 * Preview builds a detached replacement mesh and never mutates the source.
 * Apply returns that replacement only if the caller still has the exact source
 * snapshot used to create the preview. Cancel leaves that source untouched.
 */
object MeshBevelOperation {
    data class Preview internal constructor(
        internal val sourceSnapshot: MeshTopology,
        val replacement: MeshTopology,
        val radius: Float,
        val segments: Int,
        val selectedEdges: List<MeshEdge>
    )

    fun previewSelected(
        source: MeshTopology,
        selectedEdges: List<MeshEdge>,
        radius: Float,
        segments: Int
    ): Preview? {
        if (!source.isValid() || selectedEdges.isEmpty() ||
            !radius.isFinite() || radius <= 0f || segments !in 1..12
        ) return null
        val plan = MeshBevelAdjacencyPlanner.plan(source, selectedEdges, radius, segments)
            ?: return null
        return buildPreview(source, plan, selectedEdges)
    }

    fun previewAll(
        source: MeshTopology,
        radius: Float,
        segments: Int
    ): Preview? {
        if (!source.isValid() || !radius.isFinite() || radius <= 0f || segments !in 1..12) {
            return null
        }
        val plan = MeshBevelAdjacencyPlanner.planAll(source, radius, segments) ?: return null
        return buildPreview(source, plan, plan.edges.map { it.edge })
    }

    private fun buildPreview(
        source: MeshTopology,
        plan: MeshBevelAdjacencyPlanner.Plan,
        selectedEdges: List<MeshEdge>
    ): Preview? {
        // Every stage works on detached data. A null from any stage means no
        // preview is exposed and no partial geometry can reach the editor.
        val profiles = MeshBevelProfileBuilder.build(source, plan) ?: return null
        val replacement = MeshBevelTopologyAssembler.build(source, profiles) ?: return null
        if (!replacement.isValid() ||
            !MeshTopologyIntegrity.inspect(replacement).isValidClosedSurface
        ) return null
        return Preview(
            sourceSnapshot = source.copy(
                vertices = source.vertices.toList(),
                edges = source.edges.toList(),
                faces = source.faces.toList(),
                cutEdges = source.cutEdges.toList(),
                subdivisionEdges = source.subdivisionEdges.toList()
            ),
            replacement = replacement,
            radius = plan.requestedRadius,
            segments = plan.segments,
            selectedEdges = selectedEdges.toList()
        )
    }

    /**
     * Returns null for stale previews. The editor should replace its topology
     * only when this method returns a mesh.
     */
    fun apply(current: MeshTopology, preview: Preview): MeshTopology? {
        if (current != preview.sourceSnapshot) return null
        val replacement = preview.replacement
        if (!replacement.isValid() ||
            !MeshTopologyIntegrity.inspect(replacement).isValidClosedSurface
        ) return null
        return replacement
    }

    /**
     * Cancel is deliberately a no-op on the live mesh. A stale preview is
     * rejected so callers cannot accidentally restore an old snapshot.
     */
    fun cancel(current: MeshTopology, preview: Preview): MeshTopology? =
        if (current == preview.sourceSnapshot) current else null
}
