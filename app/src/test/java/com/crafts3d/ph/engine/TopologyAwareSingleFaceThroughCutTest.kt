package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareSingleFaceThroughCutTest {
    private val front = floatArrayOf(
        -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f
    )

    private fun source(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    @Test
    fun commitsTunnelOnlyAfterIndependentCapCrossesOppositeFaceAndPreservesFrozenWalls() {
        val source = source()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, front, 0.5f)!!
        val second = TopologyAwareSingleFaceSecondStage.begin(
            first.positions, first.topology, first.extrudedFace
        )!!
        val movedCap = second.independentCap.copyOf().also {
            for (index in 2 until it.size step 3) it[index] -= 3f
        }

        val result = TopologyAwareSingleFaceThroughCut.commit(
            first.positions, first.topology, first.extrudedFace, movedCap
        )
        assertNotNull(result)
        result!!
        assertTrue(result.cut.topology.isValid())
        val report = MeshTopologyIntegrity.inspect(result.cut.topology)
        assertTrue("Committed single-face tunnel must be closed", report.closedManifold)
        assertTrue("Committed single-face tunnel winding must be consistent", report.consistentWinding)
        assertTrue("Committed single-face tunnel faces must be non-degenerate", report.nonDegenerateFaces)
        assertEquals(20, result.cut.topology.faces.size)

        val capFace = first.topology.faces.single { face ->
            face.vertices.size == 4 && face.vertices.all { it >= 8 }
        }
        val frozenWalls = first.topology.faces.filter { face ->
            face.vertices.any { it >= 8 } && face != capFace
        }
        assertEquals(4, frozenWalls.size)
        assertTrue(
            "The exact first-stage Side Walls must survive the through-cut",
            result.cut.topology.faces.containsAll(frozenWalls)
        )
    }

    @Test
    fun refusesToCommitBeforeTheCapHasCrossedTheOppositeFace() {
        val source = source()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, front, 0.5f)!!
        val second = TopologyAwareSingleFaceSecondStage.begin(
            first.positions, first.topology, first.extrudedFace
        )!!

        assertNull(
            TopologyAwareSingleFaceThroughCut.commit(
                first.positions, first.topology, first.extrudedFace, second.independentCap
            )
        )
    }

    @Test
    fun rejectsMalformedMovingCapAndInvalidFrozenMesh() {
        val source = source()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, front, 0.5f)!!
        val second = TopologyAwareSingleFaceSecondStage.begin(
            first.positions, first.topology, first.extrudedFace
        )!!
        val movedCap = second.independentCap.copyOf().also {
            for (index in 2 until it.size step 3) it[index] -= 3f
        }

        assertNull(
            TopologyAwareSingleFaceThroughCut.commit(
                first.positions, first.topology, first.extrudedFace, FloatArray(9)
            )
        )
        assertNull(
            TopologyAwareSingleFaceThroughCut.commit(
                first.positions, first.topology.copy(faces = first.topology.faces.dropLast(1)),
                first.extrudedFace, movedCap
            )
        )
    }
}
