package com.vrmcraft.client.mixin;

import com.vrmcraft.client.render.VrmRenderStateExt;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(PlayerRenderState.class)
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
}
