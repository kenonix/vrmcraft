package com.vrmcraft.vrm;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

public final class VrmNodeData {
	public final int index;
	public final String name;
	public int parentIndex = -1;
	public final List<Integer> children = new ArrayList<>();
	public final Vector3f restTranslation = new Vector3f();
	public final Quaternionf restRotation = new Quaternionf();
	public final Vector3f restScale = new Vector3f(1f, 1f, 1f);
	public final Matrix4f restLocalMatrix = new Matrix4f();
	public int meshIndex = -1;
	public int skinIndex = -1;

	public VrmNodeData(int index, String name) {
		this.index = index;
		this.name = name != null ? name : ("node_" + index);
	}

	public void computeRestLocalMatrix() {
		restLocalMatrix.identity()
				.translate(restTranslation)
				.rotate(restRotation)
				.scale(restScale);
	}
}
