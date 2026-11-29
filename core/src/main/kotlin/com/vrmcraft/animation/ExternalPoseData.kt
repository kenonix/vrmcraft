package com.vrmcraft.animation

import com.vrmcraft.vrm.HumanoidBone
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.EnumMap

/**
 * Model-space skeletal pose extracted from an external animation mod (e.g. Epic Fight or playerAnimator)
 * in standard -Z forward / +Y up / +X right coordinates.
 */
class ExternalPoseData {
	@JvmField val worldDeltaRotations: EnumMap<HumanoidBone, Quaternionf> = EnumMap(HumanoidBone::class.java)
	@JvmField val rootTranslation: Vector3f = Vector3f()
	@JvmField var armsRestPoseDown: Boolean = true
	@JvmField var hasCustomBodyYaw: Boolean = false
	@JvmField var customBodyYawDeg: Float = 0.0f
	@JvmField var rightToolExtraRot: Quaternionf? = null
	@JvmField var leftToolExtraRot: Quaternionf? = null
	@JvmField var efPatch: Any? = null
	@JvmField var efArmature: Any? = null
	@JvmField var efPose: Any? = null
	@JvmField var efLayerPoseMatrices: Array<Any?>? = null
	@JvmField var efPosedMatrices: Array<Any?>? = null
	@JvmField var hasEfHandPositions: Boolean = false
	@JvmField val efChestPos: Vector3f = Vector3f()
	@JvmField val efRightToolPos: Vector3f = Vector3f()
	@JvmField val efLeftToolPos: Vector3f = Vector3f()
}
