package com.crafts3d.ph.scene

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshTopologyTest {
    private fun cubeTopology() = MeshTopology(
        vertices = listOf(
            Vector3(-1f,-1f,-1f), Vector3(1f,-1f,-1f),
            Vector3(1f,1f,-1f), Vector3(-1f,1f,-1f),
            Vector3(-1f,-1f,1f), Vector3(1f,-1f,1f),
            Vector3(1f,1f,1f), Vector3(-1f,1f,1f)
        ),
        edges = listOf(
            MeshEdge(0,1), MeshEdge(1,2), MeshEdge(2,3), MeshEdge(3,0),
            MeshEdge(4,5), MeshEdge(5,6), MeshEdge(6,7), MeshEdge(7,4),
            MeshEdge(0,4), MeshEdge(1,5), MeshEdge(2,6), MeshEdge(3,7)
        ),
        faces = listOf(
            MeshFace(listOf(0,1,2,3)), MeshFace(listOf(4,5,6,7)),
            MeshFace(listOf(0,1,5,4)), MeshFace(listOf(1,2,6,5)),
            MeshFace(listOf(2,3,7,6)), MeshFace(listOf(3,0,4,7))
        )
    )

    @Test fun acceptsClosedQuadCubeTopology() {
        assertTrue(cubeTopology().isValid())
    }

    @Test fun rejectsFaceWithMissingBoundaryEdge() {
        val valid = cubeTopology()
        val broken = valid.copy(edges = valid.edges.drop(1))
        assertFalse(broken.isValid())
    }

    @Test fun rejectsDuplicateOrOutOfRangeIndices() {
        val valid = cubeTopology()
        assertFalse(valid.copy(edges = valid.edges + valid.edges.first()).isValid())
        assertFalse(valid.copy(faces = listOf(MeshFace(listOf(0,1,99)))).isValid())
    }
}
