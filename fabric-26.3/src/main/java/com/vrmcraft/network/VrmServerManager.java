package com.vrmcraft.network;

import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.vrm.VrmParser;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side VRM state registry and chunked model relay cache.
 */
public final class VrmServerManager {
	private static final class UploadAssembly {
		final int totalSize;
		final int totalChunks;
		final byte[][] chunks;
		int receivedCount;

		UploadAssembly(int totalSize, int totalChunks) {
			this.totalSize = totalSize;
			this.totalChunks = totalChunks;
			this.chunks = new byte[totalChunks][];
		}
	}

	private static final Map<UUID, VrmSyncState> PLAYER_STATES = new ConcurrentHashMap<>();
	private static final Map<String, byte[]> MODEL_BYTES_CACHE = new ConcurrentHashMap<>();
	private static final Map<String, UploadAssembly> IN_FLIGHT_UPLOADS = new ConcurrentHashMap<>();
	private static final Map<String, Set<UUID>> PENDING_RECIPIENTS = new ConcurrentHashMap<>();
	private static final Set<String> UPLOAD_REQUESTED = ConcurrentHashMap.newKeySet();

	private VrmServerManager() {
	}

	public static void registerServerHandlers() {
		ServerPlayNetworking.registerGlobalReceiver(VrmPayloads.C2SStatePayload.TYPE, (payload, context) -> {
			ServerPlayer sender = context.player();
			MinecraftServer server = context.server();
			VrmSyncState state = payload.state();
			server.execute(() -> {
				PLAYER_STATES.put(sender.getUUID(), state);
				VrmPayloads.S2CPlayerStatePayload broadcast = new VrmPayloads.S2CPlayerStatePayload(sender.getUUID(), state);
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					if (ServerPlayNetworking.canSend(player, VrmPayloads.S2CPlayerStatePayload.TYPE)) {
						ServerPlayNetworking.send(player, broadcast);
					}
				}
			});
		});

		ServerPlayNetworking.registerGlobalReceiver(VrmPayloads.C2SRequestModelPayload.TYPE, (payload, context) -> {
			ServerPlayer requester = context.player();
			MinecraftServer server = context.server();
			String sha = payload.sha256();
			if (sha == null || sha.length() != 64) {
				return;
			}
			server.execute(() -> {
				byte[] cached = MODEL_BYTES_CACHE.get(sha);
				if (cached != null) {
					sendModelChunks(requester, sha, cached);
					return;
				}
				PENDING_RECIPIENTS.computeIfAbsent(sha, k -> ConcurrentHashMap.newKeySet()).add(requester.getUUID());
				if (UPLOAD_REQUESTED.add(sha)) {
					// Ask any player currently using this SHA-256 to upload it
					for (Map.Entry<UUID, VrmSyncState> entry : PLAYER_STATES.entrySet()) {
						if (entry.getValue().enabled() && sha.equals(entry.getValue().sha256())) {
							ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
							if (owner != null && ServerPlayNetworking.canSend(owner, VrmPayloads.S2CRequestUploadPayload.TYPE)) {
								ServerPlayNetworking.send(owner, new VrmPayloads.S2CRequestUploadPayload(sha));
								return;
							}
						}
					}
					UPLOAD_REQUESTED.remove(sha);
				}
			});
		});

		ServerPlayNetworking.registerGlobalReceiver(VrmPayloads.C2SUploadChunkPayload.TYPE, (payload, context) -> {
			ServerPlayer sender = context.player();
			MinecraftServer server = context.server();
			String sha = payload.sha256();
			int totalSize = payload.totalSize();
			int chunkIdx = payload.chunkIndex();
			int totalChunks = payload.totalChunks();
			byte[] data = payload.data();

			if (sha == null || sha.length() != 64 || totalSize <= 0 || totalSize > VrmPayloads.MAX_VRM_BYTES
					|| totalChunks <= 0 || totalChunks > 2048 || chunkIdx < 0 || chunkIdx >= totalChunks) {
				return;
			}

			String key = sender.getUUID() + ":" + sha;
			UploadAssembly assembly = IN_FLIGHT_UPLOADS.computeIfAbsent(key, k -> new UploadAssembly(totalSize, totalChunks));
			if (assembly.totalSize != totalSize || assembly.totalChunks != totalChunks) {
				IN_FLIGHT_UPLOADS.remove(key);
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

			IN_FLIGHT_UPLOADS.remove(key);
			UPLOAD_REQUESTED.remove(sha);

			ByteArrayOutputStream out = new ByteArrayOutputStream(totalSize);
			for (byte[] chunk : assembly.chunks) {
				if (chunk == null) {
					return;
				}
				out.writeBytes(chunk);
			}
			byte[] fullBytes = out.toByteArray();
			if (fullBytes.length != totalSize || !sha.equals(VrmParser.sha256Hex(fullBytes))) {
				VrmCraftMod.LOGGER.warn("Rejected corrupted VRM upload {} from {}", sha, sender.getName().getString());
				return;
			}

			// Evict oldest if cache exceeds 8 entries to keep server memory bounded
			if (MODEL_BYTES_CACHE.size() >= 8) {
				MODEL_BYTES_CACHE.clear();
			}
			MODEL_BYTES_CACHE.put(sha, fullBytes);

			server.execute(() -> {
				Set<UUID> recipients = PENDING_RECIPIENTS.remove(sha);
				if (recipients != null) {
					for (UUID uuid : recipients) {
						ServerPlayer target = server.getPlayerList().getPlayer(uuid);
						if (target != null) {
							sendModelChunks(target, sha, fullBytes);
						}
					}
				}
			});
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer joining = handler.player;
			for (Map.Entry<UUID, VrmSyncState> entry : PLAYER_STATES.entrySet()) {
				if (entry.getValue().enabled()) {
					ServerPlayNetworking.send(joining, new VrmPayloads.S2CPlayerStatePayload(entry.getKey(), entry.getValue()));
				}
			}
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			UUID uuid = handler.player.getUUID();
			PLAYER_STATES.remove(uuid);
			VrmPayloads.S2CPlayerStatePayload clearPayload = new VrmPayloads.S2CPlayerStatePayload(uuid, VrmSyncState.DISABLED);
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (!player.getUUID().equals(uuid) && ServerPlayNetworking.canSend(player, VrmPayloads.S2CPlayerStatePayload.TYPE)) {
					ServerPlayNetworking.send(player, clearPayload);
				}
			}
		});
	}

	private static void sendModelChunks(ServerPlayer target, String sha, byte[] fullBytes) {
		if (!ServerPlayNetworking.canSend(target, VrmPayloads.S2CModelChunkPayload.TYPE)) {
			return;
		}
		int totalSize = fullBytes.length;
		int totalChunks = (totalSize + VrmPayloads.CHUNK_SIZE - 1) / VrmPayloads.CHUNK_SIZE;
		for (int i = 0; i < totalChunks; i++) {
			int start = i * VrmPayloads.CHUNK_SIZE;
			int end = Math.min(totalSize, start + VrmPayloads.CHUNK_SIZE);
			byte[] slice = Arrays.copyOfRange(fullBytes, start, end);
			ServerPlayNetworking.send(target, new VrmPayloads.S2CModelChunkPayload(sha, totalSize, i, totalChunks, slice));
		}
	}
}
