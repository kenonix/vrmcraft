package com.vrmcraft.animation;

import com.vrmcraft.vrm.HumanoidBone;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.EnumMap;

/**
 * Model-space skeletal pose extracted from an external animation mod (e.g. Epic Fight or playerAnimator)
 * in standard -Z forward / +Y up / +X right coordinates.
 */
public final class ExternalPoseData {
	public final EnumMap<HumanoidBone, Quaternionf> worldDeltaRotations = new EnumMap<>(HumanoidBone.class);
	public final Vector3f rootTranslation = new Vector3f();
	public boolean armsRestPoseDown = true;
	public boolean hasCustomBodyYaw = false;
	public float customBodyYawDeg = 0.0f;
	public Quaternionf rightToolExtraRot = null;
	public Quaternionf leftToolExtraRot = null;
	public Object efPatch = null;
	public Object efArmature = null;
	public Object efPose = null;
	public Object[] efLayerPoseMatrices = null;
	public Object[] efPosedMatrices = null;
	public boolean hasEfHandPositions = false;
	public final Vector3f efChestPos = new Vector3f();
	public final Vector3f efRightToolPos = new Vector3f();
	public final Vector3f efLeftToolPos = new Vector3f();
}
