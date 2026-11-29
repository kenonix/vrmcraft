package com.vrmcraft.vrm

import java.util.EnumMap

class VrmModelData(
	@JvmField val version: VrmVersion,
	title: String?,
	author: String?,
	@JvmField val sha256: String
) {
	class ImageData(
		@JvmField val bytes: ByteArray,
		@JvmField val mimeType: String
	)

	@JvmField val title: String = if (!title.isNullOrBlank()) title else "VRM Avatar"
	@JvmField val author: String = author ?: ""

	@JvmField val nodes: MutableList<VrmNodeData> = ArrayList()
	@JvmField val rootNodeIndices: MutableList<Int> = ArrayList()
	@JvmField val topologicalNodeOrder: MutableList<Int> = ArrayList()
	@JvmField val meshes: MutableList<VrmMeshData> = ArrayList()
	@JvmField val skins: MutableList<VrmSkinData> = ArrayList()
	@JvmField val materials: MutableList<VrmMaterialData> = ArrayList()
	@JvmField val images: MutableList<ImageData> = ArrayList()
	@JvmField val textureToImageIndex: MutableList<Int> = ArrayList()

	@JvmField val humanoidBones: MutableMap<HumanoidBone, Int> = EnumMap(HumanoidBone::class.java)
	@JvmField val expressions: MutableMap<String, VrmExpressionData> = LinkedHashMap()
	@JvmField val springBoneData: VrmSpringBoneData = VrmSpringBoneData()

	@JvmField var modelHeightMeters: Float = 1.6f

	fun getHumanoidNode(bone: HumanoidBone): Int = humanoidBones[bone] ?: -1
}
