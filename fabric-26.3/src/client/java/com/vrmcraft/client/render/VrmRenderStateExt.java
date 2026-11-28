package com.vrmcraft.client.render;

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
}
