package com.vrmcraft.vrm

class VrmExpressionData(
	@JvmField val name: String,
	@JvmField val isBinary: Boolean
) {
	class MorphBind(
		@JvmField val meshIndex: Int,
		@JvmField val morphTargetIndex: Int,
		@JvmField val weight: Float
	)

	@JvmField val morphBinds: MutableList<MorphBind> = ArrayList()
}
