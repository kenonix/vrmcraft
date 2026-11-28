package com.vrmcraft.client.render;

import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.animation.VrmSkeletonInstance;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.network.VrmPayloads;
import com.vrmcraft.network.VrmSyncState;
import com.vrmcraft.vrm.VrmModelData;
import com.vrmcraft.vrm.VrmParser;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Manages local VRM files, model parsing cache, per-player skeleton instances,
 * and multiplayer model synchronization on the client.
 */
public final class VrmPlayerManager {
	public static final class PlayerVrmEntry {
		public final VrmSyncState syncState;
		public final VrmSkeletonInstance skeleton;

		public PlayerVrmEntry(VrmSyncState syncState, VrmSkeletonInstance skeleton) {
			this.syncState = syncState;
			this.skeleton = skeleton;
		}
	}

	private static final class DownloadAssembly {
		final int totalSize;
		final int totalChunks;
		final byte[][] chunks;
		int receivedCount;

		DownloadAssembly(int totalSize, int totalChunks) {
			this.totalSize = totalSize;
			this.totalChunks = totalChunks;
			this.chunks = new byte[totalChunks][];
		}
	}

	private static final Path VRM_DIR = FabricLoader.getInstance().getGameDir().resolve("vrm_models");
	private static final Path CACHE_DIR = VRM_DIR.resolve(".cache");

	private static final Map<String, VrmModelData> MODEL_CACHE = new ConcurrentHashMap<>();
	private static final Map<String, byte[]> LOCAL_RAW_BYTES = new ConcurrentHashMap<>();
	private static final Map<UUID, VrmSyncState> REMOTE_STATES = new ConcurrentHashMap<>();
	private static final Map<UUID, PlayerVrmEntry> ACTIVE_ENTRIES = new ConcurrentHashMap<>();
	private static final Map<String, DownloadAssembly> DOWNLOADS = new ConcurrentHashMap<>();
	private static final Set<String> REQUESTED_SHAS = ConcurrentHashMap.newKeySet();

	private static volatile String localModelSha256 = "";
	private static volatile String lastLoadError = "";

	private VrmPlayerManager() {
	}

	public static Path getVrmDirectory() {
		try {
			Files.createDirectories(VRM_DIR);
			Files.createDirectories(CACHE_DIR);
		} catch (IOException e) {
			VrmCraftMod.LOGGER.error("Failed to create vrm_models directory", e);
		}
		return VRM_DIR;
	}

	public static List<String> listAvailableVrmFiles() {
		Path dir = getVrmDirectory();
		List<String> files = new ArrayList<>();
		try (Stream<Path> stream = Files.list(dir)) {
			stream.filter(Files::isRegularFile)
					.map(p -> p.getFileName().toString())
					.filter(name -> name.toLowerCase().endsWith(".vrm") || name.toLowerCase().endsWith(".glb"))
					.sorted(String.CASE_INSENSITIVE_ORDER)
					.forEach(files::add);
		} catch (IOException e) {
			VrmCraftMod.LOGGER.error("Failed to list vrm_models directory", e);
		}
		return files;
	}

	public static String getLastLoadError() {
		return lastLoadError;
	}

	public static String getLocalModelSha256() {
		return localModelSha256;
	}

	public static void loadLocalSelectedModel() {
		VrmClientConfig cfg = VrmClientConfig.get();
		lastLoadError = "";
		if (cfg.selectedVrmFile == null || cfg.selectedVrmFile.isBlank()) {
			List<String> available = listAvailableVrmFiles();
			if (!available.isEmpty()) {
				cfg.selectedVrmFile = available.get(0);
				cfg.save();
			} else {
				localModelSha256 = "";
				syncLocalStateToServer();
				return;
			}
		}

		Path file = getVrmDirectory().resolve(cfg.selectedVrmFile).normalize();
		if (!file.startsWith(VRM_DIR.normalize()) || !Files.isRegularFile(file)) {
			lastLoadError = "File not found: " + cfg.selectedVrmFile;
			localModelSha256 = "";
			syncLocalStateToServer();
			return;
		}

		try {
			byte[] bytes = Files.readAllBytes(file);
			VrmModelData model = VrmParser.parse(bytes);
			MODEL_CACHE.put(model.sha256, model);
			LOCAL_RAW_BYTES.put(model.sha256, bytes);
			localModelSha256 = model.sha256;
			lastLoadError = "";

			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null) {
				ACTIVE_ENTRIES.remove(mc.player.getUUID());
			}
			VrmCraftMod.LOGGER.info("Loaded VRM '{}' ({}, {} meshes, {} expressions, {} spring chains)",
					model.title, model.version, model.meshes.size(), model.expressions.size(), model.springBoneData.chains.size());
		} catch (Exception e) {
			lastLoadError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
			localModelSha256 = "";
			VrmCraftMod.LOGGER.error("Failed to parse VRM file {}", file, e);
		}

