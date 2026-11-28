package com.vrmcraft.vrm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parses VRM 0.x and VRM 1.0 (.vrm / .glb) files into {@link VrmModelData}.
 */
public final class VrmParser {
	private static final int COMPONENT_BYTE = 5120;
	private static final int COMPONENT_UNSIGNED_BYTE = 5121;
	private static final int COMPONENT_SHORT = 5122;
	private static final int COMPONENT_UNSIGNED_SHORT = 5123;
	private static final int COMPONENT_UNSIGNED_INT = 5125;
	private static final int COMPONENT_FLOAT = 5126;

	private VrmParser() {
	}

	public static VrmModelData load(Path path) throws IOException {
		byte[] bytes = Files.readAllBytes(path);
		return parse(bytes);
	}

	public static VrmModelData parse(byte[] bytes) throws IOException {
		String sha256 = sha256Hex(bytes);
		GlbParser.GlbContainer container = GlbParser.parse(bytes);
		JsonObject root = container.json();
		byte[] bin = container.binChunk();

		JsonObject extensions = getObj(root, "extensions");
		JsonObject vrm0 = extensions != null ? getObj(extensions, "VRM") : null;
		JsonObject vrm1 = extensions != null ? getObj(extensions, "VRMC_vrm") : null;

		VrmVersion version = vrm1 != null ? VrmVersion.VRM_1_0 : VrmVersion.VRM_0_X;
		String title = "VRM Avatar";
		String author = "";
		if (vrm1 != null) {
			JsonObject meta = getObj(vrm1, "meta");
			if (meta != null) {
				title = getString(meta, "name", title);
				JsonArray authors = getArr(meta, "authors");
				if (authors != null && !authors.isEmpty()) {
					author = authors.get(0).getAsString();
				}
			}
		} else if (vrm0 != null) {
			JsonObject meta = getObj(vrm0, "meta");
			if (meta != null) {
				title = getString(meta, "title", title);
				author = getString(meta, "author", "");
			}
		}

		VrmModelData model = new VrmModelData(version, title, author, sha256);

		parseImagesAndTextures(root, bin, model);
		parseMaterials(root, vrm0, model);
		parseNodes(root, model);
		parseMeshes(root, bin, model);
		parseSkins(root, bin, model);

		if (vrm1 != null) {
			parseVrm1Humanoid(vrm1, model);
			parseVrm1Expressions(vrm1, model);
			JsonObject spring1 = extensions != null ? getObj(extensions, "VRMC_springBone") : null;
			if (spring1 != null) {
				parseVrm1SpringBones(spring1, model);
			}
		} else if (vrm0 != null) {
			parseVrm0Humanoid(vrm0, model);
			parseVrm0Expressions(vrm0, model);
			JsonObject secAnim = getObj(vrm0, "secondaryAnimation");
			if (secAnim != null) {
				parseVrm0SpringBones(secAnim, model);
			}
		}

		computeModelHeight(model);
		return model;
	}

	private static void parseImagesAndTextures(JsonObject root, byte[] bin, VrmModelData model) {
		JsonArray bufferViews = getArr(root, "bufferViews");
		JsonArray images = getArr(root, "images");
		if (images != null) {
			for (JsonElement elem : images) {
				JsonObject imgObj = elem.getAsJsonObject();
				String mime = getString(imgObj, "mimeType", "image/png");
				byte[] imgBytes = new byte[0];

				if (imgObj.has("bufferView") && bufferViews != null) {
					int bvIdx = imgObj.get("bufferView").getAsInt();
					if (bvIdx >= 0 && bvIdx < bufferViews.size()) {
						JsonObject bv = bufferViews.get(bvIdx).getAsJsonObject();
						int offset = getInt(bv, "byteOffset", 0);
						int length = getInt(bv, "byteLength", 0);
						if (offset >= 0 && length > 0 && offset + length <= bin.length) {
							imgBytes = new byte[length];
							System.arraycopy(bin, offset, imgBytes, 0, length);
						}
					}
				} else if (imgObj.has("uri")) {
					String uri = imgObj.get("uri").getAsString();
					if (uri.startsWith("data:")) {
						int comma = uri.indexOf(',');
						if (comma > 0) {
							String header = uri.substring(5, comma);
							int semi = header.indexOf(';');
							if (semi > 0) {
								mime = header.substring(0, semi);
							}
							if (header.contains("base64")) {
								imgBytes = Base64.getDecoder().decode(uri.substring(comma + 1));
							}
						}
					}
				}
				model.images.add(new VrmModelData.ImageData(imgBytes, mime));
			}
		}

		JsonArray textures = getArr(root, "textures");
		if (textures != null) {
			for (JsonElement elem : textures) {
				JsonObject texObj = elem.getAsJsonObject();
				int source = getInt(texObj, "source", -1);
				model.textureToImageIndex.add(source);
			}
		}
	}

