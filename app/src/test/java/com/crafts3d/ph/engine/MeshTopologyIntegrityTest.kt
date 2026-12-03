package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshTopologyIntegrityTest {
    private val cube = MeshTopologyFactory.create(com.crafts3d.ph.scene.PrimitiveMesh.CUBE)!!

    @Test
    fun canonicalCubeIsAValidClosedSurface() {
        val report = MeshTopologyIntegrity.inspect(cube)
        assertTrue(report.closedManifold)
        assertTrue(report.consistentWinding)
        assertTrue(report.nonDegenerateFaces)
        assertTrue(report.isValidClosedSurface)
        assertEquals(0, report.boundaryEdges)
        assertEquals(0, report.nonManifoldEdges)
        assertEquals(0, report.windingConflicts)
        assertEquals(0, report.degenerateFaces)
    }

    @Test
    fun openSurfaceReportsBoundaryEdges() {
        val open = cube.copy(faces = cube.faces.dropLast(1))
        val report = MeshTopologyIntegrity.inspect(open)
        assertFalse(report.closedManifold)
        assertTrue(report.boundaryEdges > 0)
        assertEquals(0, report.nonManifoldEdges)
        assertFalse(report.isValidClosedSurface)
    }

    @Test
    fun duplicatedFaceReportsNonManifoldEdges() {
        val nonManifold = cube.copy(faces = cube.faces + cube.faces.first())
        val report = MeshTopologyIntegrity.inspect(nonManifold)
        assertFalse(report.closedManifold)
        assertTrue(report.nonManifoldEdges > 0)
        assertFalse(report.isValidClosedSurface)
    }

    @Test
    fun reversedFaceReportsWindingConflicts() {
        val faces = cube.faces.toMutableList()
        faces[0] = MeshFace(faces[0].vertices.reversed())
        val reversed = cube.copy(faces = faces)
        val report = MeshTopologyIntegrity.inspect(reversed)
        assertTrue(report.closedManifold)
        assertFalse(report.consistentWinding)
        assertTrue(report.windingConflicts > 0)
        assertFalse(report.isValidClosedSurface)
    }

    @Test
    fun collinearFaceReportsDegenerateGeometry() {
        val vertices = cube.vertices.toMutableList()
        vertices[2] = Vector3(0f, -1f, -1f)
        vertices[3] = Vector3(1f, -1f, -1f)
        val degenerate = cube.copy(vertices = vertices)
        assertTrue("Connectivity should remain structurally valid", degenerate.isValid())
        val report = MeshTopologyIntegrity.inspect(degenerate)
        assertFalse(report.nonDegenerateFaces)
        assertTrue(report.degenerateFaces > 0)
        assertFalse(report.isValidClosedSurface)
    }

    @Test
    fun structurallyInvalidTopologyFailsClosed() {
        val invalid = cube.copy(edges = emptyList())
        val report = MeshTopologyIntegrity.inspect(invalid)
        assertFalse(report.isValidClosedSurface)
        assertFalse(report.closedManifold)
        assertFalse(report.consistentWinding)
        assertFalse(report.nonDegenerateFaces)
    }
}