		syncLocalStateToServer();
	}

	public static PlayerVrmEntry getRenderEntry(UUID playerUuid) {
		if (playerUuid == null) {
			return null;
		}
		Minecraft mc = Minecraft.getInstance();
		boolean isLocal = mc.player != null && mc.player.getUUID().equals(playerUuid);

		VrmSyncState state;
		if (isLocal) {
			VrmClientConfig cfg = VrmClientConfig.get();
			if (!cfg.enabled || localModelSha256.isEmpty()) {
				ACTIVE_ENTRIES.remove(playerUuid);
				return null;
			}
			state = cfg.toSyncState(localModelSha256);
		} else {
			state = REMOTE_STATES.get(playerUuid);
			if (state == null || !state.enabled() || state.sha256().isBlank()) {
				ACTIVE_ENTRIES.remove(playerUuid);
				return null;
			}
		}

		PlayerVrmEntry existing = ACTIVE_ENTRIES.get(playerUuid);
		if (existing != null && existing.skeleton.model.sha256.equals(state.sha256())) {
			// Update dynamic expression / auto-blink / sync settings
			existing.skeleton.manualExpression = state.activeExpression();
			if (isLocal) {
				existing.skeleton.autoBlinkEnabled = VrmClientConfig.get().autoBlinkEnabled;
			}
			if (!existing.syncState.equals(state)) {
				PlayerVrmEntry updated = new PlayerVrmEntry(state, existing.skeleton);
				ACTIVE_ENTRIES.put(playerUuid, updated);
				return updated;
			}
			return existing;
		}

		VrmModelData model = resolveModelBySha(state.sha256());
		if (model == null) {
			requestRemoteModelIfNeeded(state.sha256());
			return null;
		}

		VrmSkeletonInstance skel = new VrmSkeletonInstance(model);
		skel.manualExpression = state.activeExpression();
		skel.autoBlinkEnabled = !isLocal || VrmClientConfig.get().autoBlinkEnabled;
		PlayerVrmEntry entry = new PlayerVrmEntry(state, skel);
		ACTIVE_ENTRIES.put(playerUuid, entry);
		return entry;
	}

	public static VrmModelData getLocalModel() {
		if (localModelSha256.isEmpty()) {
			return null;
		}
		return MODEL_CACHE.get(localModelSha256);
	}

	public static Set<String> getAvailableExpressionNames() {
		VrmModelData model = getLocalModel();
		if (model == null) {
			return Collections.emptySet();
		}
		return model.expressions.keySet();
	}

	private static VrmModelData resolveModelBySha(String sha256) {
		VrmModelData cached = MODEL_CACHE.get(sha256);
		if (cached != null) {
			return cached;
		}
		Path diskCache = getVrmDirectory().resolve(".cache").resolve(sha256 + ".vrm");
		if (Files.isRegularFile(diskCache)) {
			try {
				byte[] bytes = Files.readAllBytes(diskCache);
				if (sha256.equals(VrmParser.sha256Hex(bytes))) {
					VrmModelData model = VrmParser.parse(bytes);
					MODEL_CACHE.put(sha256, model);
					return model;
				}
			} catch (Exception e) {
				VrmCraftMod.LOGGER.warn("Failed reading cached VRM {}", sha256, e);
			}
		}
		return null;
	}

	private static void requestRemoteModelIfNeeded(String sha256) {
		if (sha256 == null || sha256.length() != 64) {
			return;
		}
		if (!REQUESTED_SHAS.add(sha256)) {
			return;
		}
		if (ClientPlayNetworking.canSend(VrmPayloads.C2SRequestModelPayload.TYPE)) {
			ClientPlayNetworking.send(new VrmPayloads.C2SRequestModelPayload(sha256));
		}
	}

	public static void syncLocalStateToServer() {
		VrmClientConfig cfg = VrmClientConfig.get();
		if (!ClientPlayNetworking.canSend(VrmPayloads.C2SStatePayload.TYPE)) {
			return;
		}
		VrmSyncState state = cfg.syncMultiplayer
				? cfg.toSyncState(localModelSha256)
				: VrmSyncState.DISABLED;
		ClientPlayNetworking.send(new VrmPayloads.C2SStatePayload(state));
	}

	public static void registerClientNetworkHandlers() {
		ClientPlayNetworking.registerGlobalReceiver(VrmPayloads.S2CPlayerStatePayload.TYPE, (payload, context) -> {
			context.client().execute(() -> {
				UUID uuid = payload.playerUuid();
				VrmSyncState state = payload.state();
				if (context.client().player != null && context.client().player.getUUID().equals(uuid)) {
					return;
				}
				if (!state.enabled()) {
					REMOTE_STATES.remove(uuid);
					ACTIVE_ENTRIES.remove(uuid);
				} else {
					REMOTE_STATES.put(uuid, state);
				}
			});
		});

		ClientPlayNetworking.registerGlobalReceiver(VrmPayloads.S2CRequestUploadPayload.TYPE, (payload, context) -> {
			String sha = payload.sha256();
			byte[] bytes = LOCAL_RAW_BYTES.get(sha);
			if (bytes == null || bytes.length > VrmPayloads.MAX_VRM_BYTES) {
				return;
			}
			if (!ClientPlayNetworking.canSend(VrmPayloads.C2SUploadChunkPayload.TYPE)) {
				return;
			}
			int totalSize = bytes.length;
			int totalChunks = (totalSize + VrmPayloads.CHUNK_SIZE - 1) / VrmPayloads.CHUNK_SIZE;
			for (int i = 0; i < totalChunks; i++) {
				int start = i * VrmPayloads.CHUNK_SIZE;
				int end = Math.min(totalSize, start + VrmPayloads.CHUNK_SIZE);
				byte[] slice = Arrays.copyOfRange(bytes, start, end);
				ClientPlayNetworking.send(new VrmPayloads.C2SUploadChunkPayload(sha, totalSize, i, totalChunks, slice));
			}
		});

		ClientPlayNetworking.registerGlobalReceiver(VrmPayloads.S2CModelChunkPayload.TYPE, (payload, context) -> {
			String sha = payload.sha256();
			int totalSize = payload.totalSize();
			int chunkIdx = payload.chunkIndex();
			int totalChunks = payload.totalChunks();
			byte[] data = payload.data();

			if (sha == null || sha.length() != 64 || totalSize <= 0 || totalSize > VrmPayloads.MAX_VRM_BYTES
					|| totalChunks <= 0 || totalChunks > 2048 || chunkIdx < 0 || chunkIdx >= totalChunks) {
				return;
			}

			DownloadAssembly assembly = DOWNLOADS.computeIfAbsent(sha, k -> new DownloadAssembly(totalSize, totalChunks));
			if (assembly.totalSize != totalSize || assembly.totalChunks != totalChunks) {
				DOWNLOADS.remove(sha);
				return;
			}
			synchronized (assembly) {
				if (assembly.chunks[chunkIdx] == null) {
					assembly.chunks[chunkIdx] = data;
					assembly.receivedCount++;
				}
				if (assembly.receivedCount < assembly.totalChunks) {
					return;
				}
			}

			DOWNLOADS.remove(sha);
			ByteArrayOutputStream out = new ByteArrayOutputStream(totalSize);
			for (byte[] c : assembly.chunks) {
				if (c == null) {
					return;
				}
				out.writeBytes(c);
			}
			byte[] fullBytes = out.toByteArray();
			if (fullBytes.length != totalSize || !sha.equals(VrmParser.sha256Hex(fullBytes))) {
				VrmCraftMod.LOGGER.warn("Received corrupted VRM chunk stream for {}", sha);
				REQUESTED_SHAS.remove(sha);
				return;
			}

			try {
				Path cacheFile = getVrmDirectory().resolve(".cache").resolve(sha + ".vrm");
				Files.write(cacheFile, fullBytes);
				VrmModelData model = VrmParser.parse(fullBytes);
				MODEL_CACHE.put(sha, model);
			} catch (Exception e) {
				VrmCraftMod.LOGGER.error("Failed parsing downloaded VRM {}", sha, e);
			}
		});
	}

	public static void onDisconnect() {
		REMOTE_STATES.clear();
		DOWNLOADS.clear();
		REQUESTED_SHAS.clear();
		ACTIVE_ENTRIES.clear();
	}
}
