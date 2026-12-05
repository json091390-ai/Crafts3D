package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.*
import org.junit.Test

class MeshBevelTopologyAssemblerTest {
    private val cube=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    @Test fun allEdgeCubeBevelStitchesIntoClosedManifoldTopology() {
        val plan=MeshBevelAdjacencyPlanner.planAll(cube,0.1f,3)!!
        val profiles=MeshBevelProfileBuilder.build(cube,plan)!!
        val result=MeshBevelTopologyAssembler.build(cube,profiles)
        assertNotNull("All-edge cube should assemble when every corner has a complete junction",result)
        assertTrue(result!!.isValid())
        assertTrue(MeshTopologyIntegrity.inspect(result).isValidClosedSurface)
        assertEquals(0,MeshTopologyIntegrity.inspect(result).boundaryEdges)
        assertEquals(0,MeshTopologyIntegrity.inspect(result).nonManifoldEdges)
        assertEquals(cube.faces.size+cube.edges.size*plan.segments+cube.vertices.size,result.faces.size)
    }

    @Test fun assembledCubePreservesSourceGlobalWinding() {
        val profiles=MeshBevelProfileBuilder.build(cube,MeshBevelAdjacencyPlanner.planAll(cube,0.1f,3)!!)!!
        val result=MeshBevelTopologyAssembler.build(cube,profiles)
        assertNotNull(result)
        fun volume(topology: com.crafts3d.ph.scene.MeshTopology): Double {
            var sixVolume=0.0
            topology.faces.forEach { face ->
                val a=topology.vertices[face.vertices[0]]
                for(i in 1 until face.vertices.lastIndex) {
                    val b=topology.vertices[face.vertices[i]]
                    val c=topology.vertices[face.vertices[i+1]]
                    sixVolume += a.x.toDouble()*(b.y.toDouble()*c.z-b.z.toDouble()*c.y) +
                        a.y.toDouble()*(b.z.toDouble()*c.x-b.x.toDouble()*c.z) +
                        a.z.toDouble()*(b.x.toDouble()*c.y-b.y.toDouble()*c.x)
                }
            }
            return sixVolume/6.0
        }
        assertTrue(volume(cube)*volume(result!!)>0.0)
        assertTrue(kotlin.math.abs(volume(result))>0.000001)
    }

