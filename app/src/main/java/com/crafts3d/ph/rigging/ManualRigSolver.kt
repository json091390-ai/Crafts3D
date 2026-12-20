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
     * Places a new pole control on the limb's authored bend side. The bend plane
     * comes from the actual rest-pose joint positions; a straight bind pose falls
     * back to the bend joint's transformed local basis. This avoids assuming that
     * every character faces world +Z.
     */
    fun suggestPoleTargetPosition(
        rig: ManualRig,
        targetJointId: String,
        distanceScale: Float = 0.65f
    ): Vector3? {
        if (!rig.isValid() || !distanceScale.isFinite() || distanceScale <= 0f) return null
        val byId = rig.joints.associateBy { it.id }
        val endpoint = byId[targetJointId]?.takeIf { it.role == RigJointRole.END } ?: return null
        val chain = mutableListOf<RigJoint>()
        var current: RigJoint? = endpoint
        while (current != null) {
            chain.add(current)
            current = current.parentJointId?.let(byId::get)
        }
        chain.reverse()
        if (chain.size < 3 || chain.first().role != RigJointRole.ROOT) return null

        val bendIndex = findBendJointIndex(chain)
        val proximal = chain[bendIndex - 1]
        val bend = chain[bendIndex]
        val distal = chain[bendIndex + 1]
        val restRoot = bindWorldPosition(proximal) ?: proximal.position
        val restBend = bindWorldPosition(bend) ?: bend.position
        val restEnd = bindWorldPosition(distal) ?: distal.position
        val restAxis = normalized(subtract(restEnd, restRoot)) ?: return null
        val bendOffset = subtract(restBend, restRoot)
        val bendProjection = subtract(bendOffset, scale(restAxis, dot(bendOffset, restAxis)))
        val bendDirection = normalized(bendProjection)
            ?: preferredBindForward(restAxis, bend.bindWorldMatrix)
            ?: return null
        val firstLength = distance(restRoot, restBend)
        val secondLength = distance(restBend, restEnd)
        if (!firstLength.isFinite() || !secondLength.isFinite() ||
            firstLength <= 1e-6f || secondLength <= 1e-6f
        ) return null
        val offset = maxOf(0.2f, (firstLength + secondLength) * 0.5f * distanceScale)
        return add(restBend, scale(bendDirection, offset))
            .takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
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
        val anchorIndex = when {
            importedLockedBranch -> branchingAnchorIndex + 1
            lockedAnchorIndex > branchingAnchorIndex -> lockedAnchorIndex
            branchingAnchorIndex >= 0 -> branchingAnchorIndex
            lockedAnchorIndex >= 0 -> lockedAnchorIndex
            else -> 0
        }
        val chain = ancestryChain.drop(anchorIndex)
        if (chain.size < 2) return null
        val points = chain.map { it.position }.toMutableList()
        val lengths = (0 until points.lastIndex).map { index -> distance(points[index], points[index + 1]) }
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
        // Project every movable joint into its world-space position constraints
        // during FABRIK, not only after solving. The original pose supplies the
        // fixed coordinate for locked axes, so repeated iterations cannot drift.
        while (iterations < maxIterations && distance(points.last(), solveTarget) > tolerance) {
            points[points.lastIndex] = clampChainPoint(chain, points.lastIndex, solveTarget)
            for (i in points.lastIndex - 1 downTo 1) {
                val direction = normalized(subtract(points[i], points[i + 1])) ?: return null
                val requested = add(points[i + 1], scale(direction, lengths[i]))
                points[i] = clampChainPoint(chain, i, requested)
            }
            points[0] = root
            for (i in 0 until points.lastIndex) {
                val direction = normalized(subtract(points[i + 1], points[i])) ?: return null
                val requested = add(points[i], scale(direction, lengths[i]))
                points[i + 1] = clampChainPoint(chain, i + 1, requested)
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
            if (distalIndex <= points.lastIndex &&
                polePosition.x.isFinite() && polePosition.y.isFinite() && polePosition.z.isFinite()
            ) {
                val hasAnatomicalHinge = chain.drop(1).dropLast(1).any { joint ->
                    val name = joint.name.lowercase().filter { it.isLetterOrDigit() }
                    name.contains("knee") || name.contains("calf") || name.contains("shin") ||
                        name.contains("lowerleg") || name == "leg" ||
                        (name.endsWith("leg") && !name.contains("upperleg") && !name.contains("upleg")) ||
                        name.contains("elbow") || name.contains("forearm") || name.contains("lowerarm")
                }
                if (chain.size == 3 || hasAnatomicalHinge) {
                    // Keep the established anatomical two-bone solve for humanoid
                    // limbs, including chains extended by ankle, foot, toe, wrist,
                    // finger and helper joints. Those downstream joints must not
                    // replace or distort the knee/elbow bend solution.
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
                        chain[bendIndex].bindWorldMatrix
                    )
                } else {
                    // Generic chains (fingers, toes and segmented props) use a
                    // pure twist around the root-to-end axis. This preserves both
                    // endpoints and every segment length exactly.
                    applyMultiJointPole(points, polePosition, chain)
                }
            }
        }

        // Pole placement is a secondary bend-plane operation; project it through
        // the same constraints before committing so it cannot bypass axis locks
        // or world-space bounds.
        for (index in 1..points.lastIndex) {
            points[index] = clampChainPoint(chain, index, points[index])
        }
        val updated = replaceChain(rig, chain, points) ?: return null
        return Result(updated, requestedDistance < maximumStableReach &&
            distance(points.last(), target) <= tolerance, iterations)
    }

    /**
     * Aligns a multi-joint chain's bend plane to its Pole Target.
     *
     * FABRIK can produce a valid chain in an arbitrary plane. A single rigid
     * rotation about the root/end axis preserves every segment length and both
     * endpoints while moving all intermediate joints toward the pole direction.
     * Bind-pose geometry supplies a stable reference when the current pose is
     * perfectly straight or its intermediate offsets cancel one another.
     */
    private fun applyMultiJointPole(
        points: MutableList<Vector3>,
        polePosition: Vector3,
        chain: List<RigJoint>
    ) {
        if (points.size < 4 || chain.size != points.size) return
        val root = points.first()
        val end = points.last()
        val axis = normalized(subtract(end, root)) ?: return

        fun bendDirection(positions: List<Vector3>): Vector3? {
            var aggregate = Vector3(0f, 0f, 0f)
            positions.drop(1).dropLast(1).forEachIndexed { index, position ->
                val offset = subtract(position, root)
                val perpendicular = subtract(offset, scale(axis, dot(offset, axis)))
                // Give the middle of the chain slightly more influence while
                // retaining contributions from every intermediate joint.
                val weight = (index + 1).toFloat().coerceAtMost(positions.size / 2f)
                aggregate = add(aggregate, scale(perpendicular, weight))
            }
            return normalized(aggregate)
        }

        val currentDirection = bendDirection(points)
            ?: bendDirection(chain.map { bindWorldPosition(it) ?: it.position })
            ?: preferredBindForward(axis, chain[1].bindWorldMatrix)
            ?: return
        val poleOffset = subtract(polePosition, root)
        val poleProjection = subtract(poleOffset, scale(axis, dot(poleOffset, axis)))
        val desiredDirection = normalized(poleProjection) ?: return
        // Rotate only around the root-to-end axis. A general shortest-arc
        // quaternion can tilt that axis; rotating intermediate points around the
        // root with such a quaternion changes the final segment length because the
        // endpoint is intentionally held fixed.
        val sine = dot(axis, cross(currentDirection, desiredDirection))
        val cosine = dot(currentDirection, desiredDirection).coerceIn(-1f, 1f)
        val angle = kotlin.math.atan2(sine, cosine)
        if (!angle.isFinite() || kotlin.math.abs(angle) <= 1e-7f) return
        val halfAngle = angle * 0.5f
        val halfSine = kotlin.math.sin(halfAngle)
        val rotation = floatArrayOf(
            axis.x * halfSine,
            axis.y * halfSine,
            axis.z * halfSine,
            kotlin.math.cos(halfAngle)
        )

        for (index in 1 until points.lastIndex) {
            points[index] = add(root, rotateVector(subtract(points[index], root), rotation))
        }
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
        return interior.maxByOrNull { index ->
            minOf(
                distance(chain[index - 1].position, chain[index].position),
                distance(chain[index].position, chain[index + 1].position)
            )
        } ?: chain.lastIndex - 1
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
        val basis = if (bindWorldMatrix.size == 16 && bindWorldMatrix.all { it.isFinite() }) {
            listOf(
                Vector3(bindWorldMatrix[8], bindWorldMatrix[9], bindWorldMatrix[10]),
                Vector3(bindWorldMatrix[0], bindWorldMatrix[1], bindWorldMatrix[2]),
                Vector3(bindWorldMatrix[4], bindWorldMatrix[5], bindWorldMatrix[6])
            )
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

        // Transport the authored bend direction from the bind-pose limb axis
        // to the current limb axis. Re-projecting against the rest-plane normal
        // and then flipping by a world-space dot product can reverse the knee
        // when the Bone Control Handle swings the limb through a large angle.
        // A shortest-arc rotation carries the whole bend frame with the limb,
        // preserving the authored forward/backward side for each individual leg.
        val poleDirection = transportBendDirection(restAxis, axis, restDirection)
            ?: return
        points[elbowIndex] = add(add(root, scale(axis, along)), scale(poleDirection, radius))
    }

    /**
     * Carries the bind-pose knee/elbow bend vector with the changing limb axis.
     * The antiparallel case uses the authored bend-plane normal as the 180-degree
     * rotation axis, avoiding an arbitrary world-axis choice for mirrored limbs.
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

    private fun clampChainPoint(chain: List<RigJoint>, index: Int, requested: Vector3): Vector3 {
        val joint = chain[index]
        return joint.positionConstraints.clamp(requested, joint.position)
    }

    private fun replaceChain(
        rig: ManualRig,
        chain: List<RigJoint>,
        points: MutableList<Vector3>
    ): ManualRig? {
        // Apply rotational constraints to the actual chain geometry, not just
        // the stored Euler values. Each interior joint owns its outgoing segment:
        // clamp its requested orientation, then rotate the remaining suffix around
        // that joint by the difference. This preserves every segment length while
        // allowing a constrained joint to prevent the handle reaching its target.
        val rotationDeltaByChainIndex = mutableMapOf<Int, FloatArray>()
        val constrainedRotationByChainIndex = mutableMapOf<Int, Vector3>()
        for (index in 1..chain.lastIndex) {
            val joint = chain[index]
            if (joint.locked) continue
            val segmentStart = if (index == chain.lastIndex) index - 1 else index
            val segmentEnd = segmentStart + 1
            val requestedDelta = shortestArcQuaternion(
                subtract(chain[segmentEnd].position, chain[segmentStart].position),
                subtract(points[segmentEnd], points[segmentStart])
            ) ?: continue
            val requestedRotation = applyWorldRotation(joint.rotation, requestedDelta)
            val constrainedRotation = joint.constraints.clamp(requestedRotation, joint.rotation)

            if (index < chain.lastIndex) {
                val correction = rotationDifference(requestedRotation, constrainedRotation)
                if (correction != null) {
                    val pivot = points[index]
                    for (downstream in index + 1..points.lastIndex) {
                        points[downstream] = add(
                            pivot,
                            rotateVector(subtract(points[downstream], pivot), correction)
                        )
                    }
                }
                // Store the geometric delta after constraint correction so attached
                // side branches inherit the same constrained motion as the chain.
                val actualDelta = shortestArcQuaternion(
                    subtract(chain[index + 1].position, chain[index].position),
                    subtract(points[index + 1], points[index])
                ) ?: requestedDelta
                rotationDeltaByChainIndex[index] = actualDelta
            } else {
                rotationDeltaByChainIndex[index] = requestedDelta
            }
            constrainedRotationByChainIndex[index] = constrainedRotation
        }
        val solvedPositions = chain.indices.associate { chain[it].id to points[it] }
        val originalById = rig.joints.associateBy { it.id }
        val chainIndexById = chain.indices.associateBy { chain[it].id }

        // Propagate a chain joint's rigid rotation through its movable side branches.
        // A locked joint is a hard boundary: it and all descendants remain untouched.
        val updatedJoints = rig.joints.map { joint ->
            val solvedPosition = solvedPositions[joint.id]
            if (solvedPosition != null) {
                val constrainedPosition = joint.positionConstraints.clamp(solvedPosition, joint.position)
                val index = chainIndexById[joint.id]
                val delta = index?.let(rotationDeltaByChainIndex::get)
                val rotation = index?.let(constrainedRotationByChainIndex::get)
                    ?: if (delta != null && !joint.locked) applyWorldRotation(joint.rotation, delta)
                    else joint.rotation
                joint.copy(position = constrainedPosition, rotation = rotation)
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
                    val delta = rotationDeltaByChainIndex[index]
                    if (delta != null) {
                        val offset = subtract(joint.position, restPivot)
                        val requestedPosition = add(solvedPivot, rotateVector(offset, delta))
                        joint.copy(
                            position = joint.positionConstraints.clamp(requestedPosition, joint.position),
                            rotation = applyWorldRotation(joint.rotation, delta)
                        )
                    } else {
                        val translation = subtract(solvedPivot, restPivot)
                        val requestedPosition = add(joint.position, translation)
                        joint.copy(position = joint.positionConstraints.clamp(requestedPosition, joint.position))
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

    /** Quaternion correction that carries an unconstrained orientation to its clamped orientation. */
    private fun rotationDifference(from: Vector3, to: Vector3): FloatArray? {
        val fromQ = eulerDegreesToQuaternion(from)
        val inverseFrom = floatArrayOf(-fromQ[0], -fromQ[1], -fromQ[2], fromQ[3])
        return normalizeQuaternion(multiplyQuaternion(eulerDegreesToQuaternion(to), inverseFrom))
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
