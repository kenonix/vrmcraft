package com.vrmcraft.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.network.VrmSyncState;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class VrmClientConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("vrmcraft.json");

	public boolean enabled = true;
	public String selectedVrmFile = "";
	public float scale = 1.0f;
	public float elytraScale = 1.0f;
	public float elytraOffsetY = 0.0f;
	public float elytraOffsetZ = 0.0f;
	public float offsetX = 0.0f;
	public float offsetY = 0.0f;
	public float offsetZ = 0.0f;
	public float sitOffsetY = 0.0f;
	public boolean springBoneEnabled = true;
	public boolean lockFrontHair = true;
	public boolean hairBodyCollision = true;
	public boolean autoBlinkEnabled = true;
	public boolean firstPersonArmEnabled = true;
	public float fpArmScale = 2.0f;
	public float fpArmOffsetX = -0.5f;
	public float fpArmOffsetY = -0.5f;
	public float fpArmOffsetZ = 0.5f;
	public float fpArmRotX = -8.10f;
	public float fpArmRotY = 32.96f;
	public float fpArmRotZ = -21.11f;
	public boolean hideVanillaArmor = true;
	public boolean previewElytra = false;
	public boolean syncMultiplayer = true;
	public String activeExpression = "neutral";

	private static VrmClientConfig instance;

	public static VrmClientConfig get() {
		if (instance == null) {
			instance = load();
		}
		return instance;
	}

	public static VrmClientConfig load() {
		if (Files.exists(CONFIG_PATH)) {
			try {
				String json = Files.readString(CONFIG_PATH);
				VrmClientConfig loaded = GSON.fromJson(json, VrmClientConfig.class);
				if (loaded != null) {
					return loaded;
				}
			} catch (Exception e) {
				VrmCraftMod.LOGGER.error("Failed to read vrmcraft config", e);
			}
		}
		VrmClientConfig cfg = new VrmClientConfig();
		cfg.save();
		return cfg;
	}

	public void save() {
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			Files.writeString(CONFIG_PATH, GSON.toJson(this));
		} catch (IOException e) {
			VrmCraftMod.LOGGER.error("Failed to save vrmcraft config", e);
		}
	}

	public VrmSyncState toSyncState(String sha256) {
		return new VrmSyncState(
				enabled && sha256 != null && !sha256.isBlank(),
				sha256 != null ? sha256 : "",
				selectedVrmFile != null ? selectedVrmFile : "",
				scale,
				offsetX,
				offsetY,
				offsetZ,
				springBoneEnabled,
				activeExpression != null ? activeExpression : "neutral",
				elytraScale,
				elytraOffsetY,
				elytraOffsetZ
		);
	}
}
