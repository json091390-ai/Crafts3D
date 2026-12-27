package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * FABRIK solver for a single parent-child chain. The ROOT remains anchored;
 * intermediate joints and the END joint are repositioned to reach the IK handle.
 */
object ManualRigSolver {
    data class Result(val rig: ManualRig, val reachedTarget: Boolean, val iterations: Int)

    fun solve(rig: ManualRig, handleId: String, maxIterations: Int = 24, tolerance: Float = 0.001f): Result? {
        if (!rig.isValid()) return null
        val handle = rig.ikHandles.firstOrNull { it.id == handleId } ?: return null
        return solveToTarget(rig, handle.targetJointId, handle.position, maxIterations, tolerance)
    }

    /**
     * Solves the root-to-joint chain toward an arbitrary world-space target.
     * Used by independent Bone Handles without creating or conflating an IK Handle.
     * The selected ancestry chain is solved while movable sibling branches inherit the
     * nearest chain joint's rigid transform. Locked branches remain fixed. The root
     * anchor and every chain segment length are preserved.
     */
    fun solveToTarget(
        rig: ManualRig,
        targetJointId: String,
        target: Vector3,
        maxIterations: Int = 24,
        tolerance: Float = 0.001f
    ): Result? {
        if (!rig.isValid() || !target.x.isFinite() || !target.y.isFinite() ||
            !target.z.isFinite() || maxIterations <= 0 || !tolerance.isFinite() || tolerance <= 0f
        ) return null
        val byId = rig.joints.associateBy { it.id }
        val end = byId[targetJointId] ?: return null
        val ancestryChain = mutableListOf<RigJoint>()
        var current: RigJoint? = end
        while (current != null) {
            ancestryChain.add(current)
            current = current.parentJointId?.let(byId::get)
        }
        ancestryChain.reverse()
        if (ancestryChain.size < 2 || ancestryChain.first().role != RigJointRole.ROOT) return null
        // A locked joint is an immovable anchor, not a reason to disable the
        // entire descendant chain. Solve only the movable suffix after the
        // last locked joint. A locked target itself remains non-editable.
        if (ancestryChain.last().locked) return null
        // A limb must not pull the torso or the opposite limbs when its handle
        // moves. The nearest branching ancestor is the limb's structural anchor:
        // sibling branches (neck, opposite arm, legs, etc.) remain fixed while
        // only the selected branch below that joint is solved. Explicitly locked
        // joints still take precedence when they occur farther down the chain.
        val childCounts = rig.joints.mapNotNull { it.parentJointId }
            .groupingBy { it }.eachCount()
        // The rig root remains the permanent IK anchor even when control-driven
        // solving ignores per-bone locks. Starting at index 0 also avoids a negative
        // drop index when the chain has no branching ancestor.
        val lockedAnchorIndex = ancestryChain.indexOfLast { it.locked }
        val branchingAnchorIndex = ancestryChain.dropLast(1)
            .indexOfLast { (childCounts[it.id] ?: 0) > 1 }
        // Manual rigs use their root as the movable-chain anchor even though
        // roots are locked by default. Imported rigs carry immutable bind matrices:
        // when an imported pelvis is also the branching anchor, pin the first
        // child socket (hip/shoulder) so FABRIK cannot slide that socket.
        // Explicit locks deeper in the selected chain always remain hard anchors.
        val branchingJoint = ancestryChain.getOrNull(branchingAnchorIndex)
        val importedLockedBranch = branchingAnchorIndex >= 0 &&
            lockedAnchorIndex == branchingAnchorIndex &&
            branchingJoint?.bindWorldMatrix?.size == 16
        // Select the structural branch anchor independently of locks on the
        // proximal connector bones. Those connectors are pinned by the limb
        // topology during this solve whether their editor Lock toggle is on
        // or off; allowing the toggle to change the chain root caused the
        // thigh/knee result to differ between the two states.
        val baseAnchorIndex = when {
            importedLockedBranch -> branchingAnchorIndex + 1
            branchingAnchorIndex >= 0 -> branchingAnchorIndex
            else -> 0
        }
        val candidateChain = ancestryChain.drop(baseAnchorIndex)
        if (candidateChain.size < 2) return null
        val candidateBendIndex = if (candidateChain.size >= 3) {
            findBendJointIndex(candidateChain)
        } else -1
        val hasImportedBindPose = candidateChain.any { it.bindWorldMatrix.size == 16 }
        // Imported skeletons have an immutable bind pose, so their proximal
        // hip/shoulder connector hierarchy can be kept outside the solved chain
        // while the anatomical thigh/upper-arm remains the fixed limb anchor.
        // Manually-authored rigs have no bind-pose topology to identify imported
        // connector sockets reliably; preserve their established movable limb-root
        // behavior instead of pinning the shoulder/thigh and breaking arm/leg IK.
        // Lock flags remain authoritative for explicit locks deeper in either chain.
        val importedStructuralOffset = if (hasImportedBindPose) 1 else 2
        val minimumBendIndex = if (hasImportedBindPose) 1 else 2
        val structuralAnchorIndex = if (candidateBendIndex >= minimumBendIndex &&
            (hasImportedBindPose || hasAnatomicalHingeName(candidateChain[candidateBendIndex]))
        ) {
            baseAnchorIndex + candidateBendIndex - importedStructuralOffset
        } else {
            baseAnchorIndex
        }
        val solveStartIndex = maxOf(
            baseAnchorIndex,
            structuralAnchorIndex,
            lockedAnchorIndex.takeIf { it >= structuralAnchorIndex } ?: structuralAnchorIndex
        )
        val chain = ancestryChain.drop(solveStartIndex)
        if (chain.size < 2) return null
        val points = chain.map { it.position }.toMutableList()
        // Imported joints retain immutable bind-pose world transforms. A previous
        // handle drag may leave the live joint positions badly distorted, so using
        // their current distances here would permanently bake the distortion into
        // the next solve (and can reverse the apparent knee/elbow proportions).
        // Restore each segment's authored length from bind pose when both endpoints
        // provide valid bind transforms; manually-authored joints keep live lengths.
        val lengths = (0 until points.lastIndex).map { index ->
            val bindStart = bindWorldPosition(chain[index])
            val bindEnd = bindWorldPosition(chain[index + 1])
            if (bindStart != null && bindEnd != null) {
                distance(bindStart, bindEnd)
            } else {
                distance(points[index], points[index + 1])
            }
        }
        if (lengths.any { !it.isFinite() || it <= 1e-6f }) return null
        val root = points.first()
        val totalLength = lengths.sum()
        // Keep a tiny reserve at full extension. This avoids the singular,
        // perfectly-straight pose where a small handle movement can flip the elbow.
        val reachMargin = maxOf(1e-4f, totalLength * 0.0025f)
        val maximumStableReach = (totalLength - reachMargin).coerceAtLeast(totalLength * 0.99f)
        val requestedDistance = distance(root, target)
        val directionToTarget = normalized(subtract(target, root)) ?: return null
        val solveTarget = if (requestedDistance >= maximumStableReach) {
            add(root, scale(directionToTarget, maximumStableReach))
        } else target

        var iterations = 0
        while (iterations < maxIterations && distance(points.last(), solveTarget) > tolerance) {
            points[points.lastIndex] = solveTarget
            for (i in points.lastIndex - 1 downTo 0) {
                val direction = normalized(subtract(points[i], points[i + 1])) ?: return null
                points[i] = add(points[i + 1], scale(direction, lengths[i]))
            }
            points[0] = root
            for (i in 0 until points.lastIndex) {
                val direction = normalized(subtract(points[i + 1], points[i])) ?: return null
                points[i + 1] = add(points[i], scale(direction, lengths[i]))
            }
            iterations++
        }

        // A pole target is matched to the chain endpoint. For the common
        // two-bone limb (root -> elbow -> wrist), place the elbow on the pole
        // side of the root/end axis using the law of cosines. This preserves
        // both segment lengths exactly and avoids FABRIK's arbitrary bend plane.
        if (chain.size >= 3) {
            // Imported humanoid rigs often continue past the ankle/hand into foot,
            // toe, finger, twist, or helper joints. The previous lastIndex - 1
            // assumption could therefore treat an ankle/toe helper as the knee,
            // producing a spider-like leg when the Foot Bone Handle moved.
            // Prefer an explicitly named anatomical bend joint and solve its
            // immediate two-bone segment (thigh -> knee -> ankle). Keep the
            // generic last-intermediate fallback for unnamed/non-humanoid chains.
            val bendIndex = findBendJointIndex(chain)
            val distalIndex = bendIndex + 1
            val pole = rig.poleTargets.lastOrNull { it.targetJointId == targetJointId }
            // Imported rigs carry an immutable bind-pose world matrix for each
            // joint. Use those positions as the bend-plane reference on every drag
            // frame; never derive the "rest" plane from the already-solved pose.
            // For manually-authored rigs without bind matrices, retain the current
            // authored pose as the best available reference.
            val restRoot = bindWorldPosition(chain[bendIndex - 1]) ?: chain[bendIndex - 1].position
            val restKnee = bindWorldPosition(chain[bendIndex]) ?: chain[bendIndex].position
            val restEnd = bindWorldPosition(chain[distalIndex]) ?: chain[distalIndex].position
            val polePosition = pole?.position ?: restKnee
            // A limb joint's own local axes are not a reliable definition of the
            // character's forward direction: exporters may orient knee/elbow bones
            // along the limb, mirror them, or preserve arbitrary roll. When the
            // authored hinge is straight (no positional bend to preserve), use the
            // nearest torso/branch anchor's immutable bind orientation instead.
            // Both legs therefore share the character-facing axis, while an existing
            // non-straight bind pose still supplies its own per-limb bend direction.
            // Keep the character-facing reference tied to the original
            // torso/branch anchor, not the newly pinned thigh/upper-arm root.
            val branchAnchor = ancestryChain.getOrNull(baseAnchorIndex - 1)
            val forwardReferenceMatrix = branchAnchor?.bindWorldMatrix
                ?.takeIf { it.size == 16 && it.all { value -> value.isFinite() } }
                ?: chain.first().bindWorldMatrix.takeIf { it.size == 16 && it.all { value -> value.isFinite() } }
                ?: chain[bendIndex].bindWorldMatrix
            if (distalIndex <= points.lastIndex &&
                polePosition.x.isFinite() && polePosition.y.isFinite() && polePosition.z.isFinite()
            ) {
                applyTwoBonePole(
                    points,
                    bendIndex - 1,
                    bendIndex,
                    distalIndex,
                    lengths[bendIndex - 1],
                    lengths[bendIndex],
                    polePosition,
                    restRoot,
                    restEnd,
                    forwardReferenceMatrix
                )
            }
        }

        val branchHingeIndex = if (chain.size >= 3) findBendJointIndex(chain) else chain.lastIndex - 1
        val updated = replaceChain(rig, chain, points, branchHingeIndex) ?: return null
        return Result(updated, requestedDistance < maximumStableReach &&
            distance(points.last(), target) <= tolerance, iterations)
    }

