package com.vrmcraft.vrm;

import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

public final class VrmSpringBoneData {
	public static final class Collider {
		public final int nodeIndex;
		public final Vector3f offset;
		public final Vector3f tail;
		public final float radius;
		public final boolean isCapsule;

		public Collider(int nodeIndex, Vector3f offset, Vector3f tail, float radius, boolean isCapsule) {
			this.nodeIndex = nodeIndex;
			this.offset = offset;
			this.tail = tail;
			this.radius = radius;
			this.isCapsule = isCapsule;
		}
	}

	public static final class ColliderGroup {
		public final List<Integer> colliderIndices = new ArrayList<>();
	}

	public static final class Joint {
		public final int nodeIndex;
		public final float hitRadius;
		public final float stiffness;
		public final float gravityPower;
		public final Vector3f gravityDir;
		public final float dragForce;

		public Joint(int nodeIndex, float hitRadius, float stiffness, float gravityPower, Vector3f gravityDir, float dragForce) {
			this.nodeIndex = nodeIndex;
			this.hitRadius = hitRadius;
			this.stiffness = stiffness;
			this.gravityPower = gravityPower;
			this.gravityDir = gravityDir;
			this.dragForce = dragForce;
		}
	}

	public static final class SpringChain {
		public final String name;
		public final int centerNodeIndex;
		public final List<Joint> joints = new ArrayList<>();
		public final List<Integer> colliderGroupIndices = new ArrayList<>();

		public SpringChain(String name, int centerNodeIndex) {
			this.name = name != null ? name : "spring";
			this.centerNodeIndex = centerNodeIndex;
		}
	}

	public final List<Collider> colliders = new ArrayList<>();
	public final List<ColliderGroup> colliderGroups = new ArrayList<>();
	public final List<SpringChain> chains = new ArrayList<>();
}
