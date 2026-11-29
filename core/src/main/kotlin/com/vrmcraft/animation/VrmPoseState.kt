package com.vrmcraft.animation

/**
 * Snapshot of Minecraft player animation & physics inputs used to pose a VRM skeleton.
 */
class VrmPoseState {
	@JvmField var headYawRad: Float = 0f
	@JvmField var headPitchRad: Float = 0f
	@JvmField var bodyYawDeg: Float = 0f

	@JvmField var walkPosition: Float = 0f
	@JvmField var walkSpeed: Float = 0f
	@JvmField var ageInTicks: Float = 0f

	@JvmField var isCrouching: Boolean = false
	@JvmField var isSprinting: Boolean = false
	@JvmField var onGround: Boolean = true
	@JvmField var verticalVelocity: Float = 0f
	@JvmField var isCreativeFlying: Boolean = false
	@JvmField var isSwimming: Boolean = false
	@JvmField var isFallFlying: Boolean = false
	@JvmField var isPassenger: Boolean = false
	@JvmField var isSleeping: Boolean = false
	@JvmField var isUsingItem: Boolean = false
	@JvmField var mainHandRight: Boolean = true
	@JvmField var useMainHand: Boolean = true

	@JvmField var leftArmPose: ArmPose = ArmPose.EMPTY
	@JvmField var rightArmPose: ArmPose = ArmPose.EMPTY
	@JvmField var attackProgress: Float = 0f
	@JvmField var attackMainHand: Boolean = true
	@JvmField var ticksUsingItem: Int = 0
	@JvmField var maxCrossbowChargeDuration: Float = 25f

	@JvmField var swimAmount: Float = 0f
	@JvmField var fallFlyingScale: Float = 0f
	@JvmField var isInWater: Boolean = false
	@JvmField var hurtTime: Float = 0f
	@JvmField var deltaSeconds: Float = 1f / 60f

	// World-space position of the entity for SpringBone inertia
	@JvmField var worldX: Double = 0.0
	@JvmField var worldY: Double = 0.0
	@JvmField var worldZ: Double = 0.0

	@JvmField var firstPersonHiddenHead: Boolean = false
	@JvmField var lockFrontHair: Boolean = true
	@JvmField var hairBodyCollision: Boolean = true
	@JvmField var sitOffsetY: Float = 0.0f

	// Firearm / TaCZ pose state
	@JvmField var holdingGun: Boolean = false
	@JvmField var gunIsPistol: Boolean = false
	@JvmField var gunAimProgress: Float = 0.0f
	@JvmField var gunSprintTime: Float = 0.0f
	@JvmField var gunReloading: Boolean = false
	@JvmField var gunRecoil: Float = 0.0f

	enum class ArmPose {
		EMPTY,
		ITEM,
		BLOCK,
		BOW,
		CROSSBOW_CHARGE,
		CROSSBOW_HOLD,
		SPEAR,
		SPYGLASS,
		GUN_HOLD
	}
}
