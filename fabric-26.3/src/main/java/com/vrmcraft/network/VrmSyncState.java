package com.vrmcraft.network;

import net.minecraft.network.FriendlyByteBuf;

public record VrmSyncState(
		boolean enabled,
		String sha256,
		String fileName,
		float scale,
		float offsetX,
		float offsetY,
		float offsetZ,
		boolean springBoneEnabled,
		String activeExpression,
		float elytraScale,
		float elytraOffsetY,
		float elytraOffsetZ
) {
	public static final VrmSyncState DISABLED = new VrmSyncState(
			false, "", "", 1.0f, 0.0f, 0.0f, 0.0f, true, "neutral", 1.0f, 0.0f, 0.0f
	);

	public void write(FriendlyByteBuf buf) {
		buf.writeBoolean(enabled);
		buf.writeUtf(sha256 != null ? sha256 : "", 128);
		buf.writeUtf(fileName != null ? fileName : "", 256);
		buf.writeFloat(scale);
		buf.writeFloat(offsetX);
		buf.writeFloat(offsetY);
		buf.writeFloat(offsetZ);
		buf.writeBoolean(springBoneEnabled);
		buf.writeUtf(activeExpression != null ? activeExpression : "neutral", 64);
		buf.writeFloat(elytraScale);
		buf.writeFloat(elytraOffsetY);
		buf.writeFloat(elytraOffsetZ);
	}

	public static VrmSyncState read(FriendlyByteBuf buf) {
		boolean enabled = buf.readBoolean();
		String sha256 = buf.readUtf(128);
		String fileName = buf.readUtf(256);
		float scale = clamp(buf.readFloat(), 0.2f, 5.0f);
		float offsetX = clamp(buf.readFloat(), -3.0f, 3.0f);
		float offsetY = clamp(buf.readFloat(), -3.0f, 3.0f);
		float offsetZ = clamp(buf.readFloat(), -3.0f, 3.0f);
		boolean springBoneEnabled = buf.readBoolean();
		String activeExpression = buf.readUtf(64);
		float elytraScale = clamp(buf.readFloat(), 0.2f, 2.5f);
		float elytraOffsetY = clamp(buf.readFloat(), -2.0f, 2.0f);
		float elytraOffsetZ = clamp(buf.readFloat(), -2.0f, 2.0f);
		return new VrmSyncState(
				enabled, sha256, fileName, scale, offsetX, offsetY, offsetZ,
				springBoneEnabled, activeExpression, elytraScale, elytraOffsetY, elytraOffsetZ
		);
	}

	private static float clamp(float v, float min, float max) {
		if (Float.isNaN(v) || Float.isInfinite(v)) {
			return (min + max) * 0.5f;
		}
		return Math.max(min, Math.min(max, v));
	}
}
