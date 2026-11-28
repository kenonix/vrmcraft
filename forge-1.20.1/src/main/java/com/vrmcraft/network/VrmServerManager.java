package com.vrmcraft.network;

import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.vrm.VrmParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side VRM state registry and chunked model relay cache for Forge 1.20.1.
 */
@Mod.EventBusSubscriber(modid = VrmCraftMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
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

	public static void handleClientState(ServerPlayer sender, VrmSyncState state) {
		MinecraftServer server = sender.getServer();
		if (server == null) {
			return;
		}
		PLAYER_STATES.put(sender.getUUID(), state);
		VrmNetwork.S2CPlayerStatePacket broadcast = new VrmNetwork.S2CPlayerStatePacket(sender.getUUID(), state);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (VrmNetwork.CHANNEL.isRemotePresent(player.connection.connection)) {
				VrmNetwork.sendToPlayer(player, broadcast);
			}
		}
	}

	public static void handleRequestModel(ServerPlayer requester, String sha) {
		if (sha == null || sha.length() != 64) {
			return;
		}
		MinecraftServer server = requester.getServer();
		if (server == null) {
			return;
		}
		byte[] cached = MODEL_BYTES_CACHE.get(sha);
		if (cached != null) {
			sendModelChunks(requester, sha, cached);
			return;
		}
		PENDING_RECIPIENTS.computeIfAbsent(sha, k -> ConcurrentHashMap.newKeySet()).add(requester.getUUID());
		if (UPLOAD_REQUESTED.add(sha)) {
			for (Map.Entry<UUID, VrmSyncState> entry : PLAYER_STATES.entrySet()) {
				if (entry.getValue().enabled() && sha.equals(entry.getValue().sha256())) {
					ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
					if (owner != null && VrmNetwork.CHANNEL.isRemotePresent(owner.connection.connection)) {
						VrmNetwork.sendToPlayer(owner, new VrmNetwork.S2CRequestUploadPacket(sha));
						return;
					}
				}
			}
			UPLOAD_REQUESTED.remove(sha);
		}
	}

	public static void handleUploadChunk(
			ServerPlayer sender,
			String sha,
			int totalSize,
			int chunkIdx,
			int totalChunks,
			byte[] data
	) {
		if (sha == null || sha.length() != 64 || totalSize <= 0 || totalSize > VrmNetwork.MAX_VRM_BYTES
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

		if (MODEL_BYTES_CACHE.size() >= 8) {
			MODEL_BYTES_CACHE.clear();
		}
		MODEL_BYTES_CACHE.put(sha, fullBytes);

		MinecraftServer server = sender.getServer();
		if (server != null) {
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
		}
	}

	@SubscribeEvent
	public static void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer joining)) {
			return;
		}
		if (!VrmNetwork.CHANNEL.isRemotePresent(joining.connection.connection)) {
			return;
		}
		for (Map.Entry<UUID, VrmSyncState> entry : PLAYER_STATES.entrySet()) {
			if (entry.getValue().enabled()) {
				VrmNetwork.sendToPlayer(joining, new VrmNetwork.S2CPlayerStatePacket(entry.getKey(), entry.getValue()));
			}
		}
	}

	@SubscribeEvent
	public static void onPlayerQuit(PlayerEvent.PlayerLoggedOutEvent event) {
		if (!(event.getEntity() instanceof ServerPlayer leaving)) {
			return;
		}
		UUID uuid = leaving.getUUID();
		PLAYER_STATES.remove(uuid);
		MinecraftServer server = leaving.getServer();
		if (server == null) {
			return;
		}
		VrmNetwork.S2CPlayerStatePacket clearPacket = new VrmNetwork.S2CPlayerStatePacket(uuid, VrmSyncState.DISABLED);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!player.getUUID().equals(uuid) && VrmNetwork.CHANNEL.isRemotePresent(player.connection.connection)) {
				VrmNetwork.sendToPlayer(player, clearPacket);
			}
		}
	}

	private static void sendModelChunks(ServerPlayer target, String sha, byte[] fullBytes) {
		if (!VrmNetwork.CHANNEL.isRemotePresent(target.connection.connection)) {
			return;
		}
		int totalSize = fullBytes.length;
		int totalChunks = (totalSize + VrmNetwork.CHUNK_SIZE - 1) / VrmNetwork.CHUNK_SIZE;
		for (int i = 0; i < totalChunks; i++) {
			int start = i * VrmNetwork.CHUNK_SIZE;
			int end = Math.min(totalSize, start + VrmNetwork.CHUNK_SIZE);
			byte[] slice = Arrays.copyOfRange(fullBytes, start, end);
			VrmNetwork.sendToPlayer(target, new VrmNetwork.S2CModelChunkPacket(sha, totalSize, i, totalChunks, slice));
		}
	}
}
