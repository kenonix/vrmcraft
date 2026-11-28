package com.vrmcraft.animation;

import com.vrmcraft.vrm.VrmExpressionData;
import com.vrmcraft.vrm.VrmMeshData;
import com.vrmcraft.vrm.VrmModelData;
import com.vrmcraft.vrm.VrmNodeData;
import org.joml.Matrix4f;

import java.util.Map;

/**
 * Evaluates morph targets (expressions/blink) and CPU linear blend skinning for all meshes.
 */
public final class CpuSkinner {
	private CpuSkinner() {
	}

	public static void skinAll(VrmSkeletonInstance instance) {
		VrmModelData model = instance.model;

		// Accumulate active morph weights per (meshIndex -> morphTargetIndex -> weight)
		for (int nodeIdx = 0; nodeIdx < model.nodes.size(); nodeIdx++) {
			VrmNodeData node = model.nodes.get(nodeIdx);
			if (node.meshIndex < 0 || node.meshIndex >= model.meshes.size()) {
				continue;
			}
			VrmMeshData mesh = model.meshes.get(node.meshIndex);
			Matrix4f[] joints = (node.skinIndex >= 0 && node.skinIndex < instance.skinMatrices.length)
					? instance.skinMatrices[node.skinIndex]
					: null;
			Matrix4f rigidTransform = instance.worldMatrices[nodeIdx];

			for (int p = 0; p < mesh.primitives.size(); p++) {
				VrmMeshData.Primitive prim = mesh.primitives.get(p);
				VrmSkeletonInstance.SkinnedPrimitiveBuffer out = instance.skinnedBuffers.get(node.meshIndex).get(p);
				skinPrimitive(model, node.meshIndex, prim, joints, rigidTransform, instance.expressionWeights, out);
			}
		}
	}