    /**
     * Finds the anatomical hinge in a humanoid ancestry chain. glTF assets use
     * several naming conventions (Knee, LeftLeg, LowerLeg, Calf, Shin, Elbow,
     * ForeArm); matching is deliberately conservative so UpperLeg/Thigh and
     * Foot/Toe helpers are never mistaken for the knee.
     */
    private fun findBendJointIndex(chain: List<RigJoint>): Int {
        fun normalizedName(joint: RigJoint): String =
            joint.name.lowercase().filter { it.isLetterOrDigit() }

        val interior = 1 until chain.lastIndex
        val knee = interior.firstOrNull { index ->
            val name = normalizedName(chain[index])
            name.contains("knee") || name.contains("calf") || name.contains("shin") ||
                name.contains("lowerleg") || name == "leg" || name.endsWith("leg") &&
                !name.contains("upperleg") && !name.contains("upleg")
        }
        if (knee != null) return knee

        val elbow = interior.firstOrNull { index ->
            val name = normalizedName(chain[index])
            name.contains("elbow") || name.contains("forearm") || name.contains("lowerarm")
        }
        if (elbow != null) return elbow

        // Some imported humanoid assets (including Bip001-style rigs) use only
        // numbered node names. In those chains, do not assume the last interior
        // joint is the knee: the ancestry may continue through ankle, foot and toe
        // helpers. The anatomical hinge is normally the joint bounded by the two
        // longest adjacent limb segments. Maximize the shorter adjacent length so
        // short ankle/foot/toe links cannot steal the knee slot.
        // Classify the hinge from immutable imported bind-pose positions when
        // available. Current animated positions can be badly distorted by an
        // earlier handle drag; using them here can make an ankle/foot helper look
        // like the knee on the next drag. Manually-authored rigs without bind
        // matrices continue to use their authored current positions.
        return interior.maxByOrNull { index ->
            val previous = bindWorldPosition(chain[index - 1]) ?: chain[index - 1].position
            val candidate = bindWorldPosition(chain[index]) ?: chain[index].position
            val next = bindWorldPosition(chain[index + 1]) ?: chain[index + 1].position
            minOf(distance(previous, candidate), distance(candidate, next))
        } ?: chain.lastIndex - 1
    }

