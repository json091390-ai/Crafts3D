package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareFaceDrivenThroughCutTest {
    private fun cubePositions(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private val frontFace = floatArrayOf(
        -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
    )

    private fun extrudedAndDraggedThroughCube(): Pair<com.crafts3d.ph.scene.MeshTopology, FloatArray> {
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extrusion = TopologyAwareFaceExtrude.extrude(cubePositions(), topology, frontFace, 0.5f)
        assertNotNull("Full-face extrusion should succeed", extrusion)
        extrusion!!
        val cap = extrusion.extrudedFace.copyOf()
        // Scale the terminal cap inward for a valid through-cut profile, then pass it
        // beyond the opposite face. The connecting side walls deform with this cap.
        for (i in 0..3) {
            cap[i * 3] *= 0.82f
            cap[i * 3 + 1] *= 0.82f
            cap[i * 3 + 2] = -1.5f
        }
        val moved = TopologyAwareFaceExtrude.moveExtrudedCap(
            extrusion.topology, extrusion.extrudedFace, cap
        )
        assertNotNull("Dragged cap preview must rebuild from the stable extrusion baseline", moved)
        return moved!!.topology to moved.extrudedFace
    }

    @Test fun splitsOppositeTargetQuadAndCommitsScaledCapProfileThroughHole() {
        val (topology, cap) = extrudedAndDraggedThroughCube()
        val result = TopologyAwareFaceDrivenThroughCut.commit(topology, cap)
        assertNotNull("The scaled cap profile should pass through the opposite face", result)
        result!!
        assertEquals(12, result.topology.faces.size)
        val integrity = MeshTopologyIntegrity.inspect(result.topology)
        assertTrue("expected closed manifold, got $integrity", integrity.isValidClosedSurface)
        assertTrue(result.positions.isNotEmpty())
        assertEquals(0, result.positions.size % 9)
        // The opening follows the scaled cap profile, not the original face footprint.
        val backOpening = result.topology.cutEdges.map { edge ->
            result.topology.vertices[edge.a] to result.topology.vertices[edge.b]
        }.filter { a -> a.first.z == -1f && a.second.z == -1f }
        assertEquals(4, backOpening.size)
        assertTrue(backOpening.all { (a, b) ->
            kotlin.math.abs(a.x) < 0.83f && kotlin.math.abs(a.y) < 0.83f &&
                kotlin.math.abs(b.x) < 0.83f && kotlin.math.abs(b.y) < 0.83f
        })
    }

    @Test fun rejectsCapThatHasNotPassedTargetFace() {
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extrusion = TopologyAwareFaceExtrude.extrude(cubePositions(), topology, frontFace, 0.5f)!!
        val scaledCap = extrusion.extrudedFace.copyOf().also { cap ->
            for (i in 0..3) { cap[i * 3] *= 0.82f; cap[i * 3 + 1] *= 0.82f }
        }
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(extrusion.topology, scaledCap))
    }

    @Test fun rejectsAmbiguousOrMalformedCap() {
        val (topology, cap) = extrudedAndDraggedThroughCube()
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(topology, FloatArray(12)))
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(topology, cap.copyOfRange(0, 9)))
    }
}
