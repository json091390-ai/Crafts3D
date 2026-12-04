package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.*
import org.junit.Test

class MeshBevelOperationTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test fun previewBuildsDetachedReplacementWithoutMutatingSource() {
        val before = cube.copy(
            vertices = cube.vertices.toList(),
            edges = cube.edges.toList(),
            faces = cube.faces.toList(),
            cutEdges = cube.cutEdges.toList(),
            subdivisionEdges = cube.subdivisionEdges.toList()
        )
        val preview = MeshBevelOperation.previewAll(cube, 0.1f, 3)
        assertNotNull(preview)
        assertEquals(before, cube)
        assertNotEquals(cube, preview!!.replacement)
        assertTrue(MeshTopologyIntegrity.inspect(preview.replacement).isValidClosedSurface)
    }

    @Test fun applyCommitsOnlyAgainstTheExactSourceSnapshot() {
        val preview = MeshBevelOperation.previewAll(cube, 0.1f, 3)!!
        val applied = MeshBevelOperation.apply(cube, preview)
        assertNotNull(applied)
        assertEquals(preview.replacement, applied)
        val changed = cube.copy(subdivisionLevel = cube.subdivisionLevel + 1)
        assertNull(MeshBevelOperation.apply(changed, preview))
    }

    @Test fun cancelKeepsTheCurrentSourceTopologyUnchanged() {
        val preview = MeshBevelOperation.previewAll(cube, 0.1f, 3)!!
        assertSame(cube, MeshBevelOperation.cancel(cube, preview))
        val changed = cube.copy(subdivisionLevel = cube.subdivisionLevel + 1)
        assertNull(MeshBevelOperation.cancel(changed, preview))
        assertEquals(0, cube.subdivisionLevel)
    }

    @Test fun selectedPreviewRejectsInvalidOrPartialGeometryWithoutMutation() {
        val before = cube
        assertNull(MeshBevelOperation.previewSelected(cube, emptyList(), 0.1f, 3))
        assertNull(MeshBevelOperation.previewSelected(cube, listOf(cube.edges.first()), 0f, 3))
        assertNull(MeshBevelOperation.previewSelected(cube, listOf(cube.edges.first()), 0.1f, 0))
        // Current geometry kernel intentionally fails closed for partial
        // edge selections until endpoint transition patches are implemented.
        assertNull(MeshBevelOperation.previewSelected(cube, listOf(cube.edges.first()), 0.1f, 3))
        assertEquals(before, cube)
    }
}
