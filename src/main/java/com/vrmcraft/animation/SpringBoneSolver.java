package com.vrmcraft.animation;

import com.vrmcraft.vrm.HumanoidBone;
import com.vrmcraft.vrm.VrmModelData;
import com.vrmcraft.vrm.VrmNodeData;
import com.vrmcraft.vrm.VrmSpringBoneData;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Verlet integration solver for VRM 0.x and VRM 1.0 SpringBones with sphere/capsule colliders.
 */
public final class SpringBoneSolver {
	public static final class JointState {
		public final Vector3f currentTail = new Vector3f();
		public final Vector3f prevTail = new Vector3f();
		public final Vector3f restBoneAxis = new Vector3f(0f, -1f, 0f);
		public float boneLength = 0.07f;
		public boolean initialized = false;
	}

	public static final class SpringState {
		public final List<List<JointState>> chainJoints = new ArrayList<>();
		public final List<Boolean> chainVerticalOnly = new ArrayList<>();

		public SpringState(VrmModelData model, Matrix4f[] restWorld) {
			int chestNode = model.getHumanoidNode(HumanoidBone.CHEST);
			int upperChestNode = model.getHumanoidNode(HumanoidBone.UPPER_CHEST);
			int spineNode = model.getHumanoidNode(HumanoidBone.SPINE);

			for (VrmSpringBoneData.SpringChain chain : model.springBoneData.chains) {
				List<JointState> joints = new ArrayList<>(chain.joints.size());
				boolean verticalOnly = isBustOrChestChainName(chain.name);

				for (int i = 0; i < chain.joints.size(); i++) {
					JointState js = new JointState();
					int nodeIdx = chain.joints.get(i).nodeIndex;
					VrmNodeData node = model.nodes.get(nodeIdx);
					if (isBustOrChestChainName(node.name)) {
						verticalOnly = true;
					}

					Vector3f headPos = new Vector3f();
					restWorld[nodeIdx].getTranslation(headPos);

					Vector3f tailPos = new Vector3f();
					int nextNode = (i + 1 < chain.joints.size())
							? chain.joints.get(i + 1).nodeIndex
							: (node.children.isEmpty() ? -1 : node.children.get(0));
					if (nextNode >= 0 && nextNode < restWorld.length) {
						restWorld[nextNode].getTranslation(tailPos);
					} else {
						// Default 7cm extension along node's local -Y axis
						Vector3f offset = new Vector3f(0f, -0.07f, 0f);
						restWorld[nodeIdx].transformDirection(offset);
						tailPos.set(headPos).add(offset);
					}

					Vector3f diff = new Vector3f(tailPos).sub(headPos);
					float len = diff.length();
					if (len < 1e-4f) {
						len = 0.07f;
						diff.set(0f, -len, 0f);
					}
					js.boneLength = len;

					// Structural detection for unnamed chest/bust spring chains pointing forward off chest/upperChest
					if (i == 0 && !verticalOnly && !isNonBustAccessoryName(node.name) && !isNonBustAccessoryName(chain.name)) {
						int p = node.parentIndex;
						int hops = 0;
						boolean underChest = false;
						while (p >= 0 && hops < 3) {
							if (p == chestNode || p == upperChestNode || p == spineNode) {
								underChest = true;
								break;
							}
							p = model.nodes.get(p).parentIndex;
							hops++;
						}
						if (underChest) {
							Vector3f restDir = new Vector3f(diff).normalize();
							if (Math.abs(restDir.z) > Math.abs(restDir.y) * 1.1f && Math.abs(restDir.z) > 0.4f) {
								verticalOnly = true;
							}
						}
					}

					// Rest bone axis in bone's local direction
					Matrix4f invNode = new Matrix4f(restWorld[nodeIdx]).invert();
					Vector3f localTail = new Vector3f(tailPos);
					invNode.transformPosition(localTail);
					if (localTail.lengthSquared() > 1e-8f) {
						js.restBoneAxis.set(localTail).normalize();
					}
					js.currentTail.set(tailPos);
					js.prevTail.set(tailPos);
					joints.add(js);
				}
				chainJoints.add(joints);
				chainVerticalOnly.add(verticalOnly);
			}
		}