    /** True only for explicit anatomical hinge names; helper/connector bones are not hinges. */
    private fun hasAnatomicalHingeName(joint: RigJoint): Boolean {
        val name = joint.name.lowercase().filter { it.isLetterOrDigit() }
        return name.contains("knee") || name.contains("calf") || name.contains("shin") ||
            name.contains("lowerleg") || name == "leg" || name.endsWith("leg") &&
            !name.contains("upperleg") && !name.contains("upleg") ||
            name.contains("elbow") || name.contains("forearm") || name.contains("lowerarm")
    }

    /** Extracts the translation of an imported bind-pose world matrix. */
    private fun bindWorldPosition(joint: RigJoint): Vector3? {
        val matrix = joint.bindWorldMatrix
        if (matrix.size != 16 || matrix.any { !it.isFinite() }) return null
        val position = Vector3(matrix[12], matrix[13], matrix[14])
        return position.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
    }

    /**
     * Finds a stable forward direction when the bind-pose knee is exactly
     * collinear with the thigh/ankle axis. glTF bind matrices are column-major;
     * their +Z basis is preferred, followed by +X and +Y if an axis is parallel
     * to the limb. The final world +Z fallback preserves the editor convention
     * for manually-authored rigs that have no imported orientation matrix.
     */
    private fun preferredBindForward(restAxis: Vector3, bindWorldMatrix: List<Float>): Vector3? {
        // Do not use the raw matrix columns directly. Imported bind-world matrices
        // can contain non-uniform scale, reflection, and shear from rotated children
        // beneath scaled parents. A raw +Z column can then point to the wrong side
        // even though the character root's actual facing orientation is unchanged.
        // Rebuild a right-handed orthonormal basis (the same QR convention used by
        // ImportedGltfManualRigAdapter) before selecting the character-forward axis.
        val basis = if (bindWorldMatrix.size == 16 && bindWorldMatrix.all { it.isFinite() }) {
            val x = normalized(Vector3(bindWorldMatrix[0], bindWorldMatrix[1], bindWorldMatrix[2]))
            val yRaw = Vector3(bindWorldMatrix[4], bindWorldMatrix[5], bindWorldMatrix[6])
            val y = x?.let { normalized(subtract(yRaw, scale(it, dot(yRaw, it)))) }
            val z = if (x != null && y != null) normalized(cross(x, y)) else null
            if (x != null && y != null && z != null) listOf(z, x, y) else emptyList()
        } else {
            emptyList()
        }
        val candidates = basis + listOf(
            Vector3(0f, 0f, 1f),
            Vector3(1f, 0f, 0f),
            Vector3(0f, 1f, 0f)
        )
        return candidates.firstNotNullOfOrNull { candidate ->
            normalized(subtract(candidate, scale(restAxis, dot(candidate, restAxis))))
        }
    }