	private static void parseMaterials(JsonObject root, JsonObject vrm0, VrmModelData model) {
		JsonArray materials = getArr(root, "materials");
		JsonArray vrm0Props = vrm0 != null ? getArr(vrm0, "materialProperties") : null;
		if (materials == null) {
			return;
		}
		for (int i = 0; i < materials.size(); i++) {
			JsonObject matObj = materials.get(i).getAsJsonObject();
			VrmMaterialData mat = new VrmMaterialData(getString(matObj, "name", "mat_" + i));
			mat.doubleSided = getBool(matObj, "doubleSided", false);
			mat.alphaCutoff = getFloat(matObj, "alphaCutoff", 0.5f);

			String alphaMode = getString(matObj, "alphaMode", "OPAQUE");
			mat.alphaMode = switch (alphaMode.toUpperCase(Locale.ROOT)) {
				case "MASK" -> VrmMaterialData.AlphaMode.MASK;
				case "BLEND" -> VrmMaterialData.AlphaMode.BLEND;
				default -> VrmMaterialData.AlphaMode.OPAQUE;
			};

			JsonObject pbr = getObj(matObj, "pbrMetallicRoughness");
			if (pbr != null) {
				JsonArray color = getArr(pbr, "baseColorFactor");
				if (color != null && color.size() >= 4) {
					mat.r = color.get(0).getAsFloat();
					mat.g = color.get(1).getAsFloat();
					mat.b = color.get(2).getAsFloat();
					mat.a = color.get(3).getAsFloat();
				}
				JsonObject baseTex = getObj(pbr, "baseColorTexture");
				if (baseTex != null) {
					mat.baseColorTextureIndex = getInt(baseTex, "index", -1);
				}
			}

			JsonObject matExt = getObj(matObj, "extensions");
			if (matExt != null) {
				if (matExt.has("KHR_materials_unlit") || matExt.has("VRMC_materials_mtoon")) {
					mat.unlit = true;
				}
			}

			// Apply VRM 0.x MToon overrides if present
			if (vrm0Props != null && i < vrm0Props.size()) {
				JsonObject mprop = vrm0Props.get(i).getAsJsonObject();
				String shader = getString(mprop, "shader", "");
				if (shader.contains("MToon") || shader.contains("Unlit")) {
					mat.unlit = true;
				}
				JsonObject texProps = getObj(mprop, "textureProperties");
				if (texProps != null && texProps.has("_MainTex") && mat.baseColorTextureIndex < 0) {
					mat.baseColorTextureIndex = texProps.get("_MainTex").getAsInt();
				}
				JsonObject vecProps = getObj(mprop, "vectorProperties");
				if (vecProps != null && vecProps.has("_Color")) {
					JsonArray col = vecProps.getAsJsonArray("_Color");
					if (col != null && col.size() >= 4) {
						mat.r = col.get(0).getAsFloat();
						mat.g = col.get(1).getAsFloat();
						mat.b = col.get(2).getAsFloat();
						mat.a = col.get(3).getAsFloat();
					}
				}
				JsonObject floatProps = getObj(mprop, "floatProperties");
				if (floatProps != null) {
					if (floatProps.has("_Cutoff")) {
						mat.alphaCutoff = floatProps.get("_Cutoff").getAsFloat();
					}
					if (floatProps.has("_CullMode") && floatProps.get("_CullMode").getAsFloat() == 0f) {
						mat.doubleSided = true;
					}
					if (floatProps.has("_BlendMode")) {
						int blendMode = Math.round(floatProps.get("_BlendMode").getAsFloat());
						if (blendMode == 1) {
							mat.alphaMode = VrmMaterialData.AlphaMode.MASK;
						} else if (blendMode >= 2) {
							mat.alphaMode = VrmMaterialData.AlphaMode.BLEND;
						}
					}
				}
				JsonObject kwMap = getObj(mprop, "keywordMap");
				if (kwMap != null) {
					if (getBool(kwMap, "_ALPHABLEND_ON", false)) {
						mat.alphaMode = VrmMaterialData.AlphaMode.BLEND;
					} else if (getBool(kwMap, "_ALPHATEST_ON", false)) {
						mat.alphaMode = VrmMaterialData.AlphaMode.MASK;
					}
				}
			}

			model.materials.add(mat);
		}
	}

