package com.vrmcraft.animation;

/**
 * Snapshot of Minecraft player animation & physics inputs used to pose a VRM skeleton.
 */
public final class VrmPoseState {
	public float headYawRad;
	public float headPitchRad;
	public float bodyYawDeg;

	public float walkPosition;
	public float walkSpeed;
	public float ageInTicks;

	public boolean isCrouching;
	public boolean isSprinting;
	public boolean onGround = true;
	public float verticalVelocity;
	public boolean isCreativeFlying;
	public boolean isSwimming;
	public boolean isFallFlying;
	public boolean isPassenger;
	public boolean isSleeping;
	public boolean isUsingItem;
	public boolean mainHandRight = true;
	public boolean useMainHand = true;

	public ArmPose leftArmPose = ArmPose.EMPTY;
	public ArmPose rightArmPose = ArmPose.EMPTY;
	public float attackProgress;
	public boolean attackMainHand = true;
	public int ticksUsingItem;
	public float maxCrossbowChargeDuration = 25f;

	public float swimAmount;
	public float fallFlyingScale;
	public boolean isInWater;
	public float hurtTime;
	public float deltaSeconds = 1f / 60f;

	// World-space position of the entity for SpringBone inertia
	public double worldX;
	public double worldY;
	public double worldZ;

	public boolean firstPersonHiddenHead = false;
	public boolean lockFrontHair = true;
	public boolean hairBodyCollision = true;
	public float sitOffsetY = 0.0f;

	// Firearm / TaCZ pose state
	public boolean holdingGun = false;
	public boolean gunIsPistol = false;
	public float gunAimProgress = 0.0f;
	public float gunSprintTime = 0.0f;
	public boolean gunReloading = false;
	public float gunRecoil = 0.0f;

	public enum ArmPose {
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
