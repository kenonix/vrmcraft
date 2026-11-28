package com.vrmcraft.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.vrm.VrmModelData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;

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
	private static final ResourceLocation WHITE_FALLBACK = new ResourceLocation(VrmCraftMod.MOD_ID, "dynamic/white");
	private static final Map<String, List<ResourceLocation>> MODEL_TEXTURES = new ConcurrentHashMap<>();
	private static boolean whiteRegistered = false;

	private VrmTextureManager() {
	}

	public static ResourceLocation getTextureForMaterial(VrmModelData model, int textureIndex) {
		ensureWhiteFallback();
		if (textureIndex < 0 || textureIndex >= model.textureToImageIndex.size()) {
			return WHITE_FALLBACK;
		}
		int imageIndex = model.textureToImageIndex.get(textureIndex);
		if (imageIndex < 0 || imageIndex >= model.images.size()) {
			return WHITE_FALLBACK;
		}
		List<ResourceLocation> uploaded = MODEL_TEXTURES.computeIfAbsent(model.sha256, sha -> uploadModelImages(model));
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
		img.setPixelRGBA(0, 0, 0xFFFFFFFF);
		Minecraft.getInstance().getTextureManager().register(WHITE_FALLBACK, new DynamicTexture(img));
	}

	private static List<ResourceLocation> uploadModelImages(VrmModelData model) {
		List<ResourceLocation> locs = new ArrayList<>(model.images.size());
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
				ResourceLocation rl = new ResourceLocation(VrmCraftMod.MOD_ID, "dynamic/" + shortHash + "_" + i);
				tm.register(rl, new DynamicTexture(nativeImg));
				locs.add(rl);
			} catch (Exception e) {
				VrmCraftMod.LOGGER.warn("Failed to decode VRM texture {} for {}: {}", i, model.title, e.getMessage());
				locs.add(WHITE_FALLBACK);
			}
		}
		return locs;
	}

	private static NativeImage decodeImage(byte[] bytes) throws IOException {
		try {
			// Use InputStream overload in 1.20.1: NativeImage.read(byte[]) allocates on LWJGL's 64KB MemoryStack
			return NativeImage.read(new ByteArrayInputStream(bytes));
		} catch (IOException pngFailed) {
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
		List<ResourceLocation> removed = MODEL_TEXTURES.remove(sha256);
		if (removed != null) {
			TextureManager tm = Minecraft.getInstance().getTextureManager();
			for (ResourceLocation rl : removed) {
				if (!WHITE_FALLBACK.equals(rl)) {
					tm.release(rl);
				}
			}
		}
	}
}