		private static boolean isBustOrChestChainName(String name) {
			if (name == null || name.isEmpty()) {
				return false;
			}
			String lower = name.toLowerCase(Locale.ROOT);
			return lower.contains("bust")
					|| lower.contains("breast")
					|| lower.contains("boob")
					|| lower.contains("oppai")
					|| lower.contains("mune")
					|| lower.contains("胸")
					|| lower.contains("バスト")
					|| lower.contains("おっぱい");
		}

		private static boolean isNonBustAccessoryName(String name) {
			if (name == null || name.isEmpty()) {
				return false;
			}
			String lower = name.toLowerCase(Locale.ROOT);
			return lower.contains("hair")
					|| lower.contains("ribbon")
					|| lower.contains("tie")
					|| lower.contains("scarf")
					|| lower.contains("cape")
					|| lower.contains("wing")
					|| lower.contains("skirt")
					|| lower.contains("sleeve")
					|| lower.contains("collar");
		}
	}

	private SpringBoneSolver() {
	}

	public static void solve(VrmSkeletonInstance instance, VrmPoseState poseState) {
		VrmModelData model = instance.model;
		VrmSpringBoneData sb = model.springBoneData;
		if (sb.chains.isEmpty()) {
			return;
		}

		float dt = Math.min(0.05f, Math.max(0.001f, poseState.deltaSeconds));
		float dtSq = dt * dt;

		// Compute entity world inertia in model space
		Vector3f inertiaModel = new Vector3f();
		if (instance.hasPrevWorldPos) {
			double dx = poseState.worldX - instance.prevWorldX;
			double dy = poseState.worldY - instance.prevWorldY;
			double dz = poseState.worldZ - instance.prevWorldZ;
			if (dx * dx + dy * dy + dz * dz < 9.0) { // ignore teleports
				// Convert world delta into entity facing-aligned model space
				double yawRad = Math.toRadians(180.0 - poseState.bodyYawDeg);
				double cos = Math.cos(yawRad);
				double sin = Math.sin(yawRad);
				// Inverse Y-rotation by yawRad
				float localX = (float) (dx * cos - dz * sin);
				float localZ = (float) (dx * sin + dz * cos);
				float localY = (float) dy;
				// If model is VRM 1.0 (which gets rotated 180° around Y at render time), invert X & Z
				if (model.version == com.vrmcraft.vrm.VrmVersion.VRM_1_0) {
					localX = -localX;
					localZ = -localZ;
				}
				// Moving entity forward causes tails to trail backward (-delta)
				inertiaModel.set(-localX, -localY, -localZ).mul(0.65f);
			} else {
				resetAll(instance);
			}
		}
		instance.prevWorldX = poseState.worldX;
		instance.prevWorldY = poseState.worldY;
		instance.prevWorldZ = poseState.worldZ;
		instance.hasPrevWorldPos = true;

		// Reusable temporaries
		Vector3f headPos = new Vector3f();
		Vector3f nextTail = new Vector3f();
		Vector3f stiffnessForce = new Vector3f();
		Vector3f externalForce = new Vector3f();
		Vector3f colCenter = new Vector3f();
		Vector3f colTail = new Vector3f();
		Vector3f currentDir = new Vector3f();
		Vector3f targetDir = new Vector3f();
		Vector3f restTailWorld = new Vector3f();
		Vector3f verticalInertia = new Vector3f();
		Quaternionf parentRot = new Quaternionf();
		Quaternionf deltaRot = new Quaternionf();
		Matrix4f localMat = new Matrix4f();

		for (int c = 0; c < sb.chains.size(); c++) {
			VrmSpringBoneData.SpringChain chain = sb.chains.get(c);
			List<JointState> jointStates = instance.springState.chainJoints.get(c);
			boolean verticalOnly = instance.springState.chainVerticalOnly.get(c);

			for (int j = 0; j < chain.joints.size(); j++) {
				VrmSpringBoneData.Joint joint = chain.joints.get(j);
				JointState js = jointStates.get(j);
				int nodeIdx = joint.nodeIndex;
				VrmNodeData node = model.nodes.get(nodeIdx);

				// Update current joint's world matrix from its parent
				if (node.parentIndex >= 0) {
					localMat.identity()
							.translate(instance.localTranslations[nodeIdx])
							.rotate(node.restRotation)
							.scale(instance.localScales[nodeIdx]);
					instance.worldMatrices[nodeIdx].set(instance.worldMatrices[node.parentIndex]).mul(localMat);
				}

				instance.worldMatrices[nodeIdx].getTranslation(headPos);
				if (!js.initialized) {
					Vector3f initTail = new Vector3f(js.restBoneAxis).mul(js.boneLength);
					instance.worldMatrices[nodeIdx].transformDirection(initTail);
					js.currentTail.set(headPos).add(initTail);
					js.prevTail.set(js.currentTail);
					js.initialized = true;
				}

				if (node.parentIndex >= 0) {
					instance.worldMatrices[node.parentIndex].getUnnormalizedRotation(parentRot).normalize();
				} else {
					parentRot.identity();
				}

				// Stiffness pulls back toward rest orientation relative to parent
				stiffnessForce.set(js.restBoneAxis);
				node.restRotation.transform(stiffnessForce);
				parentRot.transform(stiffnessForce);
				restTailWorld.set(stiffnessForce).mul(js.boneLength).add(headPos);

				float effStiffness = verticalOnly ? Math.max(joint.stiffness, 1.4f) : joint.stiffness;
				stiffnessForce.mul(effStiffness * dtSq * 60f);

				float effGravity = verticalOnly ? Math.min(joint.gravityPower, 0.25f) : joint.gravityPower;
				externalForce.set(joint.gravityDir).mul(effGravity * dtSq * 25f);

				Vector3f activeInertia = verticalOnly
						? verticalInertia.set(0f, inertiaModel.y * 0.55f, 0f)
						: inertiaModel;

				float effDrag = verticalOnly ? Math.max(joint.dragForce, 0.45f) : joint.dragForce;
				Vector3f vel = new Vector3f(js.currentTail).sub(js.prevTail).mul(1f - clamp(effDrag, 0f, 0.99f));
				nextTail.set(js.currentTail).add(vel).add(activeInertia).add(stiffnessForce).add(externalForce);

				if (verticalOnly) {
					// Lock lateral X and depth Z to the chest's rest sagittal plane so bust only bounces vertically
					float maxDown = js.boneLength * 0.14f;
					float maxUp = js.boneLength * 0.18f;
					nextTail.x = restTailWorld.x;
					nextTail.z = restTailWorld.z;
					nextTail.y = clamp(nextTail.y, restTailWorld.y - maxDown, restTailWorld.y + maxUp);
				}

				// Constrain length
				constrainLength(headPos, nextTail, js.boneLength);

				// Resolve colliders
				for (int cgIdx : chain.colliderGroupIndices) {
					if (cgIdx < 0 || cgIdx >= sb.colliderGroups.size()) {
						continue;
					}
					VrmSpringBoneData.ColliderGroup cg = sb.colliderGroups.get(cgIdx);
					for (int colIdx : cg.colliderIndices) {
						if (colIdx < 0 || colIdx >= sb.colliders.size()) {
							continue;
						}
						VrmSpringBoneData.Collider col = sb.colliders.get(colIdx);
						if (col.nodeIndex < 0 || col.nodeIndex >= instance.worldMatrices.length) {
							continue;
						}
						Matrix4f colMat = instance.worldMatrices[col.nodeIndex];
						colMat.transformPosition(col.offset, colCenter);
						float minRadius = joint.hitRadius + col.radius;
						if (col.isCapsule) {
							colMat.transformPosition(col.tail, colTail);
							resolveCapsuleCollider(nextTail, colCenter, colTail, minRadius);
						} else {
							resolveSphereCollider(nextTail, colCenter, minRadius);
						}
						constrainLength(headPos, nextTail, js.boneLength);
					}
				}

				js.prevTail.set(js.currentTail);
				js.currentTail.set(nextTail);

				// Compute rotation from rest world bone direction to simulated bone direction
				currentDir.set(js.restBoneAxis);
				instance.worldMatrices[nodeIdx].transformDirection(currentDir);
				if (currentDir.lengthSquared() > 1e-8f) {
					currentDir.normalize();
				}
				targetDir.set(nextTail).sub(headPos);
				if (targetDir.lengthSquared() > 1e-8f) {
					targetDir.normalize();
					deltaRot.rotationTo(currentDir, targetDir);
					Quaternionf newWorldRot = new Quaternionf();
					instance.worldMatrices[nodeIdx].getUnnormalizedRotation(newWorldRot).normalize();
					newWorldRot.premul(deltaRot).normalize();

					// Convert back to local rotation
					Quaternionf newLocalRot = new Quaternionf(parentRot).conjugate().mul(newWorldRot).normalize();
					instance.localRotations[nodeIdx].set(newLocalRot);

					// Recompute node's world matrix so child joints see the updated parent rotation
					localMat.identity()
							.translate(instance.localTranslations[nodeIdx])
							.rotate(newLocalRot)
							.scale(instance.localScales[nodeIdx]);
					if (node.parentIndex >= 0) {
						instance.worldMatrices[nodeIdx].set(instance.worldMatrices[node.parentIndex]).mul(localMat);
					} else {
						instance.worldMatrices[nodeIdx].set(localMat);
					}
				}
			}
		}

		// Propagate updated spring bone rotations to tip/child nodes
		instance.updateWorldMatrices();
	}