	private static void parseNodes(JsonObject root, VrmModelData model) {
		JsonArray nodesArr = getArr(root, "nodes");
		if (nodesArr == null) {
			return;
		}
		for (int i = 0; i < nodesArr.size(); i++) {
			JsonObject nObj = nodesArr.get(i).getAsJsonObject();
			VrmNodeData node = new VrmNodeData(i, getString(nObj, "name", "node_" + i));
			node.meshIndex = getInt(nObj, "mesh", -1);
			node.skinIndex = getInt(nObj, "skin", -1);

			if (nObj.has("matrix")) {
				JsonArray m = nObj.getAsJsonArray("matrix");
				float[] mf = new float[16];
				for (int k = 0; k < 16 && k < m.size(); k++) {
					mf[k] = m.get(k).getAsFloat();
				}
				Matrix4f mat = new Matrix4f().set(mf);
				mat.getTranslation(node.restTranslation);
				mat.getUnnormalizedRotation(node.restRotation);
				mat.getScale(node.restScale);
			} else {
				if (nObj.has("translation")) {
					JsonArray t = nObj.getAsJsonArray("translation");
					node.restTranslation.set(t.get(0).getAsFloat(), t.get(1).getAsFloat(), t.get(2).getAsFloat());
				}
				if (nObj.has("rotation")) {
					JsonArray r = nObj.getAsJsonArray("rotation");
					node.restRotation.set(r.get(0).getAsFloat(), r.get(1).getAsFloat(), r.get(2).getAsFloat(), r.get(3).getAsFloat()).normalize();
				}
				if (nObj.has("scale")) {
					JsonArray s = nObj.getAsJsonArray("scale");
					node.restScale.set(s.get(0).getAsFloat(), s.get(1).getAsFloat(), s.get(2).getAsFloat());
				}
			}
			node.computeRestLocalMatrix();

			JsonArray children = getArr(nObj, "children");
			if (children != null) {
				for (JsonElement c : children) {
					node.children.add(c.getAsInt());
				}
			}
			model.nodes.add(node);
		}

		for (VrmNodeData node : model.nodes) {
			for (int childIdx : node.children) {
				if (childIdx >= 0 && childIdx < model.nodes.size()) {
					model.nodes.get(childIdx).parentIndex = node.index;
				}
			}
		}

		// Determine root nodes from active scene or parentless nodes
		Set<Integer> sceneRoots = new HashSet<>();
		JsonArray scenes = getArr(root, "scenes");
		int defaultScene = getInt(root, "scene", 0);
		if (scenes != null && defaultScene >= 0 && defaultScene < scenes.size()) {
			JsonArray sNodes = getArr(scenes.get(defaultScene).getAsJsonObject(), "nodes");
			if (sNodes != null) {
				for (JsonElement e : sNodes) {
					sceneRoots.add(e.getAsInt());
				}
			}
		}
		for (VrmNodeData node : model.nodes) {
			if (node.parentIndex == -1 && (sceneRoots.isEmpty() || sceneRoots.contains(node.index))) {
				model.rootNodeIndices.add(node.index);
			}
		}
		if (model.rootNodeIndices.isEmpty()) {
			for (VrmNodeData node : model.nodes) {
				if (node.parentIndex == -1) {
					model.rootNodeIndices.add(node.index);
				}
			}
		}

		// Compute topological traversal order
		boolean[] visited = new boolean[model.nodes.size()];
		for (int rootIdx : model.rootNodeIndices) {
			dfsOrder(rootIdx, model, visited);
		}
		for (int i = 0; i < model.nodes.size(); i++) {
			if (!visited[i]) {
				dfsOrder(i, model, visited);
			}
		}
	}

	private static void dfsOrder(int nodeIdx, VrmModelData model, boolean[] visited) {
		if (nodeIdx < 0 || nodeIdx >= model.nodes.size() || visited[nodeIdx]) {
			return;
		}
		visited[nodeIdx] = true;
		model.topologicalNodeOrder.add(nodeIdx);
		for (int child : model.nodes.get(nodeIdx).children) {
			dfsOrder(child, model, visited);
		}
	}

	private static void parseMeshes(JsonObject root, byte[] bin, VrmModelData model) {
		JsonArray meshesArr = getArr(root, "meshes");
		if (meshesArr == null) {
			return;
		}
		for (int m = 0; m < meshesArr.size(); m++) {
			JsonObject mObj = meshesArr.get(m).getAsJsonObject();
			VrmMeshData mesh = new VrmMeshData(getString(mObj, "name", "mesh_" + m));
			JsonArray primitives = getArr(mObj, "primitives");
			if (primitives != null) {
				for (JsonElement pElem : primitives) {
					JsonObject pObj = pElem.getAsJsonObject();
					int mode = getInt(pObj, "mode", 4);
					if (mode != 4) {
						continue; // Only TRIANGLES supported
					}
					JsonObject attrs = getObj(pObj, "attributes");
					if (attrs == null || !attrs.has("POSITION")) {
						continue;
					}

					float[] positions = readFloatAccessor(root, bin, attrs.get("POSITION").getAsInt(), 3);
					int vertexCount = positions.length / 3;

					float[] normals = attrs.has("NORMAL")
							? readFloatAccessor(root, bin, attrs.get("NORMAL").getAsInt(), 3)
							: defaultNormals(vertexCount);
					float[] texCoords = attrs.has("TEXCOORD_0")
							? readFloatAccessor(root, bin, attrs.get("TEXCOORD_0").getAsInt(), 2)
							: new float[vertexCount * 2];
					int[] joints = attrs.has("JOINTS_0")
							? readIntAccessor(root, bin, attrs.get("JOINTS_0").getAsInt(), 4)
							: new int[vertexCount * 4];
					float[] weights = attrs.has("WEIGHTS_0")
							? readFloatAccessor(root, bin, attrs.get("WEIGHTS_0").getAsInt(), 4)
							: defaultWeights(vertexCount);

					// Normalize weights per vertex
					for (int v = 0; v < vertexCount; v++) {
						int base = v * 4;
						float sum = weights[base] + weights[base + 1] + weights[base + 2] + weights[base + 3];
						if (sum > 1e-6f) {
							float inv = 1f / sum;
							weights[base] *= inv;
							weights[base + 1] *= inv;
							weights[base + 2] *= inv;
							weights[base + 3] *= inv;
						} else {
							weights[base] = 1f;
						}
					}

					int[] indices;
					if (pObj.has("indices")) {
						indices = readIntAccessor(root, bin, pObj.get("indices").getAsInt(), 1);
					} else {
						indices = new int[vertexCount];
						for (int v = 0; v < vertexCount; v++) {
							indices[v] = v;
						}
					}

					int materialIndex = getInt(pObj, "material", -1);
					VrmMeshData.Primitive prim = new VrmMeshData.Primitive(
							positions, normals, texCoords, joints, weights, indices, materialIndex
					);

					JsonArray targets = getArr(pObj, "targets");
					if (targets != null) {
						for (JsonElement tElem : targets) {
							JsonObject tObj = tElem.getAsJsonObject();
							float[] posDeltas = tObj.has("POSITION")
									? readFloatAccessor(root, bin, tObj.get("POSITION").getAsInt(), 3)
									: new float[vertexCount * 3];
							float[] normDeltas = tObj.has("NORMAL")
									? readFloatAccessor(root, bin, tObj.get("NORMAL").getAsInt(), 3)
									: new float[vertexCount * 3];
							prim.morphTargets.add(new VrmMeshData.MorphTarget(posDeltas, normDeltas));
						}
					}

					mesh.primitives.add(prim);
				}
			}
			model.meshes.add(mesh);
		}
	}

