package com.vrmcraft.animation

import com.vrmcraft.vrm.HumanoidBone
import com.vrmcraft.vrm.VrmModelData
import com.vrmcraft.vrm.VrmVersion
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Verlet integration solver for VRM 0.x and VRM 1.0 SpringBones with sphere/capsule colliders,
 * front-hair (bangs) lock, bust vertical-only stabilization, and swept anatomical hair-body anti-clipping.
 */
object SpringBoneSolver {
	class JointState {
		@JvmField val currentTail: Vector3f = Vector3f()
		@JvmField val prevTail: Vector3f = Vector3f()
		@JvmField val restBoneAxis: Vector3f = Vector3f(0f, -1f, 0f)
		@JvmField var boneLength: Float = 0.07f
		@JvmField var initialized: Boolean = false
	}

	class SpringState(model: VrmModelData, restWorld: Array<Matrix4f>) {
		@JvmField val chainJoints: MutableList<MutableList<JointState>> = ArrayList()
		@JvmField val chainVerticalOnly: MutableList<Boolean> = ArrayList()
		@JvmField val chainFrontHair: MutableList<Boolean> = ArrayList()
		@JvmField val chainIsHair: MutableList<Boolean> = ArrayList()

		init {
			val chestNode = model.getHumanoidNode(HumanoidBone.CHEST)
			val upperChestNode = model.getHumanoidNode(HumanoidBone.UPPER_CHEST)
			val spineNode = model.getHumanoidNode(HumanoidBone.SPINE)
			val headNode = model.getHumanoidNode(HumanoidBone.HEAD)
			val headOrigin = Vector3f()
			val hasHead = headNode in restWorld.indices
			if (hasHead) {
				restWorld[headNode].getTranslation(headOrigin)
			}
			val forwardSign = if (model.version == VrmVersion.VRM_1_0) 1f else -1f

			for (chain in model.springBoneData.chains) {
				val joints = ArrayList<JointState>(chain.joints.size)
				var verticalOnly = isBustOrChestChainName(chain.name)
				var frontHair = isFrontHairName(chain.name)
				var hairNameMatched = frontHair || isHairName(chain.name)
				var excludedFromFrontHair = isNonFrontHairName(chain.name)
				var chainRootPos: Vector3f? = null
				var chainLastTailPos: Vector3f? = null
				var rootUnderHead = false

				for (i in 0 until chain.joints.size) {
					val js = JointState()
					val nodeIdx = chain.joints[i].nodeIndex
					val node = model.nodes[nodeIdx]
					if (isBustOrChestChainName(node.name)) {
						verticalOnly = true
					}
					if (isFrontHairName(node.name)) {
						frontHair = true
						hairNameMatched = true
					} else if (isHairName(node.name)) {
						hairNameMatched = true
					}
					if (isNonFrontHairName(node.name)) {
						excludedFromFrontHair = true
					}

					val headPos = Vector3f()
					restWorld[nodeIdx].getTranslation(headPos)

					val tailPos = Vector3f()
					val nextNode = if (i + 1 < chain.joints.size) {
						chain.joints[i + 1].nodeIndex
					} else {
						if (node.children.isEmpty()) -1 else node.children[0]
					}
					if (nextNode in restWorld.indices) {
						restWorld[nextNode].getTranslation(tailPos)
					} else {
						val offset = Vector3f(0f, -0.07f, 0f)
						restWorld[nodeIdx].transformDirection(offset)
						tailPos.set(headPos).add(offset)
					}

					if (i == 0) {
						chainRootPos = Vector3f(headPos)
						if (hasHead) {
							var p = node.parentIndex
							var hops = 0
							while (p >= 0 && hops < 6) {
								if (p == headNode) {
									rootUnderHead = true
									break
								}
								p = model.nodes[p].parentIndex
								hops++
							}
						}
					}
					chainLastTailPos = Vector3f(tailPos)

					val diff = Vector3f(tailPos).sub(headPos)
					var len = diff.length()
					if (len < 1e-4f) {
						len = 0.07f
						diff.set(0f, -len, 0f)
					}
					js.boneLength = len

					if (i == 0 && !verticalOnly && !isNonBustAccessoryName(node.name) && !isNonBustAccessoryName(chain.name)) {
						var p = node.parentIndex
						var hops = 0
						var underChest = false
						while (p >= 0 && hops < 3) {
							if (p == chestNode || p == upperChestNode || p == spineNode) {
								underChest = true
								break
							}
							p = model.nodes[p].parentIndex
							hops++
						}
						if (underChest) {
							val restDir = Vector3f(diff).normalize()
							if (abs(restDir.z) > abs(restDir.y) * 1.1f && abs(restDir.z) > 0.4f) {
								verticalOnly = true
							}
						}
					}

					val invNode = Matrix4f(restWorld[nodeIdx]).invert()
					val localTail = Vector3f(tailPos)
					invNode.transformPosition(localTail)
					if (localTail.lengthSquared() > 1e-8f) {
						js.restBoneAxis.set(localTail).normalize()
					}
					js.currentTail.set(tailPos)
					js.prevTail.set(tailPos)
					joints.add(js)
				}

				if (!frontHair && !verticalOnly && !excludedFromFrontHair && rootUnderHead &&
					chainRootPos != null && chainLastTailPos != null
				) {
					val rootForward = (chainRootPos.z - headOrigin.z) * forwardSign
					val tipForward = (chainLastTailPos.z - headOrigin.z) * forwardSign
					val lateral = abs(chainRootPos.x - headOrigin.x)
					val notPointingUp = chainLastTailPos.y <= chainRootPos.y + 0.03f
					val foreheadRoot = rootForward > 0.035f && tipForward > 0.035f && lateral < rootForward * 1.55f + 0.02f
					val crownDrapeForward = rootForward > 0.01f && tipForward > 0.055f && lateral < 0.095f
					if (notPointingUp && (foreheadRoot || crownDrapeForward)) {
						frontHair = true
					}
				}

				chainJoints.add(joints)
				chainVerticalOnly.add(verticalOnly)
				chainFrontHair.add(frontHair)
				chainIsHair.add(!verticalOnly && (frontHair || hairNameMatched || rootUnderHead))
			}
		}

