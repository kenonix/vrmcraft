package com.vrmcraft.vrm

class VrmMaterialData(name: String?) {
	enum class AlphaMode {
		OPAQUE,
		MASK,
		BLEND
	}

	@JvmField val name: String = name ?: "default"
	@JvmField var r: Float = 1f
	@JvmField var g: Float = 1f
	@JvmField var b: Float = 1f
	@JvmField var a: Float = 1f
	@JvmField var baseColorTextureIndex: Int = -1
	@JvmField var alphaMode: AlphaMode = AlphaMode.OPAQUE
	@JvmField var alphaCutoff: Float = 0.5f
	@JvmField var doubleSided: Boolean = false
	@JvmField var unlit: Boolean = false
}