	private static void parseSkins(JsonObject root, byte[] bin, VrmModelData model) {
		JsonArray skinsArr = getArr(root, "skins");
		if (skinsArr == null) {
			return;
		}
		for (JsonElement sElem : skinsArr) {
			JsonObject sObj = sElem.getAsJsonObject();
			JsonArray jointsArr = getArr(sObj, "joints");
			if (jointsArr == null) {
				model.skins.add(new VrmSkinData(new int[0], new Matrix4f[0], -1));
				continue;
			}
			int[] joints = new int[jointsArr.size()];
			for (int i = 0; i < joints.length; i++) {
				joints[i] = jointsArr.get(i).getAsInt();
			}
			Matrix4f[] ibms = new Matrix4f[joints.length];
			if (sObj.has("inverseBindMatrices")) {
				float[] raw = readFloatAccessor(root, bin, sObj.get("inverseBindMatrices").getAsInt(), 16);
				for (int i = 0; i < joints.length; i++) {
					Matrix4f m = new Matrix4f();
					if ((i + 1) * 16 <= raw.length) {
						m.set(raw, i * 16);
					}
					ibms[i] = m;
				}
			} else {
				for (int i = 0; i < joints.length; i++) {
					ibms[i] = new Matrix4f();
				}
			}
			int skeleton = getInt(sObj, "skeleton", -1);
			model.skins.add(new VrmSkinData(joints, ibms, skeleton));
		}
	}

	private static void parseVrm0Humanoid(JsonObject vrm0, VrmModelData model) {
		JsonObject humanoid = getObj(vrm0, "humanoid");
		if (humanoid == null) {
			return;
		}
		JsonArray bones = getArr(humanoid, "humanBones");
		if (bones == null) {
			return;
		}
		for (JsonElement bElem : bones) {
			JsonObject bObj = bElem.getAsJsonObject();
			String boneName = getString(bObj, "bone", null);
			int nodeIdx = getInt(bObj, "node", -1);
			HumanoidBone bone = HumanoidBone.fromVrmName(boneName);
			if (bone != null && nodeIdx >= 0 && nodeIdx < model.nodes.size()) {
				model.humanoidBones.put(bone, nodeIdx);
			}
		}
	}

	private static void parseVrm1Humanoid(JsonObject vrm1, VrmModelData model) {
		JsonObject humanoid = getObj(vrm1, "humanoid");
		if (humanoid == null) {
			return;
		}
		JsonObject bones = getObj(humanoid, "humanBones");
		if (bones == null) {
			return;
		}
		for (Map.Entry<String, JsonElement> entry : bones.entrySet()) {
			HumanoidBone bone = HumanoidBone.fromVrmName(entry.getKey());
			if (bone != null && entry.getValue().isJsonObject()) {
				int nodeIdx = getInt(entry.getValue().getAsJsonObject(), "node", -1);
				if (nodeIdx >= 0 && nodeIdx < model.nodes.size()) {
					model.humanoidBones.put(bone, nodeIdx);
				}
			}
		}
	}

	private static void parseVrm0Expressions(JsonObject vrm0, VrmModelData model) {
		JsonObject bsm = getObj(vrm0, "blendShapeMaster");
		if (bsm == null) {
			return;
		}
		JsonArray groups = getArr(bsm, "blendShapeGroups");
		if (groups == null) {
			return;
		}
		for (JsonElement gElem : groups) {
			JsonObject gObj = gElem.getAsJsonObject();
			String preset = getString(gObj, "presetName", "unknown");
			String rawName = getString(gObj, "name", preset);
			String canonical = normalizeVrm0ExpressionName(preset, rawName);
			boolean isBinary = getBool(gObj, "isBinary", false);
			VrmExpressionData expr = new VrmExpressionData(canonical, isBinary);

			JsonArray binds = getArr(gObj, "binds");
			if (binds != null) {
				for (JsonElement bElem : binds) {
					JsonObject bObj = bElem.getAsJsonObject();
					int mesh = getInt(bObj, "mesh", -1);
					int index = getInt(bObj, "index", -1);
					float weight = getFloat(bObj, "weight", 100f) / 100f;
					if (mesh >= 0 && index >= 0) {
						expr.morphBinds.add(new VrmExpressionData.MorphBind(mesh, index, weight));
					}
				}
			}
			model.expressions.putIfAbsent(canonical, expr);
		}
	}

	private static String normalizeVrm0ExpressionName(String preset, String rawName) {
		if (preset == null) {
			return rawName.toLowerCase(Locale.ROOT);
		}
		return switch (preset.toLowerCase(Locale.ROOT)) {
			case "joy" -> "happy";
			case "sorrow" -> "sad";
			case "fun" -> "relaxed";
			case "blink_l" -> "blinkLeft";
			case "blink_r" -> "blinkRight";
			case "a" -> "aa";
			case "i" -> "ih";
			case "u" -> "ou";
			case "e" -> "ee";
			case "o" -> "oh";
			case "unknown" -> rawName.toLowerCase(Locale.ROOT);
			default -> preset.toLowerCase(Locale.ROOT);
		};
	}

