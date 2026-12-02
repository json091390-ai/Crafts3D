package com.crafts3d.ph.engine

import kotlin.math.sqrt

/** Extracts visible hard/boundary edges from a non-indexed triangle list.
 * Coplanar triangle diagonals are suppressed; shared sharp edges are retained.
 */
object MeshEdgeExtractor {
    private data class PointKey(val x: Int, val y: Int, val z: Int)
    private data class EdgeKey(val a: PointKey, val b: PointKey)
    private data class EdgeUse(val a: FloatArray, val b: FloatArray, val normal: FloatArray)

    fun extract(triangles: FloatArray, coplanarDotThreshold: Float = 0.9995f): FloatArray? {
        if (triangles.size < 9 || triangles.size % 9 != 0 ||
            triangles.any { !it.isFinite() } || !coplanarDotThreshold.isFinite()
        ) return null
        fun point(i: Int) = floatArrayOf(triangles[i], triangles[i + 1], triangles[i + 2])
        fun key(p: FloatArray) = PointKey(
            kotlin.math.round(p[0] * 100000f).toInt(),
            kotlin.math.round(p[1] * 100000f).toInt(),
            kotlin.math.round(p[2] * 100000f).toInt()
        )
        fun edgeKey(a: FloatArray, b: FloatArray): EdgeKey {
            val ka = key(a); val kb = key(b)
            return if (compareValuesBy(ka, kb, PointKey::x, PointKey::y, PointKey::z) <= 0)
                EdgeKey(ka, kb) else EdgeKey(kb, ka)
        }
        fun normal(a: FloatArray, b: FloatArray, c: FloatArray): FloatArray {
            val ux=b[0]-a[0]; val uy=b[1]-a[1]; val uz=b[2]-a[2]
            val vx=c[0]-a[0]; val vy=c[1]-a[1]; val vz=c[2]-a[2]
            val n=floatArrayOf(uy*vz-uz*vy, uz*vx-ux*vz, ux*vy-uy*vx)
            val length=sqrt(n.sumOf { (it*it).toDouble() }).toFloat()
            if (length > 0f) for (i in n.indices) n[i] /= length
            return n
        }
        val uses = linkedMapOf<EdgeKey, MutableList<EdgeUse>>()
        for (i in triangles.indices step 9) {
            val a=point(i); val b=point(i+3); val c=point(i+6)
            val n=normal(a,b,c)
            for ((p,q) in listOf(a to b, b to c, c to a)) {
                uses.getOrPut(edgeKey(p,q)) { mutableListOf() }.add(EdgeUse(p,q,n))
            }
        }
        val output=ArrayList<Float>()
        uses.values.forEach { adjacent ->
            val visible = adjacent.size == 1 || adjacent.any { first ->
                adjacent.any { other ->
                    first !== other && (
                        first.normal[0]*other.normal[0] +
                        first.normal[1]*other.normal[1] +
                        first.normal[2]*other.normal[2]
                    ) < coplanarDotThreshold
                )
            }
            if (visible) {
                val e=adjacent.first()
                for (v in e.a) output += v
                for (v in e.b) output += v
            }
        }
        return output.toFloatArray()
    }
}