		companion object {
			private fun isHairName(name: String?): Boolean {
				if (name.isNullOrEmpty()) return false
				val lower = name.lowercase(Locale.ROOT)
				return lower.contains("hair") || lower.contains("bang") || lower.contains("maegami") ||
					lower.contains("pony") || lower.contains("twin") || lower.contains("ahoge") ||
					lower.contains("髪") || lower.contains("毛") || lower.contains("머리")
			}

			private fun isFrontHairName(name: String?): Boolean {
				if (name.isNullOrEmpty()) return false
				val lower = name.lowercase(Locale.ROOT)
				if (lower.contains("bang") || lower.contains("maegami") || lower.contains("forelock") ||
					lower.contains("fringe") || lower.contains("front_hair") || lower.contains("fronthair") ||
					lower.contains("hair_front") || lower.contains("hairfront") || lower.contains("hair_f") ||
					lower.contains("hairf") || lower.contains("前髪") || lower.contains("まえがみ") ||
					lower.contains("앞머리")
				) {
					return true
				}
				val hasHair = lower.contains("hair") || lower.contains("髪") || lower.contains("머리")
				val hasFront = lower.contains("front") || lower.contains("前") || lower.contains("앞")
				return hasHair && hasFront
			}

			private fun isNonFrontHairName(name: String?): Boolean {
				if (name.isNullOrEmpty()) return false
				val lower = name.lowercase(Locale.ROOT)
				return lower.contains("back") || lower.contains("rear") || lower.contains("tail") ||
					lower.contains("pony") || lower.contains("twin") || lower.contains("side") ||
					lower.contains("ear") || lower.contains("horn") || lower.contains("ribbon") ||
					lower.contains("bow") || lower.contains("hat") || lower.contains("cap") ||
					lower.contains("ahoge") || lower.contains("pierce") || lower.contains("skirt") ||
					lower.contains("sleeve") || lower.contains("cape") || lower.contains("wing") ||
					lower.contains("後ろ") || lower.contains("うしろ") || lower.contains("横") ||
					lower.contains("サイド") || lower.contains("テール") || lower.contains("耳") ||
					lower.contains("角") || lower.contains("リボン") || lower.contains("アホ毛") ||
					lower.contains("뒷") || lower.contains("옆")
			}

			private fun isBustOrChestChainName(name: String?): Boolean {
				if (name.isNullOrEmpty()) return false
				val lower = name.lowercase(Locale.ROOT)
				return lower.contains("bust") || lower.contains("breast") || lower.contains("boob") ||
					lower.contains("oppai") || lower.contains("mune") || lower.contains("胸") ||
					lower.contains("バスト") || lower.contains("おっぱい")
			}

			private fun isNonBustAccessoryName(name: String?): Boolean {
				if (name.isNullOrEmpty()) return false
				val lower = name.lowercase(Locale.ROOT)
				return lower.contains("hair") || lower.contains("ribbon") || lower.contains("tie") ||
					lower.contains("scarf") || lower.contains("cape") || lower.contains("wing") ||
					lower.contains("skirt") || lower.contains("sleeve") || lower.contains("collar")
			}
		}
	}