	private static void parseVrm1Expressions(JsonObject vrm1, VrmModelData model) {
		JsonObject exprRoot = getObj(vrm1, "expressions");
		if (exprRoot == null) {
			return;
		}
		parseVrm1ExprMap(getObj(exprRoot, "preset"), model);
		parseVrm1ExprMap(getObj(exprRoot, "custom"), model);
	}

	private static void parseVrm1ExprMap(JsonObject mapObj, VrmModelData model) {
		if (mapObj == null) {
			return;
		}
		for (Map.Entry<String, JsonElement> entry : mapObj.entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject eObj = entry.getValue().getAsJsonObject();
			boolean isBinary = getBool(eObj, "isBinary", false);
			VrmExpressionData expr = new VrmExpressionData(entry.getKey(), isBinary);
			JsonArray binds = getArr(eObj, "morphTargetBinds");
			if (binds != null) {
				for (JsonElement bElem : binds) {
					JsonObject bObj = bElem.getAsJsonObject();
					int nodeIdx = getInt(bObj, "node", -1);
					int index = getInt(bObj, "index", -1);
					float weight = getFloat(bObj, "weight", 1f);
					if (nodeIdx >= 0 && nodeIdx < model.nodes.size() && index >= 0) {
						int meshIdx = model.nodes.get(nodeIdx).meshIndex;
						if (meshIdx >= 0) {
							expr.morphBinds.add(new VrmExpressionData.MorphBind(meshIdx, index, weight));
						}
					}
				}
			}
			model.expressions.put(entry.getKey(), expr);
		}
	}

	private static void parseVrm0SpringBones(JsonObject secAnim, VrmModelData model) {
		JsonArray colGroups = getArr(secAnim, "colliderGroups");
		if (colGroups != null) {
			for (JsonElement cgElem : colGroups) {
				JsonObject cgObj = cgElem.getAsJsonObject();
				int nodeIdx = getInt(cgObj, "node", -1);
				VrmSpringBoneData.ColliderGroup group = new VrmSpringBoneData.ColliderGroup();
				JsonArray cols = getArr(cgObj, "colliders");
				if (cols != null && nodeIdx >= 0 && nodeIdx < model.nodes.size()) {
					for (JsonElement cElem : cols) {
						JsonObject cObj = cElem.getAsJsonObject();
						Vector3f offset = readVec3Obj(getObj(cObj, "offset"), 0f, 0f, 0f);
						float radius = getFloat(cObj, "radius", 0.05f);
						int idx = model.springBoneData.colliders.size();
						model.springBoneData.colliders.add(
								new VrmSpringBoneData.Collider(nodeIdx, offset, new Vector3f(offset), radius, false)
						);
						group.colliderIndices.add(idx);
					}
				}
				model.springBoneData.colliderGroups.add(group);
			}
		}

		JsonArray boneGroups = getArr(secAnim, "boneGroups");
		if (boneGroups != null) {
			for (int g = 0; g < boneGroups.size(); g++) {
				JsonObject bgObj = boneGroups.get(g).getAsJsonObject();
				// VRM 0.x spec famously misspelled stiffness as "stiffiness"
				float stiffness = bgObj.has("stiffiness")
						? getFloat(bgObj, "stiffiness", 1f)
						: getFloat(bgObj, "stiffness", 1f);
				float gravityPower = getFloat(bgObj, "gravityPower", 0f);
				Vector3f gravityDir = readVec3Obj(getObj(bgObj, "gravityDir"), 0f, -1f, 0f);
				if (gravityDir.lengthSquared() > 1e-6f) {
					gravityDir.normalize();
				} else {
					gravityDir.set(0f, -1f, 0f);
				}
				float dragForce = getFloat(bgObj, "dragForce", 0.4f);
				float hitRadius = getFloat(bgObj, "hitRadius", 0.02f);
				int center = getInt(bgObj, "center", -1);
				String comment = getString(bgObj, "comment", "group_" + g);

				List<Integer> cgIndices = new ArrayList<>();
				JsonArray cgs = getArr(bgObj, "colliderGroups");
				if (cgs != null) {
					for (JsonElement e : cgs) {
						cgIndices.add(e.getAsInt());
					}
				}

				JsonArray roots = getArr(bgObj, "bones");
				if (roots != null) {
					for (JsonElement rElem : roots) {
						int rootNode = rElem.getAsInt();
						if (rootNode < 0 || rootNode >= model.nodes.size()) {
							continue;
						}
						VrmSpringBoneData.SpringChain chain = new VrmSpringBoneData.SpringChain(comment, center);
						chain.colliderGroupIndices.addAll(cgIndices);
						collectVrm0SpringChain(model, rootNode, hitRadius, stiffness, gravityPower, gravityDir, dragForce, chain);
						if (!chain.joints.isEmpty()) {
							model.springBoneData.chains.add(chain);
						}
					}
				}
			}
		}
	}

	private static void collectVrm0SpringChain(
			VrmModelData model,
			int nodeIdx,
			float hitRadius,
			float stiffness,
			float gravityPower,
			Vector3f gravityDir,
			float dragForce,
			VrmSpringBoneData.SpringChain chain
	) {
		VrmNodeData node = model.nodes.get(nodeIdx);
		chain.joints.add(new VrmSpringBoneData.Joint(
				nodeIdx, hitRadius, stiffness, gravityPower, new Vector3f(gravityDir), dragForce
		));
		if (!node.children.isEmpty()) {
			collectVrm0SpringChain(
					model, node.children.get(0), hitRadius, stiffness, gravityPower, gravityDir, dragForce, chain
			);
		}
	}

