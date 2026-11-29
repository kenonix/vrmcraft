package com.vrmcraft.vrm

class VrmMeshData(name: String?) {
	class MorphTarget(
		@JvmField val positionDeltas: FloatArray,
		@JvmField val normalDeltas: FloatArray
	)

	class Primitive(
		@JvmField val positions: FloatArray,
		@JvmField val normals: FloatArray,
		@JvmField val texCoords: FloatArray,
		@JvmField val joints: IntArray,
		@JvmField val weights: FloatArray,
		@JvmField val indices: IntArray,
		@JvmField val materialIndex: Int
	) {
		@JvmField val morphTargets: MutableList<MorphTarget> = ArrayList()

		val vertexCount: Int
			get() = positions.size / 3
	}

	@JvmField val name: String = name ?: "mesh"
	@JvmField val primitives: MutableList<Primitive> = ArrayList()
}
