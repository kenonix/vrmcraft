package com.vrmcraft.network;

import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.client.render.VrmPlayerManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Forge 1.20.1 SimpleChannel networking for VRM state and chunked model transfer.
 */
public final class VrmNetwork {
	public static final int CHUNK_SIZE = 24 * 1024;
	public static final int MAX_VRM_BYTES = 32 * 1024 * 1024;
	private static final String PROTOCOL_VERSION = "1";

	public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
			new ResourceLocation(VrmCraftMod.MOD_ID, "main"),
			() -> PROTOCOL_VERSION,
			NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION),
			NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION)
	);

	private static boolean registered = false;

	private VrmNetwork() {
	}

	public static synchronized void register() {
		if (registered) {
			return;
		}
		registered = true;
		int id = 0;

		CHANNEL.registerMessage(id++, C2SStatePacket.class, C2SStatePacket::encode, C2SStatePacket::decode,
				(msg, ctxSup) -> {
					NetworkEvent.Context ctx = ctxSup.get();
					ServerPlayer sender = ctx.getSender();
					if (sender != null) {
						ctx.enqueueWork(() -> VrmServerManager.handleClientState(sender, msg.state()));
					}
					ctx.setPacketHandled(true);
				}, Optional.of(NetworkDirection.PLAY_TO_SERVER));

		CHANNEL.registerMessage(id++, S2CPlayerStatePacket.class, S2CPlayerStatePacket::encode, S2CPlayerStatePacket::decode,
				(msg, ctxSup) -> {
					NetworkEvent.Context ctx = ctxSup.get();
					ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
							() -> () -> VrmPlayerManager.handleRemotePlayerState(msg.playerUuid(), msg.state())));
					ctx.setPacketHandled(true);
				}, Optional.of(NetworkDirection.PLAY_TO_CLIENT));

		CHANNEL.registerMessage(id++, C2SRequestModelPacket.class, C2SRequestModelPacket::encode, C2SRequestModelPacket::decode,
				(msg, ctxSup) -> {
					NetworkEvent.Context ctx = ctxSup.get();
					ServerPlayer sender = ctx.getSender();
					if (sender != null) {
						ctx.enqueueWork(() -> VrmServerManager.handleRequestModel(sender, msg.sha256()));
					}
					ctx.setPacketHandled(true);
				}, Optional.of(NetworkDirection.PLAY_TO_SERVER));

		CHANNEL.registerMessage(id++, S2CRequestUploadPacket.class, S2CRequestUploadPacket::encode, S2CRequestUploadPacket::decode,
				(msg, ctxSup) -> {
					NetworkEvent.Context ctx = ctxSup.get();
					ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
							() -> () -> VrmPlayerManager.handleRequestUpload(msg.sha256())));
					ctx.setPacketHandled(true);
				}, Optional.of(NetworkDirection.PLAY_TO_CLIENT));

		CHANNEL.registerMessage(id++, C2SUploadChunkPacket.class, C2SUploadChunkPacket::encode, C2SUploadChunkPacket::decode,
				(msg, ctxSup) -> {
					NetworkEvent.Context ctx = ctxSup.get();
					ServerPlayer sender = ctx.getSender();
					if (sender != null) {
						VrmServerManager.handleUploadChunk(sender, msg.sha256(), msg.totalSize(), msg.chunkIndex(), msg.totalChunks(), msg.data());
					}
					ctx.setPacketHandled(true);
				}, Optional.of(NetworkDirection.PLAY_TO_SERVER));

		CHANNEL.registerMessage(id++, S2CModelChunkPacket.class, S2CModelChunkPacket::encode, S2CModelChunkPacket::decode,
				(msg, ctxSup) -> {
					NetworkEvent.Context ctx = ctxSup.get();
					DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
							() -> () -> VrmPlayerManager.handleModelChunk(msg.sha256(), msg.totalSize(), msg.chunkIndex(), msg.totalChunks(), msg.data()));
					ctx.setPacketHandled(true);
				}, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
	}

	public static void sendToServer(Object msg) {
		CHANNEL.sendToServer(msg);
	}

	public static void sendToPlayer(ServerPlayer player, Object msg) {
		CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg);
	}

	public record C2SStatePacket(VrmSyncState state) {
		public static void encode(C2SStatePacket msg, FriendlyByteBuf buf) {
			msg.state().write(buf);
		}

		public static C2SStatePacket decode(FriendlyByteBuf buf) {
			return new C2SStatePacket(VrmSyncState.read(buf));
		}
	}

	public record S2CPlayerStatePacket(UUID playerUuid, VrmSyncState state) {
		public static void encode(S2CPlayerStatePacket msg, FriendlyByteBuf buf) {
			buf.writeUUID(msg.playerUuid());
			msg.state().write(buf);
		}

		public static S2CPlayerStatePacket decode(FriendlyByteBuf buf) {
			return new S2CPlayerStatePacket(buf.readUUID(), VrmSyncState.read(buf));
		}
	}

	public record C2SRequestModelPacket(String sha256) {
		public static void encode(C2SRequestModelPacket msg, FriendlyByteBuf buf) {
			buf.writeUtf(msg.sha256(), 128);
		}

		public static C2SRequestModelPacket decode(FriendlyByteBuf buf) {
			return new C2SRequestModelPacket(buf.readUtf(128));
		}
	}

	public record S2CRequestUploadPacket(String sha256) {
		public static void encode(S2CRequestUploadPacket msg, FriendlyByteBuf buf) {
			buf.writeUtf(msg.sha256(), 128);
		}

		public static S2CRequestUploadPacket decode(FriendlyByteBuf buf) {
			return new S2CRequestUploadPacket(buf.readUtf(128));
		}
	}

	public record C2SUploadChunkPacket(String sha256, int totalSize, int chunkIndex, int totalChunks, byte[] data) {
		public static void encode(C2SUploadChunkPacket msg, FriendlyByteBuf buf) {
			buf.writeUtf(msg.sha256(), 128);
			buf.writeVarInt(msg.totalSize());
			buf.writeVarInt(msg.chunkIndex());
			buf.writeVarInt(msg.totalChunks());
			buf.writeByteArray(msg.data());
		}

		public static C2SUploadChunkPacket decode(FriendlyByteBuf buf) {
			return new C2SUploadChunkPacket(
					buf.readUtf(128),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readByteArray(CHUNK_SIZE + 1024)
			);
		}
	}

	public record S2CModelChunkPacket(String sha256, int totalSize, int chunkIndex, int totalChunks, byte[] data) {
		public static void encode(S2CModelChunkPacket msg, FriendlyByteBuf buf) {
			buf.writeUtf(msg.sha256(), 128);
			buf.writeVarInt(msg.totalSize());
			buf.writeVarInt(msg.chunkIndex());
			buf.writeVarInt(msg.totalChunks());
			buf.writeByteArray(msg.data());
		}

		public static S2CModelChunkPacket decode(FriendlyByteBuf buf) {
			return new S2CModelChunkPacket(
					buf.readUtf(128),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readByteArray(CHUNK_SIZE + 1024)
			);
		}
	}
}