	private static void parseVrm1SpringBones(JsonObject spring1, VrmModelData model) {
		JsonArray colliders = getArr(spring1, "colliders");
		if (colliders != null) {
			for (JsonElement cElem : colliders) {
				JsonObject cObj = cElem.getAsJsonObject();
				int nodeIdx = getInt(cObj, "node", -1);
				JsonObject shape = getObj(cObj, "shape");
				Vector3f offset = new Vector3f();
				Vector3f tail = new Vector3f();
				float radius = 0.05f;
				boolean isCapsule = false;
				if (shape != null) {
					if (shape.has("sphere")) {
						JsonObject s = getObj(shape, "sphere");
						offset = readVec3Arr(getArr(s, "offset"), 0f, 0f, 0f);
						radius = getFloat(s, "radius", 0.05f);
					} else if (shape.has("capsule")) {
						JsonObject cap = getObj(shape, "capsule");
						offset = readVec3Arr(getArr(cap, "offset"), 0f, 0f, 0f);
						tail = readVec3Arr(getArr(cap, "tail"), 0f, 0.1f, 0f);
						radius = getFloat(cap, "radius", 0.05f);
						isCapsule = true;
					}
				}
				model.springBoneData.colliders.add(
						new VrmSpringBoneData.Collider(nodeIdx, offset, tail, radius, isCapsule)
				);
			}
		}

		JsonArray colGroups = getArr(spring1, "colliderGroups");
		if (colGroups != null) {
			for (JsonElement cgElem : colGroups) {
				JsonObject cgObj = cgElem.getAsJsonObject();
				VrmSpringBoneData.ColliderGroup group = new VrmSpringBoneData.ColliderGroup();
				JsonArray cols = getArr(cgObj, "colliders");
				if (cols != null) {
					for (JsonElement e : cols) {
						group.colliderIndices.add(e.getAsInt());
					}
				}
				model.springBoneData.colliderGroups.add(group);
			}
		}

		JsonArray springs = getArr(spring1, "springs");
		if (springs != null) {
			for (int i = 0; i < springs.size(); i++) {
				JsonObject sObj = springs.get(i).getAsJsonObject();
				VrmSpringBoneData.SpringChain chain = new VrmSpringBoneData.SpringChain(
						getString(sObj, "name", "spring_" + i),
						getInt(sObj, "center", -1)
				);
				JsonArray cgs = getArr(sObj, "colliderGroups");
				if (cgs != null) {
					for (JsonElement e : cgs) {
						chain.colliderGroupIndices.add(e.getAsInt());
					}
				}
				JsonArray joints = getArr(sObj, "joints");
				if (joints != null) {
					for (JsonElement jElem : joints) {
						JsonObject jObj = jElem.getAsJsonObject();
						int nodeIdx = getInt(jObj, "node", -1);
						if (nodeIdx < 0 || nodeIdx >= model.nodes.size()) {
							continue;
						}
						float hitRadius = getFloat(jObj, "hitRadius", 0.02f);
						float stiffness = getFloat(jObj, "stiffness", 1f);
						float gravityPower = getFloat(jObj, "gravityPower", 0f);
						Vector3f gravityDir = readVec3Arr(getArr(jObj, "gravityDir"), 0f, -1f, 0f);
						if (gravityDir.lengthSquared() > 1e-6f) {
							gravityDir.normalize();
						} else {
							gravityDir.set(0f, -1f, 0f);
						}
						float dragForce = getFloat(jObj, "dragForce", 0.5f);
						chain.joints.add(new VrmSpringBoneData.Joint(
								nodeIdx, hitRadius, stiffness, gravityPower, gravityDir, dragForce
						));
					}
				}
				if (!chain.joints.isEmpty()) {
					model.springBoneData.chains.add(chain);
				}
			}
		}
	}

	private static void computeModelHeight(VrmModelData model) {
		if (model.nodes.isEmpty()) {
			return;
		}
		Matrix4f[] world = new Matrix4f[model.nodes.size()];
		for (int nodeIdx : model.topologicalNodeOrder) {
			VrmNodeData node = model.nodes.get(nodeIdx);
			if (node.parentIndex >= 0 && world[node.parentIndex] != null) {
				world[nodeIdx] = new Matrix4f(world[node.parentIndex]).mul(node.restLocalMatrix);
			} else {
				world[nodeIdx] = new Matrix4f(node.restLocalMatrix);
			}
		}

		int headIdx = model.getHumanoidNode(HumanoidBone.HEAD);
		int leftFootIdx = model.getHumanoidNode(HumanoidBone.LEFT_FOOT);
		int rightFootIdx = model.getHumanoidNode(HumanoidBone.RIGHT_FOOT);
		if (headIdx >= 0 && world[headIdx] != null) {
			float headY = world[headIdx].m31();
			float footY = 0f;
			if (leftFootIdx >= 0 && world[leftFootIdx] != null) {
				footY = world[leftFootIdx].m31();
			} else if (rightFootIdx >= 0 && world[rightFootIdx] != null) {
				footY = world[rightFootIdx].m31();
			}
			float span = Math.abs(headY - footY);
			if (span > 0.3f && span < 5.0f) {
				// Approximate top of head above head bone (~0.18m)
				model.modelHeightMeters = span + 0.18f;
				return;
			}
		}

		float minY = Float.POSITIVE_INFINITY;
		float maxY = Float.NEGATIVE_INFINITY;
		for (VrmMeshData mesh : model.meshes) {
			for (VrmMeshData.Primitive prim : mesh.primitives) {
				for (int i = 1; i < prim.positions.length; i += 3) {
					minY = Math.min(minY, prim.positions[i]);
					maxY = Math.max(maxY, prim.positions[i]);
				}
			}
		}
		if (Float.isFinite(minY) && Float.isFinite(maxY) && maxY > minY) {
			model.modelHeightMeters = maxY - minY;
		}
	}