	private data class BodyCollider(val a: Vector3f, val b: Vector3f, val radius: Float, val isCapsule: Boolean) {
		companion object {
			fun sphere(center: Vector3f, radius: Float) = BodyCollider(center, center, radius, false)
			fun capsule(a: Vector3f, b: Vector3f, radius: Float) = BodyCollider(a, b, radius, true)
		}
	}

	@JvmStatic
	fun solve(instance: VrmSkeletonInstance, poseState: VrmPoseState) {
		val model = instance.model
		val sb = model.springBoneData
		if (sb.chains.isEmpty()) return

		val dt = min(0.05f, max(0.001f, poseState.deltaSeconds))
		val dtSq = dt * dt

		val inertiaModel = Vector3f()
		if (instance.hasPrevWorldPos) {
			val dx = poseState.worldX - instance.prevWorldX
			val dy = poseState.worldY - instance.prevWorldY
			val dz = poseState.worldZ - instance.prevWorldZ
			if (dx * dx + dy * dy + dz * dz < 9.0) {
				val yawRad = Math.toRadians(180.0 - poseState.bodyYawDeg)
				val c = cos(yawRad)
				val s = sin(yawRad)
				var localX = (dx * c - dz * s).toFloat()
				var localZ = (dx * s + dz * c).toFloat()
				val localY = dy.toFloat()
				if (model.version == VrmVersion.VRM_1_0) {
					localX = -localX
					localZ = -localZ
				}
				inertiaModel.set(-localX, -localY, -localZ).mul(0.65f)
			} else {
				resetAll(instance)
			}
		}
		instance.prevWorldX = poseState.worldX
		instance.prevWorldY = poseState.worldY
		instance.prevWorldZ = poseState.worldZ
		instance.hasPrevWorldPos = true

		val headPos = Vector3f()
		val nextTail = Vector3f()
		val stiffnessForce = Vector3f()
		val externalForce = Vector3f()
		val colCenter = Vector3f()
		val colTail = Vector3f()
		val currentDir = Vector3f()
		val targetDir = Vector3f()
		val restTailWorld = Vector3f()
		val verticalInertia = Vector3f()
		val midPoint = Vector3f()
		val midResolved = Vector3f()
		val parentRot = Quaternionf()
		val deltaRot = Quaternionf()
		val localMat = Matrix4f()

		val bodyColliders = if (poseState.hairBodyCollision) buildBodyColliders(instance) else emptyList()

		for (c in 0 until sb.chains.size) {
			val chain = sb.chains[c]
			val jointStates = instance.springState.chainJoints[c]
			if (poseState.lockFrontHair && instance.springState.chainFrontHair[c]) {
				for (js in jointStates) {
					js.initialized = false
				}
				continue
			}
			val verticalOnly = instance.springState.chainVerticalOnly[c]
			val applyBodyCollision = poseState.hairBodyCollision && instance.springState.chainIsHair[c] && bodyColliders.isNotEmpty()

			for (j in 0 until chain.joints.size) {
				val joint = chain.joints[j]
				val js = jointStates[j]
				val nodeIdx = joint.nodeIndex
				val node = model.nodes[nodeIdx]

				if (node.parentIndex >= 0) {
					localMat.identity()
						.translate(instance.localTranslations[nodeIdx])
						.rotate(node.restRotation)
						.scale(instance.localScales[nodeIdx])
					instance.worldMatrices[nodeIdx].set(instance.worldMatrices[node.parentIndex]).mul(localMat)
				}

				instance.worldMatrices[nodeIdx].getTranslation(headPos)
				if (!js.initialized) {
					val initTail = Vector3f(js.restBoneAxis).mul(js.boneLength)
					instance.worldMatrices[nodeIdx].transformDirection(initTail)
					js.currentTail.set(headPos).add(initTail)
					js.prevTail.set(js.currentTail)
					js.initialized = true
				}

				if (node.parentIndex >= 0) {
					instance.worldMatrices[node.parentIndex].getUnnormalizedRotation(parentRot).normalize()
				} else {
					parentRot.identity()
				}

				stiffnessForce.set(js.restBoneAxis)
				node.restRotation.transform(stiffnessForce)
				parentRot.transform(stiffnessForce)
				restTailWorld.set(stiffnessForce).mul(js.boneLength).add(headPos)

				val effStiffness = if (verticalOnly) max(joint.stiffness, 1.4f) else joint.stiffness
				stiffnessForce.mul(effStiffness * dtSq * 60f)

				val effGravity = if (verticalOnly) min(joint.gravityPower, 0.25f) else joint.gravityPower
				externalForce.set(joint.gravityDir).mul(effGravity * dtSq * 25f)

				val activeInertia = if (verticalOnly) verticalInertia.set(0f, inertiaModel.y * 0.55f, 0f) else inertiaModel

				val effDrag = if (verticalOnly) max(joint.dragForce, 0.45f) else joint.dragForce
				val vel = Vector3f(js.currentTail).sub(js.prevTail).mul(1f - clamp(effDrag, 0f, 0.99f))
				nextTail.set(js.currentTail).add(vel).add(activeInertia).add(stiffnessForce).add(externalForce)

				if (verticalOnly) {
					val maxDown = js.boneLength * 0.14f
					val maxUp = js.boneLength * 0.18f
					nextTail.x = restTailWorld.x
					nextTail.z = restTailWorld.z
					nextTail.y = clamp(nextTail.y, restTailWorld.y - maxDown, restTailWorld.y + maxUp)
				}

				constrainLength(headPos, nextTail, js.boneLength)

				if (applyBodyCollision) {
					val hairRadius = max(joint.hitRadius, 0.015f)
					resolveBodyCollidersSwept(headPos, js.currentTail, nextTail, js.boneLength, hairRadius, bodyColliders, midPoint, midResolved)
				}

				for (cgIdx in chain.colliderGroupIndices) {
					if (cgIdx !in 0 until sb.colliderGroups.size) continue
					val cg = sb.colliderGroups[cgIdx]
					for (colIdx in cg.colliderIndices) {
						if (colIdx !in 0 until sb.colliders.size) continue
						val col = sb.colliders[colIdx]
						if (col.nodeIndex !in instance.worldMatrices.indices) continue
						val colMat = instance.worldMatrices[col.nodeIndex]
						colMat.transformPosition(col.offset, colCenter)
						val minRadius = joint.hitRadius + col.radius
						if (col.isCapsule) {
							colMat.transformPosition(col.tail, colTail)
							resolveCapsuleCollider(nextTail, colCenter, colTail, minRadius)
						} else {
							resolveSphereCollider(nextTail, colCenter, minRadius)
						}
						constrainLength(headPos, nextTail, js.boneLength)
					}
				}

				js.prevTail.set(js.currentTail)
				js.currentTail.set(nextTail)

				currentDir.set(js.restBoneAxis)
				instance.worldMatrices[nodeIdx].transformDirection(currentDir)
				if (currentDir.lengthSquared() > 1e-8f) currentDir.normalize()
				targetDir.set(nextTail).sub(headPos)
				if (targetDir.lengthSquared() > 1e-8f) {
					targetDir.normalize()
					deltaRot.rotationTo(currentDir, targetDir)
					val newWorldRot = Quaternionf()
					instance.worldMatrices[nodeIdx].getUnnormalizedRotation(newWorldRot).normalize()
					newWorldRot.premul(deltaRot).normalize()

					val newLocalRot = Quaternionf(parentRot).conjugate().mul(newWorldRot).normalize()
					instance.localRotations[nodeIdx].set(newLocalRot)

					localMat.identity()
						.translate(instance.localTranslations[nodeIdx])
						.rotate(newLocalRot)
						.scale(instance.localScales[nodeIdx])
					if (node.parentIndex >= 0) {
						instance.worldMatrices[nodeIdx].set(instance.worldMatrices[node.parentIndex]).mul(localMat)
					} else {
						instance.worldMatrices[nodeIdx].set(localMat)
					}
				}
			}
		}

		instance.updateWorldMatrices()
	}

