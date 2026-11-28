package com.vrmcraft.vrm;

import java.util.ArrayList;
import java.util.List;

public final class VrmExpressionData {
	public static final class MorphBind {
		public final int meshIndex;
		public final int morphTargetIndex;
		public final float weight;

		public MorphBind(int meshIndex, int morphTargetIndex, float weight) {
			this.meshIndex = meshIndex;
			this.morphTargetIndex = morphTargetIndex;
			this.weight = weight;
		}
	}

	public final String name;
	public final boolean isBinary;
	public final List<MorphBind> morphBinds = new ArrayList<>();

	public VrmExpressionData(String name, boolean isBinary) {
		this.name = name;
		this.isBinary = isBinary;
	}
}
