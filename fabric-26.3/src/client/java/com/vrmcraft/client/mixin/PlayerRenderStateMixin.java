package com.vrmcraft.client.mixin;

import com.vrmcraft.client.render.VrmRenderStateExt;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(AvatarRenderState.class)
public class PlayerRenderStateMixin implements VrmRenderStateExt {
	@Unique
	private UUID vrmcraft$playerUuid;
	@Unique
	private boolean vrmcraft$firstPersonCamera;
	@Unique
	private boolean vrmcraft$sprinting;
	@Unique
	private boolean vrmcraft$onGround = true;
	@Unique
	private float vrmcraft$verticalVelocity;
	@Unique
	private boolean vrmcraft$creativeFlying;
	@Unique
	private boolean vrmcraft$holdingGun;
	@Unique
	private boolean vrmcraft$gunIsPistol;
	@Unique
	private float vrmcraft$gunAimProgress;
	@Unique
	private float vrmcraft$gunSprintTime;
	@Unique
	private boolean vrmcraft$gunReloading;
	@Unique
	private float vrmcraft$gunRecoil;
	@Unique
	private ItemStack vrmcraft$rightHandStack = ItemStack.EMPTY;
	@Unique
	private ItemStack vrmcraft$leftHandStack = ItemStack.EMPTY;

	@Override
	public UUID vrmcraft$getPlayerUuid() {
		return this.vrmcraft$playerUuid;
	}

	@Override
	public void vrmcraft$setPlayerUuid(UUID uuid) {
		this.vrmcraft$playerUuid = uuid;
	}

	@Override
	public boolean vrmcraft$isFirstPersonCamera() {
		return this.vrmcraft$firstPersonCamera;
	}

	@Override
	public void vrmcraft$setFirstPersonCamera(boolean firstPerson) {
		this.vrmcraft$firstPersonCamera = firstPerson;
	}

	@Override
	public boolean vrmcraft$isSprinting() {
		return this.vrmcraft$sprinting;
	}

	@Override
	public void vrmcraft$setSprinting(boolean sprinting) {
		this.vrmcraft$sprinting = sprinting;
	}

	@Override
	public boolean vrmcraft$isOnGround() {
		return this.vrmcraft$onGround;
	}

	@Override
	public void vrmcraft$setOnGround(boolean onGround) {
		this.vrmcraft$onGround = onGround;
	}

	@Override
	public float vrmcraft$getVerticalVelocity() {
		return this.vrmcraft$verticalVelocity;
	}

	@Override
	public void vrmcraft$setVerticalVelocity(float vy) {
		this.vrmcraft$verticalVelocity = vy;
	}

	@Override
	public boolean vrmcraft$isCreativeFlying() {
		return this.vrmcraft$creativeFlying;
	}

	@Override
	public void vrmcraft$setCreativeFlying(boolean flying) {
		this.vrmcraft$creativeFlying = flying;
	}

	@Override
	public boolean vrmcraft$isHoldingGun() {
		return this.vrmcraft$holdingGun;
	}

	@Override
	public void vrmcraft$setHoldingGun(boolean holding) {
		this.vrmcraft$holdingGun = holding;
	}

	@Override
	public boolean vrmcraft$isGunPistol() {
		return this.vrmcraft$gunIsPistol;
	}

	@Override
	public void vrmcraft$setGunIsPistol(boolean pistol) {
		this.vrmcraft$gunIsPistol = pistol;
	}

	@Override
	public float vrmcraft$getGunAimProgress() {
		return this.vrmcraft$gunAimProgress;
	}

	@Override
	public void vrmcraft$setGunAimProgress(float progress) {
		this.vrmcraft$gunAimProgress = progress;
	}

	@Override
	public float vrmcraft$getGunSprintTime() {
		return this.vrmcraft$gunSprintTime;
	}

	@Override
	public void vrmcraft$setGunSprintTime(float sprintTime) {
		this.vrmcraft$gunSprintTime = sprintTime;
	}

	@Override
	public boolean vrmcraft$isGunReloading() {
		return this.vrmcraft$gunReloading;
	}

	@Override
	public void vrmcraft$setGunReloading(boolean reloading) {
		this.vrmcraft$gunReloading = reloading;
	}

	@Override
	public float vrmcraft$getGunRecoil() {
		return this.vrmcraft$gunRecoil;
	}

	@Override
	public void vrmcraft$setGunRecoil(float recoil) {
		this.vrmcraft$gunRecoil = recoil;
	}

	@Override
	public ItemStack vrmcraft$getRightHandStack() {
		return this.vrmcraft$rightHandStack;
	}

	@Override
	public void vrmcraft$setRightHandStack(ItemStack stack) {
		this.vrmcraft$rightHandStack = stack != null ? stack : ItemStack.EMPTY;
	}

	@Override
	public ItemStack vrmcraft$getLeftHandStack() {
		return this.vrmcraft$leftHandStack;
	}

	@Override
	public void vrmcraft$setLeftHandStack(ItemStack stack) {
		this.vrmcraft$leftHandStack = stack != null ? stack : ItemStack.EMPTY;
	}
}
