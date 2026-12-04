package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt

class MeshBevelProfileBuilderTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private fun distance(a: Vector3, b: Vector3): Float {
        val x=a.x-b.x; val y=a.y-b.y; val z=a.z-b.z
        return sqrt(x*x+y*y+z*z)
    }
    private fun normal(points: List<Vector3>): Vector3 {
        var x=0f; var y=0f; var z=0f
        points.indices.forEach { i ->
            val a=points[i]; val b=points[(i+1)%points.size]
            x+=(a.y-b.y)*(a.z+b.z); y+=(a.z-b.z)*(a.x+b.x); z+=(a.x-b.x)*(a.y+b.y)
        }
        val length=sqrt(x*x+y*y+z*z)
        return Vector3(x/length,y/length,z/length)
    }
    private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
    private fun planeDistance(point: Vector3, origin: Vector3, n: Vector3)=
        kotlin.math.abs((point.x-origin.x)*n.x+(point.y-origin.y)*n.y+(point.z-origin.z)*n.z)

    @Test fun buildsOneProfileAtEachEndpointForEverySegment() {
        val radius=0.1f
        val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),radius,4)!!
        val profile=MeshBevelProfileBuilder.build(cube,plan)!!.single()
        assertEquals(5,profile.pointsAtA.size); assertEquals(5,profile.pointsAtB.size)
        val f1=cube.faces[profile.firstFaceIndex]; val f2=cube.faces[profile.secondFaceIndex]
        val n1=normal(f1.vertices.map { cube.vertices[it] }); val n2=normal(f2.vertices.map { cube.vertices[it] })
        assertEquals(radius,planeDistance(profile.pointsAtA.first(),cube.vertices[f1.vertices.first()],n1),0.0001f)
        assertEquals(radius,planeDistance(profile.pointsAtA.last(),cube.vertices[f2.vertices.first()],n2),0.0001f)
        assertTrue(distance(cube.vertices[profile.edge.a],profile.pointsAtA.first())>radius)
    }

    @Test fun everyProfileSampleLiesOnTheSameCircularCrossSection() {
        val radius=0.12f
        val plan=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),radius,6)!!
        val profile=MeshBevelProfileBuilder.build(cube,plan)!!.single()
        val f1=cube.faces[profile.firstFaceIndex]; val f2=cube.faces[profile.secondFaceIndex]
        val n1=normal(f1.vertices.map { cube.vertices[it] }); val n2=normal(f2.vertices.map { cube.vertices[it] })
        val d=1f+dot(n1,n2); val origin=cube.vertices[profile.edge.a]
        val center=Vector3(origin.x-radius*(n1.x+n2.x)/d,origin.y-radius*(n1.y+n2.y)/d,origin.z-radius*(n1.z+n2.z)/d)
        profile.pointsAtA.forEach { assertEquals(radius,distance(it,center),0.0001f) }
    }

    @Test fun planAllBuildsAProfileForEveryCubeEdge() {
        val plan=MeshBevelAdjacencyPlanner.planAll(cube,0.1f,3)!!
        val profiles=MeshBevelProfileBuilder.build(cube,plan)
        assertNotNull(profiles); assertEquals(cube.edges.size,profiles!!.size)
    }

    @Test fun rejectsEmptyOrInvalidPlanWithoutPartialProfiles() {
        val valid=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),0.1f,3)!!
        assertNull(MeshBevelProfileBuilder.build(cube,valid.copy(edges=emptyList())))
        assertNull(MeshBevelProfileBuilder.build(cube,valid.copy(segments=0)))
        assertNull(MeshBevelProfileBuilder.build(cube,valid.copy(requestedRadius=Float.NaN)))
    }

    @Test fun rejectsPlanWithForgedAdjacentFaceIndices() {
        val valid=MeshBevelAdjacencyPlanner.plan(cube,listOf(cube.edges.first()),0.1f,3)!!
        val edgePlan=valid.edges.single()
        val wrongFace=cube.faces.indices.first {
            it!=edgePlan.firstFaceIndex && it!=edgePlan.secondFaceIndex
        }
        val forged=valid.copy(edges=listOf(edgePlan.copy(secondFaceIndex=wrongFace)))
        assertNull(MeshBevelProfileBuilder.build(cube,forged))
    }

    @Test fun doesNotMutateSourceTopology() {
        val vertices=cube.vertices.toList(); val edges=cube.edges.toList(); val faces=cube.faces.toList()
        MeshBevelProfileBuilder.build(cube,MeshBevelAdjacencyPlanner.planAll(cube,0.1f,4)!!)
        assertEquals(vertices,cube.vertices); assertEquals(edges,cube.edges); assertEquals(faces,cube.faces)
    }
}