package com.vrmcraft.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.vrm.VrmModelData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Uploads embedded VRM textures (PNG/JPEG) to Minecraft's {@link TextureManager} and caches them by model SHA-256.
 */
public final class VrmTextureManager {
	private static final Identifier WHITE_FALLBACK = Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "dynamic/white");
	private static final Map<String, List<Identifier>> MODEL_TEXTURES = new ConcurrentHashMap<>();
	private static boolean whiteRegistered = false;

	private VrmTextureManager() {
	}

	public static Identifier getTextureForMaterial(VrmModelData model, int textureIndex) {
		ensureWhiteFallback();
		if (textureIndex < 0 || textureIndex >= model.textureToImageIndex.size()) {
			return WHITE_FALLBACK;
		}
		int imageIndex = model.textureToImageIndex.get(textureIndex);
		if (imageIndex < 0 || imageIndex >= model.images.size()) {
			return WHITE_FALLBACK;
		}
		List<Identifier> uploaded = MODEL_TEXTURES.computeIfAbsent(model.sha256, sha -> uploadModelImages(model));
		if (imageIndex < uploaded.size() && uploaded.get(imageIndex) != null) {
			return uploaded.get(imageIndex);
		}
		return WHITE_FALLBACK;
	}

	private static void ensureWhiteFallback() {
		if (whiteRegistered) {
			return;
		}
		whiteRegistered = true;
		NativeImage img = new NativeImage(1, 1, false);
		img.setPixel(0, 0, 0xFFFFFFFF);
		Minecraft.getInstance().getTextureManager().register(WHITE_FALLBACK, new DynamicTexture(() -> "vrmcraft_white", img));
	}

	private static List<Identifier> uploadModelImages(VrmModelData model) {
		List<Identifier> locs = new ArrayList<>(model.images.size());
		TextureManager tm = Minecraft.getInstance().getTextureManager();
		String shortHash = model.sha256.length() >= 12 ? model.sha256.substring(0, 12) : model.sha256;

		for (int i = 0; i < model.images.size(); i++) {
			VrmModelData.ImageData data = model.images.get(i);
			if (data.bytes == null || data.bytes.length == 0) {
				locs.add(WHITE_FALLBACK);
				continue;
			}
			try {
				NativeImage nativeImg = decodeImage(data.bytes);
				Identifier id = Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "dynamic/" + shortHash + "_" + i);
				tm.register(id, new DynamicTexture(id::toString, nativeImg));
				locs.add(id);
			} catch (Exception e) {
				VrmCraftMod.LOGGER.warn("Failed to decode VRM texture {} for {}: {}", i, model.title, e.getMessage());
				locs.add(WHITE_FALLBACK);
			}
		}
		return locs;
	}

	private static NativeImage decodeImage(byte[] bytes) throws IOException {
		try {
			return NativeImage.read(new ByteArrayInputStream(bytes));
		} catch (IOException pngFailed) {
			// Fallback via ImageIO for JPEG/BMP/etc.
			BufferedImage bi = ImageIO.read(new ByteArrayInputStream(bytes));
			if (bi == null) {
				throw pngFailed;
			}
			ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
			ImageIO.write(bi, "png", pngOut);
			return NativeImage.read(new ByteArrayInputStream(pngOut.toByteArray()));
		}
	}

	public static void clearModel(String sha256) {
		List<Identifier> removed = MODEL_TEXTURES.remove(sha256);
		if (removed != null) {
			TextureManager tm = Minecraft.getInstance().getTextureManager();
			for (Identifier id : removed) {
				if (!WHITE_FALLBACK.equals(id)) {
					tm.release(id);
				}
			}
		}
	}
}
