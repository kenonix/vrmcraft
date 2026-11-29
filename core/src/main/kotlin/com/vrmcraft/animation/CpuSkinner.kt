package com.vrmcraft.animation

import com.vrmcraft.vrm.VrmMeshData
import com.vrmcraft.vrm.VrmModelData
import org.joml.Matrix4f
import kotlin.math.sqrt

/**
 * Evaluates morph targets (expressions/blink) and CPU linear blend skinning for all meshes.
 */
object CpuSkinner {
	@JvmStatic
	fun skinAll(instance: VrmSkeletonInstance) {
		val model = instance.model
		for (nodeIdx in 0 until model.nodes.size) {
			val node = model.nodes[nodeIdx]
			if (node.meshIndex !in 0 until model.meshes.size) continue
			val mesh = model.meshes[node.meshIndex]
			val joints = if (node.skinIndex in instance.skinMatrices.indices) instance.skinMatrices[node.skinIndex] else null
			val rigidTransform = instance.worldMatrices[nodeIdx]

			for (p in 0 until mesh.primitives.size) {
				val prim = mesh.primitives[p]
				val out = instance.skinnedBuffers[node.meshIndex][p]
				skinPrimitive(model, node.meshIndex, prim, joints, rigidTransform, instance.expressionWeights, out)
			}
		}
	}

	private fun skinPrimitive(
		model: VrmModelData,
		meshIndex: Int,
		prim: VrmMeshData.Primitive,
		skinMatrices: Array<Matrix4f>?,
		rigidTransform: Matrix4f,
		exprWeights: Map<String, Float>,
		out: VrmSkeletonInstance.SkinnedPrimitiveBuffer
	) {
		val vCount = prim.vertexCount
		val dstPos = out.positions
		val dstNorm = out.normals

		System.arraycopy(prim.positions, 0, dstPos, 0, prim.positions.size)
		System.arraycopy(prim.normals, 0, dstNorm, 0, prim.normals.size)

		// 1. Apply morph targets
		if (prim.morphTargets.isNotEmpty() && exprWeights.isNotEmpty()) {
			for ((key, exprW) in exprWeights) {
				if (exprW <= 1e-4f) continue
				val expr = model.expressions[key] ?: continue
				val effScale = if (expr.isBinary) (if (exprW >= 0.5f) 1f else 0f) else exprW
				if (effScale <= 1e-4f) continue
				for (bind in expr.morphBinds) {
					if (bind.meshIndex != meshIndex || bind.morphTargetIndex !in 0 until prim.morphTargets.size) continue
					val w = bind.weight * effScale
					val mt = prim.morphTargets[bind.morphTargetIndex]
					for (i in dstPos.indices) {
						dstPos[i] += mt.positionDeltas[i] * w
						dstNorm[i] += mt.normalDeltas[i] * w
					}
				}
			}
		}

		// 2. Linear Blend Skinning (or rigid node transform if unskinned)
		if (skinMatrices != null && skinMatrices.isNotEmpty()) {
			val joints = prim.joints
			val weights = prim.weights
			val maxJoint = skinMatrices.size

			for (v in 0 until vCount) {
				val pIdx = v * 3
				val jBase = v * 4

				val px = dstPos[pIdx]
				val py = dstPos[pIdx + 1]
				val pz = dstPos[pIdx + 2]

				val nx = dstNorm[pIdx]
				val ny = dstNorm[pIdx + 1]
				val nz = dstNorm[pIdx + 2]

				var outPx = 0f
				var outPy = 0f
				var outPz = 0f
				var outNx = 0f
				var outNy = 0f
				var outNz = 0f

				for (k in 0 until 4) {
					val w = weights[jBase + k]
					if (w <= 1e-5f) continue
					val jIdx = joints[jBase + k]
					if (jIdx !in 0 until maxJoint) continue
					val m = skinMatrices[jIdx]
					outPx += (m.m00() * px + m.m10() * py + m.m20() * pz + m.m30()) * w
					outPy += (m.m01() * px + m.m11() * py + m.m21() * pz + m.m31()) * w
					outPz += (m.m02() * px + m.m12() * py + m.m22() * pz + m.m32()) * w

					outNx += (m.m00() * nx + m.m10() * ny + m.m20() * nz) * w
					outNy += (m.m01() * nx + m.m11() * ny + m.m21() * nz) * w
					outNz += (m.m02() * nx + m.m12() * ny + m.m22() * nz) * w
				}

				dstPos[pIdx] = outPx
				dstPos[pIdx + 1] = outPy
				dstPos[pIdx + 2] = outPz

				val nLenSq = outNx * outNx + outNy * outNy + outNz * outNz
				if (nLenSq > 1e-8f) {
					val invLen = 1.0f / sqrt(nLenSq)
					dstNorm[pIdx] = outNx * invLen
					dstNorm[pIdx + 1] = outNy * invLen
					dstNorm[pIdx + 2] = outNz * invLen
				} else {
					dstNorm[pIdx] = 0f
					dstNorm[pIdx + 1] = 1f
					dstNorm[pIdx + 2] = 0f
				}
			}
		} else {
			for (v in 0 until vCount) {
				val pIdx = v * 3
				val px = dstPos[pIdx]
				val py = dstPos[pIdx + 1]
				val pz = dstPos[pIdx + 2]

				dstPos[pIdx] = rigidTransform.m00() * px + rigidTransform.m10() * py + rigidTransform.m20() * pz + rigidTransform.m30()
				dstPos[pIdx + 1] = rigidTransform.m01() * px + rigidTransform.m11() * py + rigidTransform.m21() * pz + rigidTransform.m31()
				dstPos[pIdx + 2] = rigidTransform.m02() * px + rigidTransform.m12() * py + rigidTransform.m22() * pz + rigidTransform.m32()

				val nx = dstNorm[pIdx]
				val ny = dstNorm[pIdx + 1]
				val nz = dstNorm[pIdx + 2]
				val outNx = rigidTransform.m00() * nx + rigidTransform.m10() * ny + rigidTransform.m20() * nz
				val outNy = rigidTransform.m01() * nx + rigidTransform.m11() * ny + rigidTransform.m21() * nz
				val outNz = rigidTransform.m02() * nx + rigidTransform.m12() * ny + rigidTransform.m22() * nz
				val nLenSq = outNx * outNx + outNy * outNy + outNz * outNz
				if (nLenSq > 1e-8f) {
					val invLen = 1.0f / sqrt(nLenSq)
					dstNorm[pIdx] = outNx * invLen
					dstNorm[pIdx + 1] = outNy * invLen
					dstNorm[pIdx + 2] = outNz * invLen
				}
			}
		}
	}
}
