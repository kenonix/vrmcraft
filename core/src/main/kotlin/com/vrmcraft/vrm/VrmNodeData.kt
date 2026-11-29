package com.vrmcraft.vrm

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

class VrmNodeData(
	@JvmField val index: Int,
	name: String?
) {
	@JvmField val name: String = name ?: "node_$index"
	@JvmField var parentIndex: Int = -1
	@JvmField val children: MutableList<Int> = ArrayList()
	@JvmField val restTranslation: Vector3f = Vector3f()
	@JvmField val restRotation: Quaternionf = Quaternionf()
	@JvmField val restScale: Vector3f = Vector3f(1f, 1f, 1f)
	@JvmField val restLocalMatrix: Matrix4f = Matrix4f()
	@JvmField var meshIndex: Int = -1
	@JvmField var skinIndex: Int = -1

	fun computeRestLocalMatrix() {
		restLocalMatrix.identity()
			.translate(restTranslation)
			.rotate(restRotation)
			.scale(restScale)
	}
}
