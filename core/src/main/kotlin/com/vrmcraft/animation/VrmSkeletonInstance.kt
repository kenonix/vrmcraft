package com.vrmcraft.animation

import com.vrmcraft.vrm.HumanoidBone
import com.vrmcraft.vrm.VrmModelData
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.Locale

/**
 * Per-player runtime instance of a loaded [VrmModelData]: holds posed bone transforms,
 * skin matrices, Verlet spring bone state, expression weights, and CPU-skinned mesh buffers.
 */
class VrmSkeletonInstance(@JvmField val model: VrmModelData) {
	class SkinnedPrimitiveBuffer(vertexCount: Int) {
		@JvmField val positions: FloatArray = FloatArray(vertexCount * 3)
		@JvmField val normals: FloatArray = FloatArray(vertexCount * 3)
	}

	@JvmField val localTranslations: Array<Vector3f>
	@JvmField val localRotations: Array<Quaternionf>
	@JvmField val localScales: Array<Vector3f>

	@JvmField val restWorldMatrices: Array<Matrix4f>
	@JvmField val restWorldRotations: Array<Quaternionf>
	@JvmField val worldMatrices: Array<Matrix4f>

	@JvmField val skinMatrices: Array<Array<Matrix4f>>

	@JvmField val skinnedBuffers: MutableList<MutableList<SkinnedPrimitiveBuffer>> = ArrayList()
	@JvmField val headVertexMasks: MutableList<MutableList<BooleanArray>> = ArrayList()

	@JvmField val expressionWeights: MutableMap<String, Float> = HashMap()
	@JvmField var manualExpression: String? = "neutral"
	@JvmField var autoBlinkEnabled: Boolean = true
	@JvmField var blinkTimer: Float = 0f
	@JvmField var nextBlinkInterval: Float = 3.5f

	@JvmField val springState: SpringBoneSolver.SpringState

	@JvmField var smoothedWalkSpeed: Float = 0f
	@JvmField var smoothedSprint: Float = 0f
	@JvmField var smoothedCrouch: Float = 0f
	@JvmField var smoothedSwim: Float = 0f
	@JvmField var smoothedFly: Float = 0f
	@JvmField var smoothedAir: Float = 0f
	@JvmField var airborneTime: Float = 0f

	@JvmField val thighLength: Float
	@JvmField val shinLength: Float

	@JvmField var hasPrevWorldPos: Boolean = false
	@JvmField var prevWorldX: Double = 0.0
	@JvmField var prevWorldY: Double = 0.0
	@JvmField var prevWorldZ: Double = 0.0

	init {
		val n = model.nodes.size
		localTranslations = Array(n) { i -> Vector3f(model.nodes[i].restTranslation) }
		localRotations = Array(n) { i -> Quaternionf(model.nodes[i].restRotation) }
		localScales = Array(n) { i -> Vector3f(model.nodes[i].restScale) }
		restWorldMatrices = Array(n) { Matrix4f() }
		restWorldRotations = Array(n) { Quaternionf() }
		worldMatrices = Array(n) { Matrix4f() }

		for (nodeIdx in model.topologicalNodeOrder) {
			val node = model.nodes[nodeIdx]
			if (node.parentIndex >= 0) {
				restWorldMatrices[nodeIdx].set(restWorldMatrices[node.parentIndex]).mul(node.restLocalMatrix)
			} else {
				restWorldMatrices[nodeIdx].set(node.restLocalMatrix)
			}
			restWorldMatrices[nodeIdx].getUnnormalizedRotation(restWorldRotations[nodeIdx]).normalize()
			worldMatrices[nodeIdx].set(restWorldMatrices[nodeIdx])
		}

		skinMatrices = Array(model.skins.size) { s ->
			Array(model.skins[s].joints.size) { Matrix4f() }
		}

		val headNodes = collectHeadNodes(model)
		val meshToSkin = HashMap<Int, Int>()
		for (node in model.nodes) {
			if (node.meshIndex >= 0 && node.skinIndex >= 0) {
				meshToSkin.putIfAbsent(node.meshIndex, node.skinIndex)
			}
		}
		for (m in 0 until model.meshes.size) {
			val mesh = model.meshes[m]
			val skinIdx = meshToSkin[m] ?: -1
			val skin = if (skinIdx in 0 until model.skins.size) model.skins[skinIdx] else null

			val primBuffers = ArrayList<SkinnedPrimitiveBuffer>(mesh.primitives.size)
			val maskList = ArrayList<BooleanArray>(mesh.primitives.size)
			for (prim in mesh.primitives) {
				val vCount = prim.vertexCount
				primBuffers.add(SkinnedPrimitiveBuffer(vCount))

				val mask = BooleanArray(vCount)
				val mat = if (prim.materialIndex in 0 until model.materials.size) model.materials[prim.materialIndex] else null
				val faceMat = mat != null && isFaceMaterialName(mat.name)
				for (v in 0 until vCount) {
					if (faceMat) {
						mask[v] = true
					} else if (skin != null) {
						val jBase = v * 4
						var headWeight = 0f
						for (k in 0 until 4) {
							val j = prim.joints[jBase + k]
							if (j in skin.joints.indices && skin.joints[j] in headNodes) {
								headWeight += prim.weights[jBase + k]
							}
						}
						mask[v] = headWeight > 0.35f
					}
				}
				maskList.add(mask)
			}
			skinnedBuffers.add(primBuffers)
			headVertexMasks.add(maskList)
		}

		springState = SpringBoneSolver.SpringState(model, restWorldMatrices)
		thighLength = measureBoneDistance(
			model, restWorldMatrices,
			HumanoidBone.LEFT_UPPER_LEG, HumanoidBone.LEFT_LOWER_LEG,
			HumanoidBone.RIGHT_UPPER_LEG, HumanoidBone.RIGHT_LOWER_LEG, 0.42f
		)
		shinLength = measureBoneDistance(
			model, restWorldMatrices,
			HumanoidBone.LEFT_LOWER_LEG, HumanoidBone.LEFT_FOOT,
			HumanoidBone.RIGHT_LOWER_LEG, HumanoidBone.RIGHT_FOOT, 0.42f
		)
	}

