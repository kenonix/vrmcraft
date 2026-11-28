package com.vrmcraft.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VrmSyncStateTest {

	@Test
	void roundTripsAndClampsSyncState() {
		VrmSyncState orig = new VrmSyncState(
				true,
				"a".repeat(64),
				"avatar.vrm",
				1.35f,
				0.1f,
				-0.25f,
				0.05f,
				true,
				"happy",
				0.75f,
				-0.12f,
				0.08f
		);

		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		orig.write(buf);
		VrmSyncState decoded = VrmSyncState.read(buf);
		assertEquals(orig, decoded);
	}

	@Test
	void clampsExtremeNetworkValues() {
		VrmSyncState bad = new VrmSyncState(true, "b".repeat(64), "x.vrm", 999f, -50f, Float.NaN, 10f, false, "angry", 99f, -9f, 9f);
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		bad.write(buf);
		VrmSyncState safe = VrmSyncState.read(buf);

		assertEquals(5.0f, safe.scale(), 1e-5f);
		assertEquals(-3.0f, safe.offsetX(), 1e-5f);
		assertFalse(Float.isNaN(safe.offsetY()));
		assertEquals(3.0f, safe.offsetZ(), 1e-5f);
		assertEquals(2.5f, safe.elytraScale(), 1e-5f);
		assertEquals(-2.0f, safe.elytraOffsetY(), 1e-5f);
		assertEquals(2.0f, safe.elytraOffsetZ(), 1e-5f);
	}
}