	private static float[] readFloatAccessor(JsonObject root, byte[] bin, int accessorIndex, int expectedComponents) {
		JsonArray accessors = getArr(root, "accessors");
		if (accessors == null || accessorIndex < 0 || accessorIndex >= accessors.size()) {
			return new float[0];
		}
		JsonObject acc = accessors.get(accessorIndex).getAsJsonObject();
		int count = getInt(acc, "count", 0);
		int componentType = getInt(acc, "componentType", COMPONENT_FLOAT);
		boolean normalized = getBool(acc, "normalized", false);
		int compCount = Math.max(expectedComponents, componentCountForType(getString(acc, "type", "SCALAR")));
		float[] out = new float[count * compCount];

		if (acc.has("bufferView")) {
			JsonArray bufferViews = getArr(root, "bufferViews");
			JsonObject bv = bufferViews.get(acc.get("bufferView").getAsInt()).getAsJsonObject();
			int bvOffset = getInt(bv, "byteOffset", 0);
			int accOffset = getInt(acc, "byteOffset", 0);
			int compSize = componentByteSize(componentType);
			int stride = getInt(bv, "byteStride", compSize * compCount);
			ByteBuffer buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);

			for (int i = 0; i < count; i++) {
				int elemStart = bvOffset + accOffset + i * stride;
				for (int c = 0; c < compCount; c++) {
					int pos = elemStart + c * compSize;
					if (pos + compSize <= bin.length) {
						out[i * compCount + c] = readAsFloat(buf, pos, componentType, normalized);
					}
				}
			}
		}