    @Test fun singleSelectedEdgeBevelStitchesIntoClosedManifoldTopology() {
        val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),0.1f,3)!!
        val profiles=MeshBevelProfileBuilder.build(cube,plan)!!
        val result=MeshBevelTopologyAssembler.build(cube,profiles)
        assertNotNull("Sampled endpoint transitions must close a single-edge bevel",result)
        assertTrue(result!!.isValid())
        val report=MeshTopologyIntegrity.inspect(result)
        assertTrue(report.isValidClosedSurface)
        assertEquals(0,report.boundaryEdges)
        assertEquals(0,report.nonManifoldEdges)
        assertEquals(0,report.windingConflicts)
    }

    @Test fun everyCubeEdgeCanBeBeveledIndividuallyAsAClosedManifold() {
        cube.edges.forEachIndexed { index, edge ->
            val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(edge),0.1f,3)
            assertNotNull("Edge $index must produce a bevel plan",plan)
            val profiles=MeshBevelProfileBuilder.build(cube,plan!!)
            assertNotNull("Edge $index must produce a profile",profiles)
            val result=MeshBevelTopologyAssembler.build(cube,profiles!!)
            assertNotNull("Edge $index must assemble",result)
            val report=MeshTopologyIntegrity.inspect(result!!)
            assertTrue("Edge $index must be a closed manifold: $report",report.isValidClosedSurface)
            assertEquals("Edge $index must have no boundary edges",0,report.boundaryEdges)
            assertEquals("Edge $index must have no non-manifold edges",0,report.nonManifoldEdges)
            assertEquals("Edge $index must have no winding conflicts",0,report.windingConflicts)
        }
        assertTrue("The source cube must remain unchanged and valid",cube.isValid())
        assertTrue(MeshTopologyIntegrity.inspect(cube).isValidClosedSurface)
    }

    @Test fun everyAdjacentCubeEdgePairCanBeBeveledAsAClosedManifold() {
        var testedPairs=0
        cube.edges.forEachIndexed { firstIndex, first ->
            cube.edges.drop(firstIndex+1).forEachIndexed pairLoop@{ offset, second ->
                val sharedVertices=setOf(first.a,first.b).intersect(setOf(second.a,second.b))
                if(sharedVertices.size!=1) return@pairLoop
                val pairLabel="$firstIndex/${firstIndex+1+offset}"
                val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(first,second),0.1f,3)
                    ?: throw AssertionError("Adjacent edge pair $pairLabel must produce a plan")
                val profiles=MeshBevelProfileBuilder.build(cube,plan)
                    ?: throw AssertionError("Adjacent edge pair $pairLabel must produce profiles")
                val result=MeshBevelTopologyAssembler.build(cube,profiles)
                    ?: throw AssertionError("Adjacent edge pair $pairLabel must assemble")
                val report=MeshTopologyIntegrity.inspect(result)
                assertTrue("Adjacent edge pair $pairLabel must remain closed: $report",report.isValidClosedSurface)
                assertEquals(0,report.boundaryEdges)
                assertEquals(0,report.nonManifoldEdges)
                assertEquals(0,report.windingConflicts)
                testedPairs++
            }
        }
        assertEquals("A cube has 24 pairs of edges sharing exactly one endpoint",24,testedPairs)
        assertTrue(MeshTopologyIntegrity.inspect(cube).isValidClosedSurface)
    }

    @Test fun remapsPermanentCutEdgeOverlayToBothBevelStripRims() {
        val edge=cube.edges.first()
        val withCut=cube.copy(cutEdges=listOf(MeshEdge(edge.a,edge.b)))
        val plan=MeshBevelAdjacencyPlanner.planAll(withCut,0.1f,2)!!
        val profiles=MeshBevelProfileBuilder.build(withCut,plan)!!
        val result=MeshBevelTopologyAssembler.build(withCut,profiles)
        assertNotNull("Bevel must preserve permanent cut-edge meaning",result)
        val output=result!!
        assertEquals("One source cut edge maps to both strip boundary rims",2,output.cutEdges.size)
        assertTrue(output.cutEdges.all { overlay ->
            output.edges.any { (it.a==overlay.a&&it.b==overlay.b)||(it.a==overlay.b&&it.b==overlay.a) }
        })
        assertTrue(output.isValid())
        assertTrue(MeshTopologyIntegrity.inspect(output).isValidClosedSurface)
        assertEquals(listOf(MeshEdge(edge.a,edge.b)),withCut.cutEdges)
    }

    @Test fun sourceMeshIsNeverMutatedDuringAssembly() {
        val before=cube.copy(vertices=cube.vertices.toList(),edges=cube.edges.toList(),faces=cube.faces.toList(),cutEdges=cube.cutEdges.toList())
        val profiles=MeshBevelProfileBuilder.build(cube,MeshBevelAdjacencyPlanner.planAll(cube,0.1f,2)!!)!!
        MeshBevelTopologyAssembler.build(cube,profiles)
        assertEquals(before,cube)
    }
    private fun hollowSquareTube(): com.crafts3d.ph.scene.MeshTopology {
        val points = listOf(
            // bottom outer ring
            com.crafts3d.ph.scene.Vector3(-2f,-2f,-1f), com.crafts3d.ph.scene.Vector3(2f,-2f,-1f),
            com.crafts3d.ph.scene.Vector3(2f,2f,-1f), com.crafts3d.ph.scene.Vector3(-2f,2f,-1f),
            // bottom inner ring
            com.crafts3d.ph.scene.Vector3(-1f,-1f,-1f), com.crafts3d.ph.scene.Vector3(1f,-1f,-1f),
            com.crafts3d.ph.scene.Vector3(1f,1f,-1f), com.crafts3d.ph.scene.Vector3(-1f,1f,-1f),
            // top outer ring
            com.crafts3d.ph.scene.Vector3(-2f,-2f,1f), com.crafts3d.ph.scene.Vector3(2f,-2f,1f),
            com.crafts3d.ph.scene.Vector3(2f,2f,1f), com.crafts3d.ph.scene.Vector3(-2f,2f,1f),
            // top inner ring
            com.crafts3d.ph.scene.Vector3(-1f,-1f,1f), com.crafts3d.ph.scene.Vector3(1f,-1f,1f),
            com.crafts3d.ph.scene.Vector3(1f,1f,1f), com.crafts3d.ph.scene.Vector3(-1f,1f,1f)
        )
        val faces = ArrayList<com.crafts3d.ph.scene.MeshFace>()
        for (i in 0..3) {
            val n=(i+1)%4
            // Bottom annulus points down; top annulus points up.
            faces += com.crafts3d.ph.scene.MeshFace(listOf(i,4+i,4+n,n))
            faces += com.crafts3d.ph.scene.MeshFace(listOf(8+i,8+n,12+n,12+i))
            // Outer wall points away from the solid; inner wall points into the bore.
            faces += com.crafts3d.ph.scene.MeshFace(listOf(i,n,8+n,8+i))
            faces += com.crafts3d.ph.scene.MeshFace(listOf(4+i,12+i,12+n,4+n))
        }
        val edgeKeys=linkedSetOf<Pair<Int,Int>>()
        faces.forEach { face -> face.vertices.indices.forEach { i ->
            val a=face.vertices[i]; val b=face.vertices[(i+1)%face.vertices.size]
            edgeKeys += if(a<b) a to b else b to a
        } }
        return com.crafts3d.ph.scene.MeshTopology(
            points,
            edgeKeys.map { com.crafts3d.ph.scene.MeshEdge(it.first,it.second) },
            faces
        )
    }

    @Test fun everyEligibleTunnelEdgeCanBeBeveledIndividuallyWithoutCappingTheBore() {
        val tube=hollowSquareTube()
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
        var eligibleEdges=0
        tube.edges.forEachIndexed { index, edge ->
            val plan=MeshBevelAdjacencyPlanner.plan(tube,listOf(edge),0.05f,2) ?: return@forEachIndexed
            eligibleEdges++
            val profiles=MeshBevelProfileBuilder.build(tube,plan)
            assertNotNull("Tunnel edge $index must build a bevel profile",profiles)
            val result=MeshBevelTopologyAssembler.build(tube,profiles!!)
            assertNotNull("Tunnel edge $index must assemble without capping the bore",result)
            val report=MeshTopologyIntegrity.inspect(result!!)
            assertTrue("Tunnel edge $index must remain a closed manifold: $report",report.isValidClosedSurface)
            assertEquals("Tunnel edge $index must have no boundary edges",0,report.boundaryEdges)
            assertEquals("Tunnel edge $index must have no non-manifold edges",0,report.nonManifoldEdges)
            assertEquals("Tunnel edge $index must have no winding conflicts",0,report.windingConflicts)
            assertEquals("Tunnel edge $index must preserve the genus-one bore",0,result.vertices.size-result.edges.size+result.faces.size)
        }
        assertTrue("The hollow tunnel must expose eligible outer and inner edges",eligibleEdges >= 8)
        assertTrue("The source tunnel must remain unchanged and closed",MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
    }

    @Test fun everyEligibleAdjacentTunnelEdgePairPreservesClosedThroughBore() {
        val tube=hollowSquareTube()
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
        var testedPairs=0
        tube.edges.forEachIndexed { firstIndex, first ->
            tube.edges.drop(firstIndex+1).forEachIndexed pairLoop@{ offset, second ->
                val shared=setOf(first.a,first.b).intersect(setOf(second.a,second.b))
                if(shared.size!=1) return@pairLoop
                val plan=MeshBevelAdjacencyPlanner.plan(tube,listOf(first,second),0.025f,2)
                    ?: return@pairLoop
                val pairLabel="$firstIndex/${firstIndex+1+offset}"
                val profiles=MeshBevelProfileBuilder.build(tube,plan)
                    ?: throw AssertionError("Adjacent tunnel edge pair $pairLabel must build profiles")
                val result=MeshBevelTopologyAssembler.build(tube,profiles)
                    ?: throw AssertionError("Adjacent tunnel edge pair $pairLabel must assemble without capping the bore")
                val report=MeshTopologyIntegrity.inspect(result)
                assertTrue("Adjacent tunnel edge pair $pairLabel must remain closed: $report",report.isValidClosedSurface)
                assertEquals("Pair $pairLabel must have no boundary edges",0,report.boundaryEdges)
                assertEquals("Pair $pairLabel must have no non-manifold edges",0,report.nonManifoldEdges)
                assertEquals("Pair $pairLabel must have no winding conflicts",0,report.windingConflicts)
                assertEquals("Pair $pairLabel must preserve the genus-one through-bore",0,result.vertices.size-result.edges.size+result.faces.size)
                testedPairs++
            }
        }
        assertTrue("The tunnel must provide multiple eligible adjacent edge pairs",testedPairs>=8)
        assertTrue("The source tunnel must remain unchanged and closed",MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
    }

    @Test fun everyEligibleThreeEdgeTunnelCornerPreservesClosedThroughBore() {
        val tube=hollowSquareTube()
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
        var testedTriples=0
        tube.vertices.indices.forEach { vertex ->
            val incident=tube.edges.filter { it.a==vertex||it.b==vertex }
            if(incident.size<3) return@forEach
            for(first in 0 until incident.size-2) {
                for(second in first+1 until incident.size-1) {
                    for(third in second+1 until incident.size) {
                        val selected=listOf(incident[first],incident[second],incident[third])
                        val plan=MeshBevelAdjacencyPlanner.plan(tube,selected,0.015f,2)
                            ?: continue
                        val profiles=MeshBevelProfileBuilder.build(tube,plan)
                            ?: throw AssertionError("Three-edge tunnel corner at vertex $vertex must build profiles")
                        val result=MeshBevelTopologyAssembler.build(tube,profiles)
                            ?: throw AssertionError("Three-edge tunnel corner at vertex $vertex must assemble without capping the bore")
                        val report=MeshTopologyIntegrity.inspect(result)
                        assertTrue("Three-edge tunnel corner at vertex $vertex must remain closed: $report",report.isValidClosedSurface)
                        assertEquals(0,report.boundaryEdges)
                        assertEquals(0,report.nonManifoldEdges)
                        assertEquals(0,report.windingConflicts)
                        assertEquals("Three-edge tunnel corner at vertex $vertex must preserve genus one",0,result.vertices.size-result.edges.size+result.faces.size)
                        testedTriples++
                    }
                }
            }
        }
        assertTrue("The hollow tunnel must expose multiple eligible three-edge corners",testedTriples>=8)
        assertTrue("The source tunnel must remain unchanged and closed",MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
    }


    @Test fun oppositeThreeEdgeTunnelCornersPreserveClosedThroughBoreTogether() {
        val tube = hollowSquareTube()
        val original = tube.copy(
            vertices = tube.vertices.toList(),
            edges = tube.edges.toList(),
            faces = tube.faces.toList()
        )
        // Each outer bottom corner has four incident edges: three along
        // the outer shell and one radial edge leading into the annulus.
        // Select only the three true outer-shell edges at each corner.
        val firstCornerEdges = setOf(1, 3, 8)
        val oppositeCornerEdges = setOf(1, 3, 10)
        val selected = tube.edges.filter { edge ->
            (edge.a == 0 && edge.b in firstCornerEdges) ||
                (edge.b == 0 && edge.a in firstCornerEdges) ||
                (edge.a == 2 && edge.b in oppositeCornerEdges) ||
                (edge.b == 2 && edge.a in oppositeCornerEdges)
        }
        assertEquals("Two opposite outer tunnel corners must select six distinct edges", 6, selected.size)

        val plan = MeshBevelAdjacencyPlanner.plan(tube, selected, 0.01f, 2)
            ?: throw AssertionError("Both opposite tunnel corners must produce a bevel plan")
        val profiles = MeshBevelProfileBuilder.build(tube, plan)
            ?: throw AssertionError("Both opposite tunnel corners must build profiles")
        val result = MeshBevelTopologyAssembler.build(tube, profiles)
            ?: throw AssertionError("Both opposite tunnel corners must assemble without capping the bore")

        val report = MeshTopologyIntegrity.inspect(result)
        assertTrue("Simultaneous opposite tunnel-corner bevels must remain closed: $report", report.isValidClosedSurface)
        assertEquals(0, report.boundaryEdges)
        assertEquals(0, report.nonManifoldEdges)
        assertEquals(0, report.windingConflicts)
        assertEquals("The genus-one through-bore must remain open", 0, result.vertices.size - result.edges.size + result.faces.size)
        assertTrue("All output coordinates must be finite", result.vertices.all {
            it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
        })
        assertEquals("The source tunnel must remain unchanged", original, tube)
    }

    @Test fun allEdgeBevelPreservesThroughTunnelWithoutCappingTheBore() {
        val tube=hollowSquareTube()
        assertTrue(tube.isValid())
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
        val plan=MeshBevelAdjacencyPlanner.planAll(tube,0.05f,2)
        assertNotNull("Both outer and inner tunnel edges must be bevel candidates",plan)
        val profiles=MeshBevelProfileBuilder.build(tube,plan!!) 
        assertNotNull("Convex outer and concave inner edge profiles must both be supported",profiles)
        val result=MeshBevelTopologyAssembler.build(tube,profiles!!)
        assertNotNull("Complete bevel rings must stitch around the tunnel opening",result)
        val report=MeshTopologyIntegrity.inspect(result!!)
        assertTrue(report.isValidClosedSurface)
        assertEquals(0,report.boundaryEdges)
        assertEquals(0,report.nonManifoldEdges)
        // A closed genus-one tube has Euler characteristic zero. A cap across
        // either bore would change this topology and is therefore rejected.
        assertEquals(0,result.vertices.size-result.edges.size+result.faces.size)
    }


    @Test fun allFourOuterBottomTunnelCornersPreserveClosedThroughBoreTogether() {
        val tube = hollowSquareTube()
        val original = tube.copy(
            vertices = tube.vertices.toList(),
            edges = tube.edges.toList(),
            faces = tube.faces.toList()
        )
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)

        // Four bottom outer corners share the bottom perimeter edges.
        // Select the four perimeter edges plus four outer vertical edges;
        // exclude radial edges leading into the annulus and all inner-bore edges.
        val bottomOuterVertices = setOf(0, 1, 2, 3)
        val outerTopByBottom = mapOf(0 to 8, 1 to 9, 2 to 10, 3 to 11)
        val selected = tube.edges.filter { edge ->
            (edge.a in bottomOuterVertices && edge.b in bottomOuterVertices) ||
                (outerTopByBottom[edge.a] == edge.b) ||
                (outerTopByBottom[edge.b] == edge.a)
        }
        assertEquals("Four bottom outer corners must select eight outer-shell edges", 8, selected.size)

        val plan = MeshBevelAdjacencyPlanner.plan(tube, selected, 0.005f, 2)
            ?: throw AssertionError("All four bottom outer tunnel corners must produce a bevel plan")
        val profiles = MeshBevelProfileBuilder.build(tube, plan)
            ?: throw AssertionError("All four bottom outer tunnel corners must build profiles")
        val result = MeshBevelTopologyAssembler.build(tube, profiles)
            ?: throw AssertionError("All four bottom outer tunnel corners must assemble without capping the bore")

        val report = MeshTopologyIntegrity.inspect(result)
        assertTrue("Simultaneous four-corner tunnel bevels must remain closed: $report", report.isValidClosedSurface)
        assertEquals(0, report.boundaryEdges)
        assertEquals(0, report.nonManifoldEdges)
        assertEquals(0, report.windingConflicts)
        assertEquals("The genus-one through-bore must remain open", 0, result.vertices.size - result.edges.size + result.faces.size)
        assertTrue("All output coordinates must be finite", result.vertices.all {
            it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
        })
        assertEquals("The source tunnel must remain unchanged", original, tube)
    }


    @Test fun allEightOuterTunnelCornersPreserveClosedThroughBoreTogether() {
        val tube = hollowSquareTube()
        val original = tube.copy(
            vertices = tube.vertices.toList(),
            edges = tube.edges.toList(),
            faces = tube.faces.toList()
        )
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)

        // Select the complete outer shell: bottom ring, top ring, and four
        // vertical edges. Radial annulus edges and inner-bore edges stay unselected.
        val outerVertices = (0..3).toSet() + (8..11).toSet()
        val selected = tube.edges.filter { edge ->
            edge.a in outerVertices && edge.b in outerVertices
        }
        assertEquals("All eight outer corners must select twelve outer-shell edges", 12, selected.size)

        val plan = MeshBevelAdjacencyPlanner.plan(tube, selected, 0.005f, 2)
            ?: throw AssertionError("All eight outer tunnel corners must produce a bevel plan")
        val profiles = MeshBevelProfileBuilder.build(tube, plan)
            ?: throw AssertionError("All eight outer tunnel corners must build profiles")
        val result = MeshBevelTopologyAssembler.build(tube, profiles)
            ?: throw AssertionError("All eight outer tunnel corners must assemble without capping the bore")

        val report = MeshTopologyIntegrity.inspect(result)
        assertTrue("Simultaneous eight-corner tunnel bevels must remain closed: $report", report.isValidClosedSurface)
        assertEquals(0, report.boundaryEdges)
        assertEquals(0, report.nonManifoldEdges)
        assertEquals(0, report.windingConflicts)
        assertEquals("The genus-one through-bore must remain open", 0, result.vertices.size - result.edges.size + result.faces.size)
        assertTrue("All output coordinates must be finite", result.vertices.all {
            it.x.isFinite() && it.y.isFinite() && it.z.isFinite()
        })
        assertEquals("The source tunnel must remain unchanged", original, tube)
    }

}
