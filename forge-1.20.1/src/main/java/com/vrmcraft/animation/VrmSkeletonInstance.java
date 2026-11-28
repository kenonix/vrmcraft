package com.vrmcraft.animation;

import com.vrmcraft.vrm.HumanoidBone;
import com.vrmcraft.vrm.VrmMaterialData;
import com.vrmcraft.vrm.VrmMeshData;
import com.vrmcraft.vrm.VrmModelData;
import com.vrmcraft.vrm.VrmNodeData;
import com.vrmcraft.vrm.VrmSkinData;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Per-player runtime instance of a loaded {@link VrmModelData}: holds posed bone transforms,
 * skin matrices, Verlet spring bone state, expression weights, and CPU-skinned mesh buffers.
 */
public final class VrmSkeletonInstance {
	public static final class SkinnedPrimitiveBuffer {
		public final float[] positions;
		public final float[] normals;

		public SkinnedPrimitiveBuffer(int vertexCount) {
			this.positions = new float[vertexCount * 3];
			this.normals = new float[vertexCount * 3];
		}
	}

	public final VrmModelData model;

	// Current local transforms per node
	public final Vector3f[] localTranslations;
	public final Quaternionf[] localRotations;
	public final Vector3f[] localScales;

	// Rest world transforms & current world transforms (in VRM model space)
	public final Matrix4f[] restWorldMatrices;
	public final Quaternionf[] restWorldRotations;
	public final Matrix4f[] worldMatrices;

	// Skin matrices per skin index
	public final Matrix4f[][] skinMatrices;

	// Skinned vertex buffers per mesh -> primitive
	public final List<List<SkinnedPrimitiveBuffer>> skinnedBuffers = new ArrayList<>();

	// Precomputed mask of head/face vertices for shadowless anime face lighting
	public final List<List<boolean[]>> headVertexMasks = new ArrayList<>();

	// Active expression weights
	public final Map<String, Float> expressionWeights = new HashMap<>();
	public String manualExpression = "neutral";
	public boolean autoBlinkEnabled = true;
	public float blinkTimer = 0f;
	public float nextBlinkInterval = 3.5f;

	// SpringBone runtime state
	public final SpringBoneSolver.SpringState springState;

	// Smoothed locomotion state for natural transitions
	public float smoothedWalkSpeed = 0f;
	public float smoothedSprint = 0f;
	public float smoothedCrouch = 0f;
	public float smoothedSwim = 0f;
	public float smoothedFly = 0f;
	public float smoothedAir = 0f;
	public float airborneTime = 0f;

	// Measured rest leg segment lengths (in VRM meters) for exact ground-planted crouching
	public final float thighLength;
	public final float shinLength;

	// Previous world position for inertia
	public boolean hasPrevWorldPos = false;
	public double prevWorldX;
	public double prevWorldY;
	public double prevWorldZ;

	public VrmSkeletonInstance(VrmModelData model) {
		this.model = model;
		int n = model.nodes.size();
		this.localTranslations = new Vector3f[n];
		this.localRotations = new Quaternionf[n];
		this.localScales = new Vector3f[n];
		this.restWorldMatrices = new Matrix4f[n];
		this.restWorldRotations = new Quaternionf[n];
		this.worldMatrices = new Matrix4f[n];

		for (int i = 0; i < n; i++) {
			VrmNodeData node = model.nodes.get(i);
			localTranslations[i] = new Vector3f(node.restTranslation);
			localRotations[i] = new Quaternionf(node.restRotation);
			localScales[i] = new Vector3f(node.restScale);
			restWorldMatrices[i] = new Matrix4f();
			restWorldRotations[i] = new Quaternionf();
			worldMatrices[i] = new Matrix4f();
		}

		// Compute rest world matrices in topological order
		for (int nodeIdx : model.topologicalNodeOrder) {
			VrmNodeData node = model.nodes.get(nodeIdx);
			if (node.parentIndex >= 0) {
				restWorldMatrices[nodeIdx].set(restWorldMatrices[node.parentIndex]).mul(node.restLocalMatrix);
			} else {
				restWorldMatrices[nodeIdx].set(node.restLocalMatrix);
			}
			restWorldMatrices[nodeIdx].getUnnormalizedRotation(restWorldRotations[nodeIdx]).normalize();
			worldMatrices[nodeIdx].set(restWorldMatrices[nodeIdx]);
		}

		// Allocate skin matrices
		this.skinMatrices = new Matrix4f[model.skins.size()][];
		for (int s = 0; s < model.skins.size(); s++) {
			VrmSkinData skin = model.skins.get(s);
			this.skinMatrices[s] = new Matrix4f[skin.joints.length];
			for (int j = 0; j < skin.joints.length; j++) {
				this.skinMatrices[s][j] = new Matrix4f();
			}
		}

		// Allocate CPU skinning output buffers & precompute head/face vertex masks
		Set<Integer> headNodes = collectHeadNodes(model);
		Map<Integer, Integer> meshToSkin = new HashMap<>();
		for (VrmNodeData node : model.nodes) {
			if (node.meshIndex >= 0 && node.skinIndex >= 0) {
				meshToSkin.putIfAbsent(node.meshIndex, node.skinIndex);
			}
		}
		for (int m = 0; m < model.meshes.size(); m++) {
			VrmMeshData mesh = model.meshes.get(m);
			int skinIdx = meshToSkin.getOrDefault(m, -1);
			VrmSkinData skin = (skinIdx >= 0 && skinIdx < model.skins.size()) ? model.skins.get(skinIdx) : null;

			List<SkinnedPrimitiveBuffer> primBuffers = new ArrayList<>(mesh.primitives.size());
			List<boolean[]> maskList = new ArrayList<>(mesh.primitives.size());
			for (VrmMeshData.Primitive prim : mesh.primitives) {
				int vCount = prim.getVertexCount();
				primBuffers.add(new SkinnedPrimitiveBuffer(vCount));

				boolean[] mask = new boolean[vCount];
				VrmMaterialData mat = (prim.materialIndex >= 0 && prim.materialIndex < model.materials.size())
						? model.materials.get(prim.materialIndex)
						: null;
				boolean faceMat = mat != null && isFaceMaterialName(mat.name);
				for (int v = 0; v < vCount; v++) {
					if (faceMat) {
						mask[v] = true;
					} else if (skin != null) {
						int jBase = v * 4;
						float headWeight = 0f;
						for (int k = 0; k < 4; k++) {
							int j = prim.joints[jBase + k];
							if (j >= 0 && j < skin.joints.length && headNodes.contains(skin.joints[j])) {
								headWeight += prim.weights[jBase + k];
							}
						}
						mask[v] = headWeight > 0.35f;
					}
				}
				maskList.add(mask);
			}
			this.skinnedBuffers.add(primBuffers);
			this.headVertexMasks.add(maskList);
		}

		this.springState = new SpringBoneSolver.SpringState(model, restWorldMatrices);
		this.thighLength = measureBoneDistance(model, restWorldMatrices,
				com.vrmcraft.vrm.HumanoidBone.LEFT_UPPER_LEG, com.vrmcraft.vrm.HumanoidBone.LEFT_LOWER_LEG,
				com.vrmcraft.vrm.HumanoidBone.RIGHT_UPPER_LEG, com.vrmcraft.vrm.HumanoidBone.RIGHT_LOWER_LEG, 0.42f);
		this.shinLength = measureBoneDistance(model, restWorldMatrices,
				com.vrmcraft.vrm.HumanoidBone.LEFT_LOWER_LEG, com.vrmcraft.vrm.HumanoidBone.LEFT_FOOT,
				com.vrmcraft.vrm.HumanoidBone.RIGHT_LOWER_LEG, com.vrmcraft.vrm.HumanoidBone.RIGHT_FOOT, 0.42f);
	}