    /**
     * Selects the elbow bend plane for a two-segment limb. The pole controls
     * direction only; the law-of-cosines construction keeps both bone lengths.
     */
    private fun applyTwoBonePole(
        points: MutableList<Vector3>,
        rootIndex: Int,
        elbowIndex: Int,
        endIndex: Int,
        firstLength: Float,
        secondLength: Float,
        polePosition: Vector3,
        restRoot: Vector3,
        restEnd: Vector3,
        bendBindWorldMatrix: List<Float>
    ) {
        val root = points[rootIndex]
        val end = points[endIndex]
        val axisVector = subtract(end, root)
        val endDistance = distance(root, end)
        val axis = normalized(axisVector) ?: return
        if (endDistance <= 1e-6f) return
        val along = ((firstLength * firstLength - secondLength * secondLength +
            endDistance * endDistance) / (2f * endDistance)).coerceIn(0f, firstLength)
        val radius = sqrt((firstLength * firstLength - along * along).coerceAtLeast(0f))
        if (radius <= 1e-6f) return

        // Derive the preferred bend side from the authored rest pose, not from
        // the FABRIK-updated root/end axis. The latter can rotate as the handle
        // moves sideways and make the projected pole cross to the opposite side.
        val restAxis = normalized(subtract(restEnd, restRoot)) ?: return
        val restOffset = subtract(polePosition, restRoot)
        val restProjection = subtract(restOffset, scale(restAxis, dot(restOffset, restAxis)))
        // A perfectly straight imported leg has no positional knee offset from
        // which to infer a bend side. In that singular bind pose, use the knee
        // joint's imported local-forward basis (transformed into world space).
        // This keeps the fallback aligned when the character itself is rotated,
        // instead of silently accepting FABRIK's arbitrary bend plane.
        val restDirection = normalized(restProjection)
            ?: preferredBindForward(restAxis, bendBindWorldMatrix)
            ?: return

        // Carry the authored bend direction with the limb as its target moves.
        // This prevents a knee from switching to the opposite side during a large
        // Bone Control Handle drag, while preserving each leg's own bind-pose bend.
        val poleDirection = transportBendDirection(restAxis, axis, restDirection)
            ?: return
        points[elbowIndex] = add(add(root, scale(axis, along)), scale(poleDirection, radius))
    }

