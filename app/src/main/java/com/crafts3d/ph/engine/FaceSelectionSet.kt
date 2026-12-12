package com.crafts3d.ph.engine

/**
 * Immutable collection of independently bounded polygon faces selected in Face Mode.
 *
 * Face loops stay separate for correct outline rendering; uniqueVertices is a
 * de-duplicated position list for Gizmo pivots and component transforms.
 */
data class FaceSelectionSet private constructor(
    val objectId: String,
    val faces: List<FloatArray>
) {
    val uniqueVertices: FloatArray
        get() {
            val seen = LinkedHashMap<VertexKey, FloatArray>()
            faces.forEach { face ->
                for (index in face.indices step 3) {
                    val point = floatArrayOf(face[index], face[index + 1], face[index + 2])
                    seen.putIfAbsent(VertexKey.of(point), point)
                }
            }
            return seen.values.flatMap { it.asIterable() }.toFloatArray()
        }

    fun add(face: FloatArray): FaceSelectionSet {
        if (!isValidFace(face)) return this
        val key = faceKey(face)
        if (faces.any { faceKey(it) == key }) return this
        return copy(faces = faces.map { it.copyOf() } + face.copyOf())
    }

    fun contains(face: FloatArray): Boolean =
        isValidFace(face) && faces.any { faceKey(it) == faceKey(face) }

    companion object {
        fun empty(objectId: String): FaceSelectionSet = FaceSelectionSet(objectId, emptyList())

        fun of(objectId: String, faces: Iterable<FloatArray>): FaceSelectionSet {
            var result = empty(objectId)
            faces.forEach { result = result.add(it) }
            return result
        }

        private fun isValidFace(face: FloatArray): Boolean =
            face.size >= 9 && face.size % 3 == 0 && face.all { it.isFinite() }

        private fun faceKey(face: FloatArray): List<VertexKey> =
            (face.indices step 3).map { VertexKey.of(floatArrayOf(face[it], face[it + 1], face[it + 2])) }.sorted()

        private data class VertexKey(val x: Long, val y: Long, val z: Long) : Comparable<VertexKey> {
            override fun compareTo(other: VertexKey): Int =
                compareValuesBy(this, other, VertexKey::x, VertexKey::y, VertexKey::z)

            companion object {
                fun of(point: FloatArray) = VertexKey(
                    kotlin.math.round(point[0] * 100_000f).toLong(),
                    kotlin.math.round(point[1] * 100_000f).toLong(),
                    kotlin.math.round(point[2] * 100_000f).toLong()
                )
            }
        }
    }
}
