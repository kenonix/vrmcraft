package com.vrmcraft.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.network.VrmSyncState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class VrmClientConfig {
	public static final String GLOBAL_GRIP_KEY = "*";

	public static final class ItemGripOffset {
		/** Shift along wrist -> fingertips axis (meters). Used for both hands when perHand is false, or right hand when true. */
		public float axis = 0.0f;
		/** Shift inward into palm interior (meters). */
		public float palm = 0.0f;
		/** Shift laterally across hand width (meters). */
		public float side = 0.0f;
		/** When true, left hand uses leftAxis/leftPalm/leftSide instead of mirroring right hand. */
		public boolean perHand = false;
		public float leftAxis = 0.0f;
		public float leftPalm = 0.0f;
		public float leftSide = 0.0f;

		public float axisFor(boolean isRight) {
			return (perHand && !isRight) ? leftAxis : axis;
		}

		public float palmFor(boolean isRight) {
			return (perHand && !isRight) ? leftPalm : palm;
		}

		public float sideFor(boolean isRight) {
			return (perHand && !isRight) ? leftSide : side;
		}

		public boolean isZero() {
			return !perHand
					&& Math.abs(axis) < 1e-4f && Math.abs(palm) < 1e-4f && Math.abs(side) < 1e-4f
					&& Math.abs(leftAxis) < 1e-4f && Math.abs(leftPalm) < 1e-4f && Math.abs(leftSide) < 1e-4f;
		}
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = FMLPaths.CONFIGDIR.get().resolve("vrmcraft.json");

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
	public boolean useMinecraftLighting = true;
	public boolean previewElytra = false;
	public boolean syncMultiplayer = true;
	public boolean useModAnimations = true;
	public String activeExpression = "neutral";
	public Map<String, ItemGripOffset> itemGripOffsets = new LinkedHashMap<>();

	private static VrmClientConfig instance;

	public static String modGripKey(String namespace) {
		return "mod:" + namespace;
	}

	public static String itemGripKey(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return null;
		}
		ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
		return id != null ? id.toString() : null;
	}

	public static String itemNamespace(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return null;
		}
		ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
		return id != null ? id.getNamespace() : null;
	}

	/**
	 * 3-tier lookup: exact item ID -> mod namespace ("mod:<ns>") -> global default ("*").
	 */
	public ItemGripOffset resolveItemGripOffset(ItemStack stack) {
		if (itemGripOffsets == null || itemGripOffsets.isEmpty()) {
			return null;
		}
		if (stack != null && !stack.isEmpty()) {
			ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
			if (id != null) {
				ItemGripOffset exact = itemGripOffsets.get(id.toString());
				if (exact != null) {
					return exact;
				}
				ItemGripOffset mod = itemGripOffsets.get(modGripKey(id.getNamespace()));
				if (mod != null) {
					return mod;
				}
			}
		}
		return itemGripOffsets.get(GLOBAL_GRIP_KEY);
	}

	public ItemGripOffset getGripOffsetExact(String key) {
		if (itemGripOffsets == null || key == null) {
			return null;
		}
		return itemGripOffsets.get(key);
	}

	public ItemGripOffset getOrCreateGripOffset(String key) {
		if (itemGripOffsets == null) {
			itemGripOffsets = new LinkedHashMap<>();
		}
		return itemGripOffsets.computeIfAbsent(key, k -> new ItemGripOffset());
	}

	public void clearGripOffset(String key) {
		if (itemGripOffsets != null && key != null) {
			itemGripOffsets.remove(key);
		}
	}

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
					if (loaded.itemGripOffsets == null) {
						loaded.itemGripOffsets = new LinkedHashMap<>();
					}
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
