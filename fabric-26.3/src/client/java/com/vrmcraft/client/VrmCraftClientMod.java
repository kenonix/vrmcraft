package com.vrmcraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.gui.VrmExpressionScreen;
import com.vrmcraft.client.gui.VrmManagerScreen;
import com.vrmcraft.client.render.VrmPlayerManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class VrmCraftClientMod implements ClientModInitializer {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
			Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "vrmcraft")
	);
	private static KeyMapping openManagerKey;
	private static KeyMapping openExpressionKey;

	@Override
	public void onInitializeClient() {
		VrmClientConfig.get();
		VrmPlayerManager.getVrmDirectory();
		VrmPlayerManager.loadLocalSelectedModel();
		VrmPlayerManager.registerClientNetworkHandlers();

		openManagerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.vrmcraft.open_manager",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_V,
				CATEGORY
		));

		openExpressionKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.vrmcraft.open_expressions",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_B,
				CATEGORY
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openManagerKey.consumeClick()) {
				client.gui.setScreen(new VrmManagerScreen(null));
			}
			while (openExpressionKey.consumeClick()) {
				client.gui.setScreen(new VrmExpressionScreen(null));
			}
		});

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			client.execute(VrmPlayerManager::syncLocalStateToServer);
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			VrmPlayerManager.onDisconnect();
		});

		VrmCraftMod.LOGGER.info("VRMCraft Client initialized (MC 26.3)");
	}
}
