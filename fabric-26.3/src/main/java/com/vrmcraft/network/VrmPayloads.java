package com.vrmcraft.network;

import com.vrmcraft.VrmCraftMod;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

public final class VrmPayloads {
	public static final int CHUNK_SIZE = 24 * 1024;
	public static final int MAX_VRM_BYTES = 32 * 1024 * 1024;

	private VrmPayloads() {
	}

	public record C2SStatePayload(VrmSyncState state) implements CustomPacketPayload {
		public static final Type<C2SStatePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "c2s_state"));
		public static final StreamCodec<FriendlyByteBuf, C2SStatePayload> CODEC = CustomPacketPayload.codec(
				(payload, buf) -> payload.state().write(buf),
				buf -> new C2SStatePayload(VrmSyncState.read(buf))
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record S2CPlayerStatePayload(UUID playerUuid, VrmSyncState state) implements CustomPacketPayload {
		public static final Type<S2CPlayerStatePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "s2c_player_state"));
		public static final StreamCodec<FriendlyByteBuf, S2CPlayerStatePayload> CODEC = CustomPacketPayload.codec(
				(payload, buf) -> {
					buf.writeUUID(payload.playerUuid());
					payload.state().write(buf);
				},
				buf -> new S2CPlayerStatePayload(buf.readUUID(), VrmSyncState.read(buf))
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record C2SRequestModelPayload(String sha256) implements CustomPacketPayload {
		public static final Type<C2SRequestModelPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "c2s_request_model"));
		public static final StreamCodec<FriendlyByteBuf, C2SRequestModelPayload> CODEC = CustomPacketPayload.codec(
				(payload, buf) -> buf.writeUtf(payload.sha256(), 128),
				buf -> new C2SRequestModelPayload(buf.readUtf(128))
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record S2CRequestUploadPayload(String sha256) implements CustomPacketPayload {
		public static final Type<S2CRequestUploadPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "s2c_request_upload"));
		public static final StreamCodec<FriendlyByteBuf, S2CRequestUploadPayload> CODEC = CustomPacketPayload.codec(
				(payload, buf) -> buf.writeUtf(payload.sha256(), 128),
				buf -> new S2CRequestUploadPayload(buf.readUtf(128))
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record C2SUploadChunkPayload(
			String sha256,
			int totalSize,
			int chunkIndex,
			int totalChunks,
			byte[] data
	) implements CustomPacketPayload {
		public static final Type<C2SUploadChunkPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "c2s_upload_chunk"));
		public static final StreamCodec<FriendlyByteBuf, C2SUploadChunkPayload> CODEC = CustomPacketPayload.codec(
				(payload, buf) -> {
					buf.writeUtf(payload.sha256(), 128);
					buf.writeVarInt(payload.totalSize());
					buf.writeVarInt(payload.chunkIndex());
					buf.writeVarInt(payload.totalChunks());
					buf.writeByteArray(payload.data());
				},
				buf -> new C2SUploadChunkPayload(
						buf.readUtf(128),
						buf.readVarInt(),
						buf.readVarInt(),
						buf.readVarInt(),
						buf.readByteArray(CHUNK_SIZE + 1024)
				)
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record S2CModelChunkPayload(
			String sha256,
			int totalSize,
			int chunkIndex,
			int totalChunks,
			byte[] data
	) implements CustomPacketPayload {
		public static final Type<S2CModelChunkPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VrmCraftMod.MOD_ID, "s2c_model_chunk"));
		public static final StreamCodec<FriendlyByteBuf, S2CModelChunkPayload> CODEC = CustomPacketPayload.codec(
				(payload, buf) -> {
					buf.writeUtf(payload.sha256(), 128);
					buf.writeVarInt(payload.totalSize());
					buf.writeVarInt(payload.chunkIndex());
					buf.writeVarInt(payload.totalChunks());
					buf.writeByteArray(payload.data());
				},
				buf -> new S2CModelChunkPayload(
						buf.readUtf(128),
						buf.readVarInt(),
						buf.readVarInt(),
						buf.readVarInt(),
						buf.readByteArray(CHUNK_SIZE + 1024)
				)
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public static void registerPayloads() {
		PayloadTypeRegistry.serverboundPlay().register(C2SStatePayload.TYPE, C2SStatePayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(C2SRequestModelPayload.TYPE, C2SRequestModelPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(C2SUploadChunkPayload.TYPE, C2SUploadChunkPayload.CODEC);

		PayloadTypeRegistry.clientboundPlay().register(S2CPlayerStatePayload.TYPE, S2CPlayerStatePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(S2CRequestUploadPayload.TYPE, S2CRequestUploadPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(S2CModelChunkPayload.TYPE, S2CModelChunkPayload.CODEC);
	}
}
