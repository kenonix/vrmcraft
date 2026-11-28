package com.vrmcraft.vrm;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public enum HumanoidBone {
	HIPS("hips"),
	SPINE("spine"),
	CHEST("chest"),
	UPPER_CHEST("upperChest"),
	NECK("neck"),
	HEAD("head"),
	LEFT_EYE("leftEye"),
	RIGHT_EYE("rightEye"),
	JAW("jaw"),

	LEFT_UPPER_LEG("leftUpperLeg"),
	LEFT_LOWER_LEG("leftLowerLeg"),
	LEFT_FOOT("leftFoot"),
	LEFT_TOES("leftToes"),

	RIGHT_UPPER_LEG("rightUpperLeg"),
	RIGHT_LOWER_LEG("rightLowerLeg"),
	RIGHT_FOOT("rightFoot"),
	RIGHT_TOES("rightToes"),

	LEFT_SHOULDER("leftShoulder"),
	LEFT_UPPER_ARM("leftUpperArm"),
	LEFT_LOWER_ARM("leftLowerArm"),
	LEFT_HAND("leftHand"),

	RIGHT_SHOULDER("rightShoulder"),
	RIGHT_UPPER_ARM("rightUpperArm"),
	RIGHT_LOWER_ARM("rightLowerArm"),
	RIGHT_HAND("rightHand"),

	LEFT_THUMB_METACARPAL("leftThumbMetacarpal"),
	LEFT_THUMB_PROXIMAL("leftThumbProximal"),
	LEFT_THUMB_DISTAL("leftThumbDistal"),
	LEFT_INDEX_PROXIMAL("leftIndexProximal"),
	LEFT_INDEX_INTERMEDIATE("leftIndexIntermediate"),
	LEFT_INDEX_DISTAL("leftIndexDistal"),
	LEFT_MIDDLE_PROXIMAL("leftMiddleProximal"),
	LEFT_MIDDLE_INTERMEDIATE("leftMiddleIntermediate"),
	LEFT_MIDDLE_DISTAL("leftMiddleDistal"),
	LEFT_RING_PROXIMAL("leftRingProximal"),
	LEFT_RING_INTERMEDIATE("leftRingIntermediate"),
	LEFT_RING_DISTAL("leftRingDistal"),
	LEFT_LITTLE_PROXIMAL("leftLittleProximal"),
	LEFT_LITTLE_INTERMEDIATE("leftLittleIntermediate"),
	LEFT_LITTLE_DISTAL("leftLittleDistal"),

	RIGHT_THUMB_METACARPAL("rightThumbMetacarpal"),
	RIGHT_THUMB_PROXIMAL("rightThumbProximal"),
	RIGHT_THUMB_DISTAL("rightThumbDistal"),
	RIGHT_INDEX_PROXIMAL("rightIndexProximal"),
	RIGHT_INDEX_INTERMEDIATE("rightIndexIntermediate"),
	RIGHT_INDEX_DISTAL("rightIndexDistal"),
	RIGHT_MIDDLE_PROXIMAL("rightMiddleProximal"),
	RIGHT_MIDDLE_INTERMEDIATE("rightMiddleIntermediate"),
	RIGHT_MIDDLE_DISTAL("rightMiddleDistal"),
	RIGHT_RING_PROXIMAL("rightRingProximal"),
	RIGHT_RING_INTERMEDIATE("rightRingIntermediate"),
	RIGHT_RING_DISTAL("rightRingDistal"),
	RIGHT_LITTLE_PROXIMAL("rightLittleProximal"),
	RIGHT_LITTLE_INTERMEDIATE("rightLittleIntermediate"),
	RIGHT_LITTLE_DISTAL("rightLittleDistal");

	private static final Map<String, HumanoidBone> BY_NAME = new HashMap<>();

	static {
		for (HumanoidBone bone : values()) {
			BY_NAME.put(bone.vrmName.toLowerCase(Locale.ROOT), bone);
		}
		// VRM 0.x uses slightly different thumb bone names
		BY_NAME.put("leftthumbproximal", LEFT_THUMB_METACARPAL);
		BY_NAME.put("leftthumbintermediate", LEFT_THUMB_PROXIMAL);
		BY_NAME.put("rightthumbproximal", RIGHT_THUMB_METACARPAL);
		BY_NAME.put("rightthumbintermediate", RIGHT_THUMB_PROXIMAL);
	}

	private final String vrmName;

	HumanoidBone(String vrmName) {
		this.vrmName = vrmName;
	}

	public String getVrmName() {
		return vrmName;
	}

	public static HumanoidBone fromVrmName(String name) {
		if (name == null) {
			return null;
		}
		return BY_NAME.get(name.toLowerCase(Locale.ROOT));
	}
}
