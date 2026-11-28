package com.vrmcraft.vrm;

import org.joml.Matrix4f;

public final class VrmSkinData {
	public final int[] joints;
	public final Matrix4f[] inverseBindMatrices;
	public final int skeletonNodeIndex;

	public VrmSkinData(int[] joints, Matrix4f[] inverseBindMatrices, int skeletonNodeIndex) {
		this.joints = joints;
		this.inverseBindMatrices = inverseBindMatrices;
		this.skeletonNodeIndex = skeletonNodeIndex;
	}
}