	private fun resetAll(instance: VrmSkeletonInstance) {
		for (list in instance.springState.chainJoints) {
			for (js in list) {
				js.initialized = false
			}
		}
	}

	private fun constrainLength(headPos: Vector3f, tailPos: Vector3f, boneLength: Float) {
		val dir = Vector3f(tailPos).sub(headPos)
		val len = dir.length()
		if (len > 1e-6f) {
			dir.mul(boneLength / len)
		} else {
			dir.set(0f, -boneLength, 0f)
		}
		tailPos.set(headPos).add(dir)
	}

	private fun resolveSphereCollider(tail: Vector3f, center: Vector3f, minRadius: Float) {
		val diff = Vector3f(tail).sub(center)
		val distSq = diff.lengthSquared()
		if (distSq < minRadius * minRadius) {
			val dist = sqrt(distSq)
			if (dist > 1e-6f) {
				diff.mul(minRadius / dist)
			} else {
				diff.set(0f, minRadius, 0f)
			}
			tail.set(center).add(diff)
		}
	}

	private fun resolveCapsuleCollider(tail: Vector3f, a: Vector3f, b: Vector3f, minRadius: Float) {
		val ab = Vector3f(b).sub(a)
		val abLenSq = ab.lengthSquared()
		val t = if (abLenSq > 1e-6f) clamp(Vector3f(tail).sub(a).dot(ab) / abLenSq, 0f, 1f) else 0f
		val closest = Vector3f(a).fma(t, ab)
		resolveSphereCollider(tail, closest, minRadius)
	}