	fun resetToRestPose() {
		for (i in 0 until model.nodes.size) {
			val node = model.nodes[i]
			localTranslations[i].set(node.restTranslation)
			localRotations[i].set(node.restRotation)
			localScales[i].set(node.restScale)
		}
	}

	fun updateWorldMatrices() {
		val local = Matrix4f()
		for (nodeIdx in model.topologicalNodeOrder) {
			val node = model.nodes[nodeIdx]
			local.identity()
				.translate(localTranslations[nodeIdx])
				.rotate(localRotations[nodeIdx])
				.scale(localScales[nodeIdx])
			if (node.parentIndex >= 0) {
				worldMatrices[nodeIdx].set(worldMatrices[node.parentIndex]).mul(local)
			} else {
				worldMatrices[nodeIdx].set(local)
			}
		}
	}

	fun updateSkinMatrices() {
		for (s in 0 until model.skins.size) {
			val skin = model.skins[s]
			for (j in skin.joints.indices) {
				val jointNode = skin.joints[j]
				if (jointNode in worldMatrices.indices) {
					skinMatrices[s][j].set(worldMatrices[jointNode]).mul(skin.inverseBindMatrices[j])
				} else {
					skinMatrices[s][j].identity()
				}
			}
		}
	}

	companion object {
		private fun measureBoneDistance(
			model: VrmModelData,
			restWorld: Array<Matrix4f>,
			a1: HumanoidBone,
			b1: HumanoidBone,
			a2: HumanoidBone,
			b2: HumanoidBone,
			fallback: Float
		): Float {
			var na = model.getHumanoidNode(a1)
			var nb = model.getHumanoidNode(b1)
			if (na < 0 || nb < 0) {
				na = model.getHumanoidNode(a2)
				nb = model.getHumanoidNode(b2)
			}
			if (na >= 0 && nb >= 0) {
				val pa = Vector3f()
				val pb = Vector3f()
				restWorld[na].getTranslation(pa)
				restWorld[nb].getTranslation(pb)
				val d = pa.distance(pb)
				if (d > 0.05f && d < 2.0f) return d
			}
			return fallback
		}

		private fun collectHeadNodes(model: VrmModelData): Set<Int> {
			val nodes = HashSet<Int>()
			for (b in arrayOf(HumanoidBone.HEAD, HumanoidBone.LEFT_EYE, HumanoidBone.RIGHT_EYE, HumanoidBone.JAW)) {
				val idx = model.getHumanoidNode(b)
				if (idx >= 0) nodes.add(idx)
			}
			return nodes
		}

		private fun isFaceMaterialName(name: String?): Boolean {
			if (name.isNullOrEmpty()) return false
			val lower = name.lowercase(Locale.ROOT)
			return lower.contains("face") || lower.contains("skin") || lower.contains("eye") ||
				lower.contains("brow") || lower.contains("lash") || lower.contains("mouth") ||
				lower.contains("lip") || lower.contains("cheek") || lower.contains("tooth") ||
				lower.contains("teeth") || lower.contains("tongue") || lower.contains("顔") ||
				lower.contains("肌") || lower.contains("目") || lower.contains("口") ||
				lower.contains("眉") || lower.contains("頬")
		}
	}
}
