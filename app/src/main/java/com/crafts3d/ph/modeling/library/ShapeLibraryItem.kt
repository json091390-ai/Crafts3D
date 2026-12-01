package com.crafts3d.ph.modeling.library

import com.crafts3d.ph.scene.PrimitiveMesh

data class ShapeLibraryItem(
    val primitive: PrimitiveMesh,
    val title: String,
    val symbol: String,
    val description: String
)

object ShapeLibraryCatalog {
    val items = listOf(
        ShapeLibraryItem(PrimitiveMesh.CUBE, "Cube", "□", "Six-sided box"),
        ShapeLibraryItem(PrimitiveMesh.SPHERE, "Sphere", "●", "Round surface"),
        ShapeLibraryItem(PrimitiveMesh.CYLINDER, "Cylinder", "▯", "Circular top and base"),
        ShapeLibraryItem(PrimitiveMesh.PLANE, "Plane", "▱", "Flat surface"),
        ShapeLibraryItem(PrimitiveMesh.CONE, "Cone", "△", "Circular base and point")
    )
}
