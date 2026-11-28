package com.vrmcraft.vrm;

public final class VrmMaterialData {
	public enum AlphaMode {
		OPAQUE,
		MASK,
		BLEND
	}

	public final String name;
	public float r = 1f;
	public float g = 1f;
	public float b = 1f;
	public float a = 1f;
	public int baseColorTextureIndex = -1;
	public AlphaMode alphaMode = AlphaMode.OPAQUE;
	public float alphaCutoff = 0.5f;
	public boolean doubleSided = false;
	public boolean unlit = false;

	public VrmMaterialData(String name) {
		this.name = name != null ? name : "default";
	}
}
