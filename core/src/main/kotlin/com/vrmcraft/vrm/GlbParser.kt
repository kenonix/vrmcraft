package com.vrmcraft.vrm

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Parses binary glTF 2.0 (.glb / .vrm) containers into a JSON root and binary chunk buffer.
 */
object GlbParser {
	const val GLB_MAGIC: Int = 0x46546C67 // "glTF"
	const val CHUNK_JSON: Int = 0x4E4F534A // "JSON"
	const val CHUNK_BIN: Int = 0x004E4942 // "BIN\0"

	data class GlbContainer(val json: JsonObject, val binChunk: ByteArray) {
		fun json(): JsonObject = json
		fun binChunk(): ByteArray = binChunk
	}

	@JvmStatic
	@Throws(IOException::class)
	fun parse(fileBytes: ByteArray?): GlbContainer {
		if (fileBytes == null || fileBytes.size < 20) {
			throw IOException("Invalid GLB file: too small (${fileBytes?.size ?: 0} bytes)")
		}

		val buf = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN)
		val magic = buf.int
		val version = buf.int
		val totalLength = Integer.toUnsignedLong(buf.int)

		if (magic != GLB_MAGIC) {
			throw IOException(String.format("Invalid GLB magic: 0x%08X", magic))
		}
		if (version != 2) {
			throw IOException("Unsupported glTF version: $version")
		}
		if (totalLength > fileBytes.size) {
			throw IOException("Truncated GLB file: expected $totalLength bytes, got ${fileBytes.size}")
		}

		var jsonText: String? = null
		var binChunk = ByteArray(0)

		while (buf.position() + 8 <= totalLength) {
			val chunkLen = Integer.toUnsignedLong(buf.int)
			val chunkType = buf.int
			if (chunkLen > totalLength - buf.position()) {
				throw IOException("Invalid GLB chunk length: $chunkLen")
			}
			val lenInt = chunkLen.toInt()
			val chunkData = ByteArray(lenInt)
			buf.get(chunkData)

			if (chunkType == CHUNK_JSON && jsonText == null) {
				var trimmedLen = lenInt
				while (trimmedLen > 0 && (chunkData[trimmedLen - 1] == 0.toByte() || chunkData[trimmedLen - 1] == ' '.code.toByte())) {
					trimmedLen--
				}
				jsonText = String(chunkData, 0, trimmedLen, StandardCharsets.UTF_8)
			} else if (chunkType == CHUNK_BIN && binChunk.isEmpty()) {
				binChunk = chunkData
			}
		}

		if (jsonText.isNullOrEmpty()) {
			throw IOException("Missing JSON chunk in GLB file")
		}

		val json = try {
			JsonParser.parseString(jsonText).asJsonObject
		} catch (e: Exception) {
			throw IOException("Failed to parse glTF JSON chunk", e)
		}

		return GlbContainer(json, binChunk)
	}
}
