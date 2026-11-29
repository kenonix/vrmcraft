package com.vrmcraft.vrm

import org.joml.Vector3f

class VrmSpringBoneData {
	class Collider(
		@JvmField val nodeIndex: Int,
		@JvmField val offset: Vector3f,
		@JvmField val tail: Vector3f,
		@JvmField val radius: Float,
		@JvmField val isCapsule: Boolean
	)

	class ColliderGroup {
		@JvmField val colliderIndices: MutableList<Int> = ArrayList()
	}

	class Joint(
		@JvmField val nodeIndex: Int,
		@JvmField val hitRadius: Float,
		@JvmField val stiffness: Float,
		@JvmField val gravityPower: Float,
		@JvmField val gravityDir: Vector3f,
		@JvmField val dragForce: Float
	)

	class SpringChain(
		name: String?,
		@JvmField val centerNodeIndex: Int
	) {
		@JvmField val name: String = name ?: "spring"
		@JvmField val joints: MutableList<Joint> = ArrayList()
		@JvmField val colliderGroupIndices: MutableList<Int> = ArrayList()
	}

	@JvmField val colliders: MutableList<Collider> = ArrayList()
	@JvmField val colliderGroups: MutableList<ColliderGroup> = ArrayList()
	@JvmField val chains: MutableList<SpringChain> = ArrayList()
}