	private fun resolveBodyCollidersSwept(
		headPos: Vector3f,
		prevTail: Vector3f,
		targetTail: Vector3f,
		boneLength: Float,
		hairRadius: Float,
		bodyColliders: List<BodyCollider>,
		midPoint: Vector3f,
		midResolved: Vector3f
	) {
		val moveDist = prevTail.distance(targetTail)
		val substeps = max(1, min(6, ceil(moveDist / 0.045f).toInt()))
		val stepDelta = Vector3f(targetTail).sub(prevTail).div(substeps.toFloat())
		val cur = Vector3f(prevTail)

		for (s in 0 until substeps) {
			cur.add(stepDelta)
			constrainLength(headPos, cur, boneLength)

			for (bc in bodyColliders) {
				val minRadius = hairRadius + bc.radius
				midPoint.set(headPos).add(cur).mul(0.5f)
				midResolved.set(midPoint)
				if (bc.isCapsule) {
					resolveCapsuleCollider(midResolved, bc.a, bc.b, minRadius)
				} else {
					resolveSphereCollider(midResolved, bc.a, minRadius)
				}
				if (midResolved.distanceSquared(midPoint) > 1e-8f) {
					cur.add(
						(midResolved.x - midPoint.x) * 1.5f,
						(midResolved.y - midPoint.y) * 1.5f,
						(midResolved.z - midPoint.z) * 1.5f
					)
					constrainLength(headPos, cur, boneLength)
				}

				if (bc.isCapsule) {
					resolveCapsuleCollider(cur, bc.a, bc.b, minRadius)
				} else {
					resolveSphereCollider(cur, bc.a, minRadius)
				}
				constrainLength(headPos, cur, boneLength)
			}
		}

		targetTail.set(cur)
	}