	private static void skinPrimitive(
			VrmModelData model,
			int meshIndex,
			VrmMeshData.Primitive prim,
			Matrix4f[] skinMatrices,
			Matrix4f rigidTransform,
			Map<String, Float> exprWeights,
			VrmSkeletonInstance.SkinnedPrimitiveBuffer out
	) {
		int vCount = prim.getVertexCount();
		float[] srcPos = prim.positions;
		float[] srcNorm = prim.normals;
		float[] dstPos = out.positions;
		float[] dstNorm = out.normals;

		System.arraycopy(srcPos, 0, dstPos, 0, srcPos.length);
		System.arraycopy(srcNorm, 0, dstNorm, 0, srcNorm.length);

		// 1. Apply morph targets
		if (!prim.morphTargets.isEmpty() && !exprWeights.isEmpty()) {
			for (Map.Entry<String, Float> entry : exprWeights.entrySet()) {
				float exprW = entry.getValue();
				if (exprW <= 1e-4f) {
					continue;
				}
				VrmExpressionData expr = model.expressions.get(entry.getKey());
				if (expr == null) {
					continue;
				}
				float effScale = expr.isBinary ? (exprW >= 0.5f ? 1f : 0f) : exprW;
				if (effScale <= 1e-4f) {
					continue;
				}
				for (VrmExpressionData.MorphBind bind : expr.morphBinds) {
					if (bind.meshIndex != meshIndex || bind.morphTargetIndex < 0 || bind.morphTargetIndex >= prim.morphTargets.size()) {
						continue;
					}
					float w = bind.weight * effScale;
					VrmMeshData.MorphTarget mt = prim.morphTargets.get(bind.morphTargetIndex);
					for (int i = 0; i < dstPos.length; i++) {
						dstPos[i] += mt.positionDeltas[i] * w;
						dstNorm[i] += mt.normalDeltas[i] * w;
					}
				}
			}
		}

		// 2. Linear Blend Skinning (or rigid node transform if unskinned)
		if (skinMatrices != null && skinMatrices.length > 0) {
			int[] joints = prim.joints;
			float[] weights = prim.weights;
			int maxJoint = skinMatrices.length;

			for (int v = 0; v < vCount; v++) {
				int pIdx = v * 3;
				int jBase = v * 4;

				float px = dstPos[pIdx];
				float py = dstPos[pIdx + 1];
				float pz = dstPos[pIdx + 2];

				float nx = dstNorm[pIdx];
				float ny = dstNorm[pIdx + 1];
				float nz = dstNorm[pIdx + 2];

				float outPx = 0f, outPy = 0f, outPz = 0f;
				float outNx = 0f, outNy = 0f, outNz = 0f;

				for (int k = 0; k < 4; k++) {
					float w = weights[jBase + k];
					if (w <= 1e-5f) {
						continue;
					}
					int jIdx = joints[jBase + k];
					if (jIdx < 0 || jIdx >= maxJoint) {
						continue;
					}
					Matrix4f m = skinMatrices[jIdx];
					outPx += (m.m00() * px + m.m10() * py + m.m20() * pz + m.m30()) * w;
					outPy += (m.m01() * px + m.m11() * py + m.m21() * pz + m.m31()) * w;
					outPz += (m.m02() * px + m.m12() * py + m.m22() * pz + m.m32()) * w;

					outNx += (m.m00() * nx + m.m10() * ny + m.m20() * nz) * w;
					outNy += (m.m01() * nx + m.m11() * ny + m.m21() * nz) * w;
					outNz += (m.m02() * nx + m.m12() * ny + m.m22() * nz) * w;
				}

				dstPos[pIdx] = outPx;
				dstPos[pIdx + 1] = outPy;
				dstPos[pIdx + 2] = outPz;

				float nLenSq = outNx * outNx + outNy * outNy + outNz * outNz;
				if (nLenSq > 1e-8f) {
					float invLen = (float) (1.0 / Math.sqrt(nLenSq));
					dstNorm[pIdx] = outNx * invLen;
					dstNorm[pIdx + 1] = outNy * invLen;
					dstNorm[pIdx + 2] = outNz * invLen;
				} else {
					dstNorm[pIdx] = 0f;
					dstNorm[pIdx + 1] = 1f;
					dstNorm[pIdx + 2] = 0f;
				}
			}
		} else {
			for (int v = 0; v < vCount; v++) {
				int pIdx = v * 3;
				float px = dstPos[pIdx];
				float py = dstPos[pIdx + 1];
				float pz = dstPos[pIdx + 2];

				dstPos[pIdx] = rigidTransform.m00() * px + rigidTransform.m10() * py + rigidTransform.m20() * pz + rigidTransform.m30();
				dstPos[pIdx + 1] = rigidTransform.m01() * px + rigidTransform.m11() * py + rigidTransform.m21() * pz + rigidTransform.m31();
				dstPos[pIdx + 2] = rigidTransform.m02() * px + rigidTransform.m12() * py + rigidTransform.m22() * pz + rigidTransform.m32();

				float nx = dstNorm[pIdx];
				float ny = dstNorm[pIdx + 1];
				float nz = dstNorm[pIdx + 2];
				float outNx = rigidTransform.m00() * nx + rigidTransform.m10() * ny + rigidTransform.m20() * nz;
				float outNy = rigidTransform.m01() * nx + rigidTransform.m11() * ny + rigidTransform.m21() * nz;
				float outNz = rigidTransform.m02() * nx + rigidTransform.m12() * ny + rigidTransform.m22() * nz;
				float nLenSq = outNx * outNx + outNy * outNy + outNz * outNz;
				if (nLenSq > 1e-8f) {
					float invLen = (float) (1.0 / Math.sqrt(nLenSq));
					dstNorm[pIdx] = outNx * invLen;
					dstNorm[pIdx + 1] = outNy * invLen;
					dstNorm[pIdx + 2] = outNz * invLen;
				}
			}
		}
	}
}
