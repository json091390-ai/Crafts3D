package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.scene.Vector3

/** Canonical polygon connectivity for supported primitive meshes. */
object MeshTopologyFactory {
    fun create(primitive: PrimitiveMesh): MeshTopology? = when (primitive) {
        PrimitiveMesh.CUBE -> cube()
        PrimitiveMesh.PLANE -> plane()
        else -> null
    }

    private fun plane(): MeshTopology {
        // Match PrimitiveMeshFactory.addPlane(): a single editable quad.
        // The winding faces upward (+Y), consistent with the visible Plane surface.
        val vertices = listOf(
            Vector3(-1f, 0f, -1f),
            Vector3(1f, 0f, -1f),
            Vector3(1f, 0f, 1f),
            Vector3(-1f, 0f, 1f)
        )
        val faces = listOf(MeshFace(listOf(0, 3, 2, 1)))
        val edges = faces.flatMap { face ->
            face.vertices.indices.map { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                MeshEdge(minOf(a, b), maxOf(a, b))
            }
        }.distinctBy { it.a to it.b }
        return MeshTopology(vertices, edges, faces)
    }

    private fun cube(): MeshTopology {
        val vertices = listOf(
            Vector3(-1f,-1f,-1f), Vector3(1f,-1f,-1f),
            Vector3(1f,1f,-1f), Vector3(-1f,1f,-1f),
            Vector3(-1f,-1f,1f), Vector3(1f,-1f,1f),
            Vector3(1f,1f,1f), Vector3(-1f,1f,1f)
        )
        val faces = listOf(
            MeshFace(listOf(0,3,2,1)), MeshFace(listOf(4,5,6,7)),
            MeshFace(listOf(0,4,7,3)), MeshFace(listOf(1,2,6,5)),
            MeshFace(listOf(3,7,6,2)), MeshFace(listOf(0,1,5,4))
        )
        val edges = linkedSetOf<Pair<Int,Int>>()
        faces.forEach { face ->
            face.vertices.indices.forEach { i ->
                val a=face.vertices[i]; val b=face.vertices[(i+1)%face.vertices.size]
                edges += if(a<b) a to b else b to a
            }
        }
        return MeshTopology(vertices, edges.map { MeshEdge(it.first,it.second) }, faces)
    }
}
