package com.vrmcraft;

import com.vrmcraft.network.VrmNetwork;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(VrmCraftMod.MOD_ID)
public class VrmCraftMod {
	public static final String MOD_ID = "vrmcraft";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public VrmCraftMod() {
		VrmNetwork.register();
		LOGGER.info("VRMCraft Forge 1.20.1 initialized");
	}
}
