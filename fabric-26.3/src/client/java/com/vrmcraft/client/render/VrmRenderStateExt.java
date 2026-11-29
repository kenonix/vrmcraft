package com.vrmcraft.client.render;

import net.minecraft.world.item.ItemStack;

import java.util.UUID;

public interface VrmRenderStateExt {
	UUID vrmcraft$getPlayerUuid();

	void vrmcraft$setPlayerUuid(UUID uuid);

	boolean vrmcraft$isFirstPersonCamera();

	void vrmcraft$setFirstPersonCamera(boolean firstPerson);

	boolean vrmcraft$isSprinting();

	void vrmcraft$setSprinting(boolean sprinting);

	boolean vrmcraft$isOnGround();

	void vrmcraft$setOnGround(boolean onGround);

	float vrmcraft$getVerticalVelocity();

	void vrmcraft$setVerticalVelocity(float vy);

	boolean vrmcraft$isCreativeFlying();

	void vrmcraft$setCreativeFlying(boolean flying);

	boolean vrmcraft$isHoldingGun();

	void vrmcraft$setHoldingGun(boolean holding);

	boolean vrmcraft$isGunPistol();

	void vrmcraft$setGunIsPistol(boolean pistol);

	float vrmcraft$getGunAimProgress();

	void vrmcraft$setGunAimProgress(float progress);

	float vrmcraft$getGunSprintTime();

	void vrmcraft$setGunSprintTime(float sprintTime);

	boolean vrmcraft$isGunReloading();

	void vrmcraft$setGunReloading(boolean reloading);

	float vrmcraft$getGunRecoil();

	void vrmcraft$setGunRecoil(float recoil);

	ItemStack vrmcraft$getRightHandStack();

	void vrmcraft$setRightHandStack(ItemStack stack);

	ItemStack vrmcraft$getLeftHandStack();

	void vrmcraft$setLeftHandStack(ItemStack stack);
}
