package com.vrmcraft.vrm;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class VrmModelData {
	public static final class ImageData {
		public final byte[] bytes;
		public final String mimeType;

		public ImageData(byte[] bytes, String mimeType) {
			this.bytes = bytes;
			this.mimeType = mimeType;
		}
	}

	public final VrmVersion version;
	public final String title;
	public final String author;
	public final String sha256;

	public final List<VrmNodeData> nodes = new ArrayList<>();
	public final List<Integer> rootNodeIndices = new ArrayList<>();
	public final List<Integer> topologicalNodeOrder = new ArrayList<>();
	public final List<VrmMeshData> meshes = new ArrayList<>();
	public final List<VrmSkinData> skins = new ArrayList<>();
	public final List<VrmMaterialData> materials = new ArrayList<>();
	public final List<ImageData> images = new ArrayList<>();
	public final List<Integer> textureToImageIndex = new ArrayList<>();

	public final Map<HumanoidBone, Integer> humanoidBones = new EnumMap<>(HumanoidBone.class);
	public final Map<String, VrmExpressionData> expressions = new LinkedHashMap<>();
	public final VrmSpringBoneData springBoneData = new VrmSpringBoneData();

	public float modelHeightMeters = 1.6f;

	public VrmModelData(VrmVersion version, String title, String author, String sha256) {
		this.version = version;
		this.title = title != null && !title.isBlank() ? title : "VRM Avatar";
		this.author = author != null ? author : "";
		this.sha256 = sha256;
	}

	public int getHumanoidNode(HumanoidBone bone) {
		return humanoidBones.getOrDefault(bone, -1);
	}
}
