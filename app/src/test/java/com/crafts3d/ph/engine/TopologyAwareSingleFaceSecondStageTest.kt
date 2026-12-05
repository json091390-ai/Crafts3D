package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareSingleFaceSecondStageTest {
    private fun cubePositions(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun face(topology: com.crafts3d.ph.scene.MeshTopology, index: Int): FloatArray {
        val polygon = topology.faces[index]
        return FloatArray(12).also { out ->
            polygon.vertices.forEachIndexed { i, vertexId ->
                val point = topology.vertices[vertexId]
                out[i * 3] = point.x
                out[i * 3 + 1] = point.y
                out[i * 3 + 2] = point.z
            }
        }
    }

    @Test
    fun secondStageDuplicatesCapAndLeavesFirstStageSideWallsUnchanged() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, face(topology, 1), 0.5f)!!
        val second = TopologyAwareSingleFaceSecondStage.begin(
            first.positions, first.topology, first.extrudedFace
        )
        assertNotNull(second)
        second!!
        assertTrue(second.topology.isValid())
        assertEquals(first.positions.size, second.positions.size)
        assertEquals(first.topology.vertices.size + 4, second.topology.vertices.size)
        assertEquals(12, second.independentCap.size)

        // The stage-one side walls and their cap-end ring remain frozen.
        val capKeys = (0 until 12 step 3).map {
            listOf(first.extrudedFace[it], first.extrudedFace[it + 1], first.extrudedFace[it + 2])
        }
        for (offset in first.positions.indices step 3) {
            val point = listOf(first.positions[offset], first.positions[offset + 1], first.positions[offset + 2])
            if (capKeys.none { it == point }) {
                assertEquals(first.positions[offset], second.positions[offset], 0f)
                assertEquals(first.positions[offset + 1], second.positions[offset + 1], 0f)
                assertEquals(first.positions[offset + 2], second.positions[offset + 2], 0f)
            }
        }
        // Independent cap is separated just enough not to match wall-tip vertices.
        val separationX = second.independentCap[0] - first.extrudedFace[0]
        val separationY = second.independentCap[1] - first.extrudedFace[1]
        val separationZ = second.independentCap[2] - first.extrudedFace[2]
        val separationDistance = kotlin.math.sqrt(
            separationX * separationX + separationY * separationY + separationZ * separationZ
        )
        assertTrue(separationDistance > 0.0011f)
    }

    @Test
    fun movingSecondStageCapDoesNotMoveFrozenSideWalls() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, face(topology, 1), 0.5f)!!
        val second = TopologyAwareSingleFaceSecondStage.begin(
            first.positions, first.topology, first.extrudedFace
        )!!
        val moved = ComponentGeometryTransform.translate(
            second.positions,
            second.independentCap,
            floatArrayOf(0f, 0f, -0.75f),
            second.topology
        )
        assertNotNull(moved)
        moved!!
        // Only the four independent cap vertices change. All original side-wall
        // triangle coordinates, including their outer rim, remain exactly fixed.
        val capStart = second.positions.size - 18
        for (index in second.positions.indices) {
            if (index !in capStart until second.positions.size) {
                assertEquals(second.positions[index], moved.meshPositions[index], 0f)
            }
        }
        assertTrue(moved.meshTopology!!.isValid())
        assertEquals(-0.75f, moved.selectionPositions[2] - second.independentCap[2], 0.0001f)
    }

    @Test
    fun rejectsMalformedOrAmbiguousCap() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, face(topology, 1), 0.5f)!!
        assertNull(TopologyAwareSingleFaceSecondStage.begin(first.positions, first.topology, FloatArray(12)))
        assertNull(TopologyAwareSingleFaceSecondStage.begin(first.positions, first.topology, first.extrudedFace, Float.NaN))
    }
}