		if (acc.has("sparse")) {
			applySparseFloat(root, bin, getObj(acc, "sparse"), compCount, out);
		}
		return out;
	}

	private static void applySparseFloat(JsonObject root, byte[] bin, JsonObject sparse, int compCount, float[] out) {
		if (sparse == null) {
			return;
		}
		int sparseCount = getInt(sparse, "count", 0);
		JsonObject indicesObj = getObj(sparse, "indices");
		JsonObject valuesObj = getObj(sparse, "values");
		if (sparseCount <= 0 || indicesObj == null || valuesObj == null) {
			return;
		}
		JsonArray bufferViews = getArr(root, "bufferViews");
		if (bufferViews == null) {
			return;
		}

		int idxBvIdx = getInt(indicesObj, "bufferView", -1);
		int idxBvOff = getInt(bufferViews.get(idxBvIdx).getAsJsonObject(), "byteOffset", 0);
		int idxOff = getInt(indicesObj, "byteOffset", 0);
		int idxCompType = getInt(indicesObj, "componentType", COMPONENT_UNSIGNED_SHORT);
		int idxCompSize = componentByteSize(idxCompType);

		int valBvIdx = getInt(valuesObj, "bufferView", -1);
		int valBvOff = getInt(bufferViews.get(valBvIdx).getAsJsonObject(), "byteOffset", 0);
		int valOff = getInt(valuesObj, "byteOffset", 0);

		ByteBuffer buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < sparseCount; i++) {
			int idxPos = idxBvOff + idxOff + i * idxCompSize;
			int targetVertex = readAsInt(buf, idxPos, idxCompType);
			if (targetVertex < 0 || (targetVertex + 1) * compCount > out.length) {
				continue;
			}
			int valPos = valBvOff + valOff + i * compCount * 4;
			for (int c = 0; c < compCount; c++) {
				if (valPos + c * 4 + 4 <= bin.length) {
					out[targetVertex * compCount + c] = buf.getFloat(valPos + c * 4);
				}
			}
		}
	}

	private static int[] readIntAccessor(JsonObject root, byte[] bin, int accessorIndex, int expectedComponents) {
		JsonArray accessors = getArr(root, "accessors");
		if (accessors == null || accessorIndex < 0 || accessorIndex >= accessors.size()) {
			return new int[0];
		}
		JsonObject acc = accessors.get(accessorIndex).getAsJsonObject();
		int count = getInt(acc, "count", 0);
		int componentType = getInt(acc, "componentType", COMPONENT_UNSIGNED_SHORT);
		int compCount = Math.max(expectedComponents, componentCountForType(getString(acc, "type", "SCALAR")));
		int[] out = new int[count * compCount];

		if (acc.has("bufferView")) {
			JsonArray bufferViews = getArr(root, "bufferViews");
			JsonObject bv = bufferViews.get(acc.get("bufferView").getAsInt()).getAsJsonObject();
			int bvOffset = getInt(bv, "byteOffset", 0);
			int accOffset = getInt(acc, "byteOffset", 0);
			int compSize = componentByteSize(componentType);
			int stride = getInt(bv, "byteStride", compSize * compCount);
			ByteBuffer buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);

			for (int i = 0; i < count; i++) {
				int elemStart = bvOffset + accOffset + i * stride;
				for (int c = 0; c < compCount; c++) {
					int pos = elemStart + c * compSize;
					if (pos + compSize <= bin.length) {
						out[i * compCount + c] = readAsInt(buf, pos, componentType);
					}
				}
			}
		}
		return out;
	}

	private static float readAsFloat(ByteBuffer buf, int pos, int componentType, boolean normalized) {
		return switch (componentType) {
			case COMPONENT_FLOAT -> buf.getFloat(pos);
			case COMPONENT_UNSIGNED_BYTE -> {
				int v = Byte.toUnsignedInt(buf.get(pos));
				yield normalized ? v / 255.0f : (float) v;
			}
			case COMPONENT_BYTE -> {
				int v = buf.get(pos);
				yield normalized ? Math.max(v / 127.0f, -1.0f) : (float) v;
			}
			case COMPONENT_UNSIGNED_SHORT -> {
				int v = Short.toUnsignedInt(buf.getShort(pos));
				yield normalized ? v / 65535.0f : (float) v;
			}
			case COMPONENT_SHORT -> {
				int v = buf.getShort(pos);
				yield normalized ? Math.max(v / 32767.0f, -1.0f) : (float) v;
			}
			case COMPONENT_UNSIGNED_INT -> (float) Integer.toUnsignedLong(buf.getInt(pos));
			default -> 0f;
		};
	}

	private static int readAsInt(ByteBuffer buf, int pos, int componentType) {
		return switch (componentType) {
			case COMPONENT_UNSIGNED_BYTE -> Byte.toUnsignedInt(buf.get(pos));
			case COMPONENT_BYTE -> buf.get(pos);
			case COMPONENT_UNSIGNED_SHORT -> Short.toUnsignedInt(buf.getShort(pos));
			case COMPONENT_SHORT -> buf.getShort(pos);
			case COMPONENT_UNSIGNED_INT -> buf.getInt(pos);
			case COMPONENT_FLOAT -> Math.round(buf.getFloat(pos));
			default -> 0;
		};
	}

	private static int componentByteSize(int componentType) {
		return switch (componentType) {
			case COMPONENT_BYTE, COMPONENT_UNSIGNED_BYTE -> 1;
			case COMPONENT_SHORT, COMPONENT_UNSIGNED_SHORT -> 2;
			default -> 4;
		};
	}

	private static int componentCountForType(String type) {
		return switch (type) {
			case "VEC2" -> 2;
			case "VEC3" -> 3;
			case "VEC4", "MAT2" -> 4;
			case "MAT3" -> 9;
			case "MAT4" -> 16;
			default -> 1;
		};
	}

	private static float[] defaultNormals(int vertexCount) {
		float[] normals = new float[vertexCount * 3];
		for (int i = 0; i < vertexCount; i++) {
			normals[i * 3 + 1] = 1f;
		}
		return normals;
	}

	private static float[] defaultWeights(int vertexCount) {
		float[] weights = new float[vertexCount * 4];
		for (int i = 0; i < vertexCount; i++) {
			weights[i * 4] = 1f;
		}
		return weights;
	}

	private static Vector3f readVec3Obj(JsonObject obj, float dx, float dy, float dz) {
		if (obj == null) {
			return new Vector3f(dx, dy, dz);
		}
		return new Vector3f(
				getFloat(obj, "x", dx),
				getFloat(obj, "y", dy),
				getFloat(obj, "z", dz)
		);
	}

	private static Vector3f readVec3Arr(JsonArray arr, float dx, float dy, float dz) {
		if (arr == null || arr.size() < 3) {
			return new Vector3f(dx, dy, dz);
		}
		return new Vector3f(arr.get(0).getAsFloat(), arr.get(1).getAsFloat(), arr.get(2).getAsFloat());
	}

	private static JsonObject getObj(JsonObject parent, String key) {
		if (parent == null || !parent.has(key) || !parent.get(key).isJsonObject()) {
			return null;
		}
		return parent.getAsJsonObject(key);
	}

	private static JsonArray getArr(JsonObject parent, String key) {
		if (parent == null || !parent.has(key) || !parent.get(key).isJsonArray()) {
			return null;
		}
		return parent.getAsJsonArray(key);
	}

	private static String getString(JsonObject parent, String key, String def) {
		if (parent == null || !parent.has(key) || parent.get(key).isJsonNull()) {
			return def;
		}
		return parent.get(key).getAsString();
	}

	private static int getInt(JsonObject parent, String key, int def) {
		if (parent == null || !parent.has(key) || parent.get(key).isJsonNull()) {
			return def;
		}
		return parent.get(key).getAsInt();
	}

	private static float getFloat(JsonObject parent, String key, float def) {
		if (parent == null || !parent.has(key) || parent.get(key).isJsonNull()) {
			return def;
		}
		return parent.get(key).getAsFloat();
	}

	private static boolean getBool(JsonObject parent, String key, boolean def) {
		if (parent == null || !parent.has(key) || parent.get(key).isJsonNull()) {
			return def;
		}
		return parent.get(key).getAsBoolean();
	}

	public static String sha256Hex(byte[] data) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(data);
			StringBuilder sb = new StringBuilder(hash.length * 2);
			for (byte b : hash) {
				sb.append(String.format("%02x", b));
			}
			return sb.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
