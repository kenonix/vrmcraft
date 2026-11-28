package com.vrmcraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.gui.VrmExpressionScreen;
import com.vrmcraft.client.gui.VrmManagerScreen;
import com.vrmcraft.client.render.VrmPlayerManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

public class VrmCraftClientMod implements ClientModInitializer {
	private static KeyMapping openManagerKey;
	private static KeyMapping openExpressionKey;

	@Override
	public void onInitializeClient() {
		VrmClientConfig.get();
		VrmPlayerManager.getVrmDirectory();
		VrmPlayerManager.loadLocalSelectedModel();
		VrmPlayerManager.registerClientNetworkHandlers();

		openManagerKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.vrmcraft.open_manager",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_V,
				"category.vrmcraft"
		));

		openExpressionKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.vrmcraft.open_expressions",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_B,
				"category.vrmcraft"
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openManagerKey.consumeClick()) {
				client.setScreen(new VrmManagerScreen(client.screen));
			}
			while (openExpressionKey.consumeClick()) {
				client.setScreen(new VrmExpressionScreen(client.screen));
			}
		});

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			client.execute(VrmPlayerManager::syncLocalStateToServer);
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			VrmPlayerManager.onDisconnect();
		});

		VrmCraftMod.LOGGER.info("VRMCraft Client initialized");
	}
}
