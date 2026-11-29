package com.vrmcraft.vrm

import org.joml.Matrix4f

class VrmSkinData(
	@JvmField val joints: IntArray,
	@JvmField val inverseBindMatrices: Array<Matrix4f>,
	@JvmField val skeletonNodeIndex: Int
)