	private static void resetAll(VrmSkeletonInstance instance) {
		for (List<JointState> list : instance.springState.chainJoints) {
			for (JointState js : list) {
				js.initialized = false;
			}
		}
	}

	private static void constrainLength(Vector3f headPos, Vector3f tailPos, float boneLength) {
		Vector3f dir = new Vector3f(tailPos).sub(headPos);
		float len = dir.length();
		if (len > 1e-6f) {
			dir.mul(boneLength / len);
		} else {
			dir.set(0f, -boneLength, 0f);
		}
		tailPos.set(headPos).add(dir);
	}

	private static void resolveSphereCollider(Vector3f tail, Vector3f center, float minRadius) {
		Vector3f diff = new Vector3f(tail).sub(center);
		float distSq = diff.lengthSquared();
		if (distSq < minRadius * minRadius) {
			float dist = (float) Math.sqrt(distSq);
			if (dist > 1e-6f) {
				diff.mul(minRadius / dist);
			} else {
				diff.set(0f, minRadius, 0f);
			}
			tail.set(center).add(diff);
		}
	}

	private static void resolveCapsuleCollider(Vector3f tail, Vector3f a, Vector3f b, float minRadius) {
		Vector3f ab = new Vector3f(b).sub(a);
		float abLenSq = ab.lengthSquared();
		float t = 0f;
		if (abLenSq > 1e-6f) {
			t = clamp(new Vector3f(tail).sub(a).dot(ab) / abLenSq, 0f, 1f);
		}
		Vector3f closest = new Vector3f(a).fma(t, ab);
		resolveSphereCollider(tail, closest, minRadius);
	}

	private static float clamp(float v, float min, float max) {
		return Math.max(min, Math.min(max, v));
	}
}
