package com.vrmcraft.vrm;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Parses binary glTF 2.0 (.glb / .vrm) containers into a JSON root and binary chunk buffer.
 */
public final class GlbParser {
	public static final int GLB_MAGIC = 0x46546C67; // "glTF"
	public static final int CHUNK_JSON = 0x4E4F534A; // "JSON"
	public static final int CHUNK_BIN = 0x004E4942; // "BIN\0"

	public record GlbContainer(JsonObject json, byte[] binChunk) {
	}

	private GlbParser() {
	}

	public static GlbContainer parse(byte[] fileBytes) throws IOException {
		if (fileBytes == null || fileBytes.length < 20) {
			throw new IOException("Invalid GLB file: too small (" + (fileBytes == null ? 0 : fileBytes.length) + " bytes)");
		}

		ByteBuffer buf = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN);
		int magic = buf.getInt();
		int version = buf.getInt();
		long totalLength = Integer.toUnsignedLong(buf.getInt());

		if (magic != GLB_MAGIC) {
			throw new IOException(String.format("Invalid GLB magic: 0x%08X", magic));
		}
		if (version != 2) {
			throw new IOException("Unsupported glTF version: " + version);
		}
		if (totalLength > fileBytes.length) {
			throw new IOException("Truncated GLB file: expected " + totalLength + " bytes, got " + fileBytes.length);
		}

		String jsonText = null;
		byte[] binChunk = new byte[0];

		while (buf.position() + 8 <= totalLength) {
			long chunkLen = Integer.toUnsignedLong(buf.getInt());
			int chunkType = buf.getInt();
			if (chunkLen > totalLength - buf.position()) {
				throw new IOException("Invalid GLB chunk length: " + chunkLen);
			}
			int lenInt = (int) chunkLen;
			byte[] chunkData = new byte[lenInt];
			buf.get(chunkData);

			if (chunkType == CHUNK_JSON && jsonText == null) {
				int trimmedLen = lenInt;
				while (trimmedLen > 0 && (chunkData[trimmedLen - 1] == 0 || chunkData[trimmedLen - 1] == ' ')) {
					trimmedLen--;
				}
				jsonText = new String(chunkData, 0, trimmedLen, StandardCharsets.UTF_8);
			} else if (chunkType == CHUNK_BIN && binChunk.length == 0) {
				binChunk = chunkData;
			}
		}

		if (jsonText == null || jsonText.isEmpty()) {
			throw new IOException("Missing JSON chunk in GLB file");
		}

		JsonObject json;
		try {
			json = JsonParser.parseString(jsonText).getAsJsonObject();
		} catch (Exception e) {
			throw new IOException("Failed to parse glTF JSON chunk", e);
		}

		return new GlbContainer(json, binChunk);
	}
}
