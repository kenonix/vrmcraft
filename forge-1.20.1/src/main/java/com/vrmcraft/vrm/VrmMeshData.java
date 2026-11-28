package com.vrmcraft.vrm;

import java.util.ArrayList;
import java.util.List;

public final class VrmMeshData {
	public static final class MorphTarget {
		public final float[] positionDeltas;
		public final float[] normalDeltas;

		public MorphTarget(float[] positionDeltas, float[] normalDeltas) {
			this.positionDeltas = positionDeltas;
			this.normalDeltas = normalDeltas;
		}
	}

	public static final class Primitive {
		public final float[] positions;
		public final float[] normals;
		public final float[] texCoords;
		public final int[] joints;
		public final float[] weights;
		public final int[] indices;
		public final int materialIndex;
		public final List<MorphTarget> morphTargets = new ArrayList<>();

		public Primitive(
				float[] positions,
				float[] normals,
				float[] texCoords,
				int[] joints,
				float[] weights,
				int[] indices,
				int materialIndex
		) {
			this.positions = positions;
			this.normals = normals;
			this.texCoords = texCoords;
			this.joints = joints;
			this.weights = weights;
			this.indices = indices;
			this.materialIndex = materialIndex;
		}

		public int getVertexCount() {
			return positions.length / 3;
		}
	}

	public final String name;
	public final List<Primitive> primitives = new ArrayList<>();

	public VrmMeshData(String name) {
		this.name = name != null ? name : "mesh";
	}
}
