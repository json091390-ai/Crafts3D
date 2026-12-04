package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.*
import org.junit.Test

class MeshBevelCubeCornerTest {
    @Test fun everyThreeEdgeCubeCornerBevelPreservesClosedSphereTopology() {
        val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        assertTrue(MeshTopologyIntegrity.inspect(cube).isValidClosedSurface)
        val original = cube.copy(
            vertices = cube.vertices.toList(),
            edges = cube.edges.toList(),
            faces = cube.faces.toList()
        )

        var testedCorners = 0
        cube.vertices.indices.forEach { vertex ->
            val incident = cube.edges.filter { it.a == vertex || it.b == vertex }
            assertEquals("Every cube corner must have exactly three incident edges", 3, incident.size)

            val plan = MeshBevelAdjacencyPlanner.plan(cube, incident, 0.015f, 2)
                ?: throw AssertionError("Three-edge bevel at cube corner $vertex must produce a plan")
            val profiles = MeshBevelProfileBuilder.build(cube, plan)
                ?: throw AssertionError("Three-edge bevel at cube corner $vertex must build profiles")
            val result = MeshBevelTopologyAssembler.build(cube, profiles)
                ?: throw AssertionError("Three-edge bevel at cube corner $vertex must assemble")

            val report = MeshTopologyIntegrity.inspect(result)
            assertTrue("Cube corner $vertex must remain a closed manifold: $report", report.isValidClosedSurface)
            assertEquals("Cube corner $vertex must have no boundary edges", 0, report.boundaryEdges)
            assertEquals("Cube corner $vertex must have no non-manifold edges", 0, report.nonManifoldEdges)
            assertEquals("Cube corner $vertex must have no winding conflicts", 0, report.windingConflicts)
            assertEquals(
                "Beveling a cube corner must preserve genus-zero Euler characteristic",
                2,
                result.vertices.size - result.edges.size + result.faces.size
            )
            assertTrue("Cube corner $vertex output must contain finite coordinates", result.vertices.all {
                it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
            })
            testedCorners++
        }

        assertEquals("All eight cube corners must be covered", 8, testedCorners)
        assertEquals("The source cube must remain unchanged", original, cube)
        assertTrue(MeshTopologyIntegrity.inspect(cube).isValidClosedSurface)
    }

    @Test fun oppositeThreeEdgeCubeCornersCanBeBeveledTogether() {
        val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val original = cube.copy(
            vertices = cube.vertices.toList(),
            edges = cube.edges.toList(),
            faces = cube.faces.toList()
        )
        val firstCorner = cube.vertices.indices.first()
        val first = cube.vertices[firstCorner]
        val oppositeCorner = cube.vertices.indices.firstOrNull { index ->
            index != firstCorner &&
                kotlin.math.abs(cube.vertices[index].x + first.x) < 0.0001f &&
                kotlin.math.abs(cube.vertices[index].y + first.y) < 0.0001f &&
                kotlin.math.abs(cube.vertices[index].z + first.z) < 0.0001f
        } ?: throw AssertionError("Cube must contain the diagonally opposite corner")
        val selected = cube.edges.filter { edge ->
            edge.a == firstCorner || edge.b == firstCorner ||
                edge.a == oppositeCorner || edge.b == oppositeCorner
        }
        assertEquals("Two opposite cube corners must select six distinct edges", 6, selected.size)

        val plan = MeshBevelAdjacencyPlanner.plan(cube, selected, 0.015f, 2)
            ?: throw AssertionError("Both opposite three-edge corners must produce one bevel plan")
        val profiles = MeshBevelProfileBuilder.build(cube, plan)
            ?: throw AssertionError("Both opposite three-edge corners must build profiles")
        val result = MeshBevelTopologyAssembler.build(cube, profiles)
            ?: throw AssertionError("Both opposite three-edge corners must assemble together")

        val report = MeshTopologyIntegrity.inspect(result)
        assertTrue("Simultaneous opposite-corner bevels must remain closed: $report", report.isValidClosedSurface)
        assertEquals(0, report.boundaryEdges)
        assertEquals(0, report.nonManifoldEdges)
        assertEquals(0, report.windingConflicts)
        assertEquals(2, result.vertices.size - result.edges.size + result.faces.size)
        assertTrue("All output coordinates must be finite", result.vertices.all {
            it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
        })
        assertEquals("The source cube must remain unchanged", original, cube)
    }

}