    /**
     * Transports the bind-pose knee/elbow bend vector from the rest limb axis
     * to the current limb axis using a shortest-arc rotation. The antiparallel
     * case uses the authored bend-plane normal instead of an arbitrary world axis.
     */
    private fun transportBendDirection(
        restAxis: Vector3,
        currentAxis: Vector3,
        restDirection: Vector3
    ): Vector3? {
        val alignment = dot(restAxis, currentAxis).coerceIn(-1f, 1f)
        val rotation = if (alignment < -0.9995f) {
            val bendPlaneNormal = normalized(cross(restAxis, restDirection)) ?: return null
            floatArrayOf(
                bendPlaneNormal.x,
                bendPlaneNormal.y,
                bendPlaneNormal.z,
                0f
            )
        } else {
            shortestArcQuaternion(restAxis, currentAxis) ?: return null
        }
        val transported = rotateVector(restDirection, rotation)
        val perpendicular = subtract(
            transported,
            scale(currentAxis, dot(transported, currentAxis))
        )
        return normalized(perpendicular) ?: normalized(transported)
    }

    private fun replaceChain(
        rig: ManualRig,
        chain: List<RigJoint>,
        points: List<Vector3>,
        hingeIndex: Int
    ): ManualRig? {
        val solvedPositions = chain.indices.associate { chain[it].id to points[it] }
        val originalById = rig.joints.associateBy { it.id }
        val chainIndexById = chain.indices.associateBy { chain[it].id }

        // Each movable joint owns the orientation of its child branch. Interior
        // joints follow their outgoing segment; the selected end joint follows its
        // incoming segment so attached hands/fingers rotate with the forearm.
        // The locked anchor at index 0 is never rotated.
        val rotationDeltaByChainIndex = mutableMapOf<Int, FloatArray>()
        for (index in 1..chain.lastIndex) {
            val joint = chain[index]
            if (!joint.locked) {
                val segmentStart = if (index == chain.lastIndex) index - 1 else index
                val segmentEnd = segmentStart + 1
                rotationDeltaByChainIndex[index] = shortestArcQuaternion(
                    subtract(chain[segmentEnd].position, chain[segmentStart].position),
                    subtract(points[segmentEnd], points[segmentStart])
                ) ?: continue
            }
        }

        // Propagate a chain joint's rigid rotation through its movable side branches.
        // A locked joint is a hard boundary: it and all descendants remain untouched.
        val updatedJoints = rig.joints.map { joint ->
            // A locked joint is an absolute world-space anchor, even if a future
            // chain-selection change accidentally includes it in solvedPositions.
            // Keep the complete joint record intact (pose and imported bind matrices);
            // the skinning evaluator will therefore continue using the same bind data.
            if (joint.locked) {
                joint
            } else {
                val solvedPosition = solvedPositions[joint.id]
                if (solvedPosition != null) {
                val index = chainIndexById[joint.id]
                val delta = index?.let(rotationDeltaByChainIndex::get)
                val rotation = if (delta != null && !joint.locked) {
                    applyWorldRotation(joint.rotation, delta)
                } else joint.rotation
                joint.copy(position = solvedPosition, rotation = rotation)
            } else if (joint.locked) {
                joint
            } else {
                var ancestor = joint.parentJointId?.let(originalById::get)
                var nearestChainIndex: Int? = null
                var blockedByLockedAncestor = false
                val visited = mutableSetOf<String>()
                while (ancestor != null && visited.add(ancestor.id)) {
                    if (ancestor.locked) {
                        blockedByLockedAncestor = true
                        break
                    }
                    nearestChainIndex = chainIndexById[ancestor.id]
                    if (nearestChainIndex != null) break
                    ancestor = ancestor.parentJointId?.let(originalById::get)
                }
                val index = nearestChainIndex
                if (blockedByLockedAncestor || index == null) joint else {
                    val restPivot = chain[index].position
                    val solvedPivot = points[index]
                    val translation = subtract(solvedPivot, restPivot)
                    val delta = rotationDeltaByChainIndex[index]
                    // Proximal/hinge side branches (for example shoulder, WIP,
                    // clavicle or helper connectors) must follow their parent joint's
                    // translation without inheriting the limb's bend rotation. Applying
                    // the full distal rotation here can swing an unlocked connector
                    // away from its authored hierarchy and visually dislocate it.
                    // Only branches attached beyond the detected anatomical hinge
                    // inherit the rigid segment rotation (e.g. fingers/toes).
                    if (index <= hingeIndex || delta == null) {
                        joint.copy(position = add(joint.position, translation))
                    } else {
                        val offset = subtract(joint.position, restPivot)
                        joint.copy(
                            position = add(solvedPivot, rotateVector(offset, delta)),
                            rotation = applyWorldRotation(joint.rotation, delta)
                        )
                    }
                }
            }
            }
        }
        return rig.copy(joints = updatedJoints).takeIf { it.isValid() }
    }

    
    /** Returns the shortest world-space rotation carrying one segment direction to another. */
    private fun shortestArcQuaternion(fromDirection: Vector3, toDirection: Vector3): FloatArray? {
        val from = normalized(fromDirection) ?: return null
        val to = normalized(toDirection) ?: return null
        val cosine = dot(from, to).coerceIn(-1f, 1f)
        if (cosine > 0.999999f) return floatArrayOf(0f, 0f, 0f, 1f)
        val axis = if (cosine < -0.999999f) {
            normalized(cross(from, if (kotlin.math.abs(from.x) < 0.8f)
                Vector3(1f, 0f, 0f) else Vector3(0f, 1f, 0f))) ?: return null
        } else normalized(cross(from, to)) ?: return null
        val halfAngle = kotlin.math.acos(cosine) * 0.5f
        val sine = kotlin.math.sin(halfAngle)
        return floatArrayOf(axis.x * sine, axis.y * sine, axis.z * sine, kotlin.math.cos(halfAngle))
    }