	private static float measureBoneDistance(
			VrmModelData model,
			Matrix4f[] restWorld,
			com.vrmcraft.vrm.HumanoidBone a1,
			com.vrmcraft.vrm.HumanoidBone b1,
			com.vrmcraft.vrm.HumanoidBone a2,
			com.vrmcraft.vrm.HumanoidBone b2,
			float fallback
	) {
		int na = model.getHumanoidNode(a1);
		int nb = model.getHumanoidNode(b1);
		if (na < 0 || nb < 0) {
			na = model.getHumanoidNode(a2);
			nb = model.getHumanoidNode(b2);
		}
		if (na >= 0 && nb >= 0) {
			Vector3f pa = new Vector3f();
			Vector3f pb = new Vector3f();
			restWorld[na].getTranslation(pa);
			restWorld[nb].getTranslation(pb);
			float d = pa.distance(pb);
			if (d > 0.05f && d < 2.0f) {
				return d;
			}
		}
		return fallback;
	}

	private static Set<Integer> collectHeadNodes(VrmModelData model) {
		Set<Integer> nodes = new HashSet<>();
		HumanoidBone[] bones = {
				HumanoidBone.HEAD,
				HumanoidBone.LEFT_EYE,
				HumanoidBone.RIGHT_EYE,
				HumanoidBone.JAW
		};
		for (HumanoidBone b : bones) {
			int idx = model.getHumanoidNode(b);
			if (idx >= 0) {
				nodes.add(idx);
			}
		}
		return nodes;
	}

	private static boolean isFaceMaterialName(String name) {
		if (name == null || name.isEmpty()) {
			return false;
		}
		String lower = name.toLowerCase(Locale.ROOT);
		return lower.contains("face")
				|| lower.contains("skin")
				|| lower.contains("eye")
				|| lower.contains("brow")
				|| lower.contains("lash")
				|| lower.contains("mouth")
				|| lower.contains("lip")
				|| lower.contains("cheek")
				|| lower.contains("tooth")
				|| lower.contains("teeth")
				|| lower.contains("tongue")
				|| lower.contains("顔")
				|| lower.contains("肌")
				|| lower.contains("目")
				|| lower.contains("口")
				|| lower.contains("眉")
				|| lower.contains("頬");
	}

	public void resetToRestPose() {
		for (int i = 0; i < model.nodes.size(); i++) {
			VrmNodeData node = model.nodes.get(i);
			localTranslations[i].set(node.restTranslation);
			localRotations[i].set(node.restRotation);
			localScales[i].set(node.restScale);
		}
	}

	public void updateWorldMatrices() {
		Matrix4f local = new Matrix4f();
		for (int nodeIdx : model.topologicalNodeOrder) {
			VrmNodeData node = model.nodes.get(nodeIdx);
			local.identity()
					.translate(localTranslations[nodeIdx])
					.rotate(localRotations[nodeIdx])
					.scale(localScales[nodeIdx]);
			if (node.parentIndex >= 0) {
				worldMatrices[nodeIdx].set(worldMatrices[node.parentIndex]).mul(local);
			} else {
				worldMatrices[nodeIdx].set(local);
			}
		}
	}

	public void updateSkinMatrices() {
		for (int s = 0; s < model.skins.size(); s++) {
			VrmSkinData skin = model.skins.get(s);
			for (int j = 0; j < skin.joints.length; j++) {
				int jointNode = skin.joints[j];
				if (jointNode >= 0 && jointNode < worldMatrices.length) {
					skinMatrices[s][j].set(worldMatrices[jointNode]).mul(skin.inverseBindMatrices[j]);
				} else {
					skinMatrices[s][j].identity();
				}
			}
		}
	}
}
