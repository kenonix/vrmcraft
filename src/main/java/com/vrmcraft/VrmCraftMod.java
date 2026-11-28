package com.vrmcraft;

import com.vrmcraft.network.VrmPayloads;
import com.vrmcraft.network.VrmServerManager;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VrmCraftMod implements ModInitializer {
	public static final String MOD_ID = "vrmcraft";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		VrmPayloads.registerPayloads();
		VrmServerManager.registerServerHandlers();
		LOGGER.info("VRMCraft initialized");
	}
}