    private fun applyWorldRotation(eulerDegrees: Vector3, delta: FloatArray): Vector3 =
        quaternionToEulerDegrees(normalizeQuaternion(multiplyQuaternion(delta, eulerDegreesToQuaternion(eulerDegrees))))

    private fun rotateVector(vector: Vector3, q: FloatArray): Vector3 {
        val u = Vector3(q[0], q[1], q[2])
        val uv = dot(u, vector)
        val uu = dot(u, u)
        val cross = cross(u, vector)
        val w = q[3]
        return Vector3(
            2f * uv * u.x + (w * w - uu) * vector.x + 2f * w * cross.x,
            2f * uv * u.y + (w * w - uu) * vector.y + 2f * w * cross.y,
            2f * uv * u.z + (w * w - uu) * vector.z + 2f * w * cross.z
        )
    }

    private fun eulerDegreesToQuaternion(rotation: Vector3): FloatArray {
        val hx = Math.toRadians(rotation.x.toDouble()).toFloat() * 0.5f
        val hy = Math.toRadians(rotation.y.toDouble()).toFloat() * 0.5f
        val hz = Math.toRadians(rotation.z.toDouble()).toFloat() * 0.5f
        val sx = kotlin.math.sin(hx); val cx = kotlin.math.cos(hx)
        val sy = kotlin.math.sin(hy); val cy = kotlin.math.cos(hy)
        val sz = kotlin.math.sin(hz); val cz = kotlin.math.cos(hz)
        return floatArrayOf(
            sx * cy * cz - cx * sy * sz,
            cx * sy * cz + sx * cy * sz,
            cx * cy * sz - sx * sy * cz,
            cx * cy * cz + sx * sy * sz
        )
    }

