package com.crafts3d.ph.scene

import java.util.UUID

/**
 * Stable identity and user-facing name for one Crafts3D project.
 * The UUID is the identity; the project name may be changed independently.
 */
data class ProjectIdentity(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Untitled Project"
) {
    companion object {
        fun create(name: String = "Untitled Project"): ProjectIdentity =
            ProjectIdentity(name = name.trim().ifEmpty { "Untitled Project" })
    }
}
