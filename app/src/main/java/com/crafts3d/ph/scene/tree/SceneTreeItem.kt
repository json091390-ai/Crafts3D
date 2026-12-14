package com.crafts3d.ph.scene.tree

data class SceneTreeItem(
    val id: String,
    val name: String,
    val typeLabel: String,
    val parentId: String?,
    val visible: Boolean,
    val locked: Boolean,
    val selected: Boolean,
    val depth: Int,
    val hasChildren: Boolean,
    val ancestorContinues: List<Boolean>,
    val isLastSibling: Boolean,
    val activeCamera: Boolean = false,
    val isLight: Boolean = false,
    val isRigElement: Boolean = false
)