    private fun multiplyQuaternion(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
    )

    private fun normalizeQuaternion(q: FloatArray): FloatArray {
        val length = sqrt(q.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        if (!length.isFinite() || length <= 1e-8f) return floatArrayOf(0f, 0f, 0f, 1f)
        return FloatArray(4) { q[it] / length }
    }

    private fun quaternionToEulerDegrees(q: FloatArray): Vector3 {
        val x = q[0]; val y = q[1]; val z = q[2]; val w = q[3]
        val sinr = 2f * (w * x + y * z)
        val cosr = 1f - 2f * (x * x + y * y)
        val sinp = 2f * (w * y - z * x)
        val siny = 2f * (w * z + x * y)
        val cosy = 1f - 2f * (y * y + z * z)
        return Vector3(
            Math.toDegrees(kotlin.math.atan2(sinr, cosr).toDouble()).toFloat(),
            Math.toDegrees(kotlin.math.asin(sinp.coerceIn(-1f, 1f).toDouble())).toFloat(),
            Math.toDegrees(kotlin.math.atan2(siny, cosy).toDouble()).toFloat()
        )
    }

    private fun dot(a: Vector3, b: Vector3) = a.x*b.x + a.y*b.y + a.z*b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y*b.z - a.z*b.y, a.z*b.x - a.x*b.z, a.x*b.y - a.y*b.x
    )
    private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun add(a: Vector3, b: Vector3) = Vector3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun scale(a: Vector3, s: Float) = Vector3(a.x * s, a.y * s, a.z * s)
    private fun distance(a: Vector3, b: Vector3) = sqrt(
        (a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z)
    )
    private fun normalized(v: Vector3): Vector3? {
        val length = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
        return if (!length.isFinite() || length <= 1e-7f) null else scale(v, 1f / length)
    }
}