	private fun buildBodyColliders(instance: VrmSkeletonInstance): List<BodyCollider> {
		val model = instance.model
		val list = ArrayList<BodyCollider>(8)
		val hScale = clamp(model.modelHeightMeters / 1.6f, 0.5f, 1.5f)

		val headNode = model.getHumanoidNode(HumanoidBone.HEAD)
		val neckNode = model.getHumanoidNode(HumanoidBone.NECK)
		val upperChestNode = model.getHumanoidNode(HumanoidBone.UPPER_CHEST)
		val chestNode = model.getHumanoidNode(HumanoidBone.CHEST)
		val spineNode = model.getHumanoidNode(HumanoidBone.SPINE)
		val hipsNode = model.getHumanoidNode(HumanoidBone.HIPS)
		val lUpperArm = model.getHumanoidNode(HumanoidBone.LEFT_UPPER_ARM)
		val lLowerArm = model.getHumanoidNode(HumanoidBone.LEFT_LOWER_ARM)
		val rUpperArm = model.getHumanoidNode(HumanoidBone.RIGHT_UPPER_ARM)
		val rLowerArm = model.getHumanoidNode(HumanoidBone.RIGHT_LOWER_ARM)

		if (headNode >= 0) {
			val headCenter = Vector3f()
			instance.worldMatrices[headNode].getTranslation(headCenter)
			val headUp = Vector3f(0f, 0.095f * hScale, 0f)
			instance.worldMatrices[headNode].transformDirection(headUp)
			headCenter.add(headUp)
			list.add(BodyCollider.sphere(headCenter, 0.092f * hScale))
		}

		val topTorsoNode = when {
			upperChestNode >= 0 -> upperChestNode
			chestNode >= 0 -> chestNode
			else -> spineNode
		}
		val neckAnchor = if (neckNode >= 0) neckNode else headNode
		if (neckAnchor >= 0 && topTorsoNode >= 0 && neckAnchor != topTorsoNode) {
			list.add(BodyCollider.capsule(
				instance.worldMatrices[neckAnchor].getTranslation(Vector3f()),
				instance.worldMatrices[topTorsoNode].getTranslation(Vector3f()),
				0.062f * hScale
			))
		}

		if (topTorsoNode >= 0 && spineNode >= 0 && topTorsoNode != spineNode) {
			list.add(BodyCollider.capsule(
				instance.worldMatrices[topTorsoNode].getTranslation(Vector3f()),
				instance.worldMatrices[spineNode].getTranslation(Vector3f()),
				0.110f * hScale
			))
		}

		val lowerTorsoTop = if (spineNode >= 0) spineNode else topTorsoNode
		if (lowerTorsoTop >= 0 && hipsNode >= 0 && lowerTorsoTop != hipsNode) {
			list.add(BodyCollider.capsule(
				instance.worldMatrices[lowerTorsoTop].getTranslation(Vector3f()),
				instance.worldMatrices[hipsNode].getTranslation(Vector3f()),
				0.105f * hScale
			))
		}

		if (lUpperArm >= 0 && rUpperArm >= 0) {
			list.add(BodyCollider.capsule(
				instance.worldMatrices[lUpperArm].getTranslation(Vector3f()),
				instance.worldMatrices[rUpperArm].getTranslation(Vector3f()),
				0.075f * hScale
			))
		}

		if (lUpperArm >= 0 && lLowerArm >= 0) {
			list.add(BodyCollider.capsule(
				instance.worldMatrices[lUpperArm].getTranslation(Vector3f()),
				instance.worldMatrices[lLowerArm].getTranslation(Vector3f()),
				0.048f * hScale
			))
		}

		if (rUpperArm >= 0 && rLowerArm >= 0) {
			list.add(BodyCollider.capsule(
				instance.worldMatrices[rUpperArm].getTranslation(Vector3f()),
				instance.worldMatrices[rLowerArm].getTranslation(Vector3f()),
				0.048f * hScale
			))
		}

		return list
	}

	private fun clamp(v: Float, minVal: Float, maxVal: Float): Float = max(minVal, min(maxVal, v))
}
