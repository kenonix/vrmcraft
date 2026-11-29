package com.vrmcraft.vrm

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.joml.Matrix4f
import org.joml.Vector3f
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Base64
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Parses VRM 0.x and VRM 1.0 (.vrm / .glb) files into [VrmModelData].
 */
object VrmParser {
	private const val COMPONENT_BYTE = 5120
	private const val COMPONENT_UNSIGNED_BYTE = 5121
	private const val COMPONENT_SHORT = 5122
	private const val COMPONENT_UNSIGNED_SHORT = 5123
	private const val COMPONENT_UNSIGNED_INT = 5125
	private const val COMPONENT_FLOAT = 5126

	@JvmStatic
	@Throws(IOException::class)
	fun load(path: Path): VrmModelData = parse(Files.readAllBytes(path))

	@JvmStatic
	@Throws(IOException::class)
	fun parse(bytes: ByteArray): VrmModelData {
		val sha256 = sha256Hex(bytes)
		val container = GlbParser.parse(bytes)
		val root = container.json
		val bin = container.binChunk

		val extensions = getObj(root, "extensions")
		val vrm0 = extensions?.let { getObj(it, "VRM") }
		val vrm1 = extensions?.let { getObj(it, "VRMC_vrm") }

		val version = if (vrm1 != null) VrmVersion.VRM_1_0 else VrmVersion.VRM_0_X
		var title = "VRM Avatar"
		var author = ""
		if (vrm1 != null) {
			val meta = getObj(vrm1, "meta")
			if (meta != null) {
				title = getString(meta, "name", title) ?: title
				val authors = getArr(meta, "authors")
				if (authors != null && !authors.isEmpty) {
					author = authors[0].asString
				}
			}
		} else if (vrm0 != null) {
			val meta = getObj(vrm0, "meta")
			if (meta != null) {
				title = getString(meta, "title", title) ?: title
				author = getString(meta, "author", "") ?: ""
			}
		}

		val model = VrmModelData(version, title, author, sha256)

		parseImagesAndTextures(root, bin, model)
		parseMaterials(root, vrm0, model)
		parseNodes(root, model)
		parseMeshes(root, bin, model)
		parseSkins(root, bin, model)

		if (vrm1 != null) {
			parseVrm1Humanoid(vrm1, model)
			parseVrm1Expressions(vrm1, model)
			extensions?.let { getObj(it, "VRMC_springBone") }?.let { parseVrm1SpringBones(it, model) }
		} else if (vrm0 != null) {
			parseVrm0Humanoid(vrm0, model)
			parseVrm0Expressions(vrm0, model)
			getObj(vrm0, "secondaryAnimation")?.let { parseVrm0SpringBones(it, model) }
		}

		computeModelHeight(model)
		return model
	}

	private fun parseImagesAndTextures(root: JsonObject, bin: ByteArray, model: VrmModelData) {
		val bufferViews = getArr(root, "bufferViews")
		val images = getArr(root, "images")
		if (images != null) {
			for (elem in images) {
				val imgObj = elem.asJsonObject
				var mime = getString(imgObj, "mimeType", "image/png") ?: "image/png"
				var imgBytes = ByteArray(0)

				if (imgObj.has("bufferView") && bufferViews != null) {
					val bvIdx = imgObj["bufferView"].asInt
					if (bvIdx in 0 until bufferViews.size()) {
						val bv = bufferViews[bvIdx].asJsonObject
						val offset = getInt(bv, "byteOffset", 0)
						val length = getInt(bv, "byteLength", 0)
						if (offset >= 0 && length > 0 && offset + length <= bin.size) {
							imgBytes = bin.copyOfRange(offset, offset + length)
						}
					}
				} else if (imgObj.has("uri")) {
					val uri = imgObj["uri"].asString
					if (uri.startsWith("data:")) {
						val comma = uri.indexOf(',')
						if (comma > 0) {
							val header = uri.substring(5, comma)
							val semi = header.indexOf(';')
							if (semi > 0) {
								mime = header.substring(0, semi)
							}
							if (header.contains("base64")) {
								imgBytes = Base64.getDecoder().decode(uri.substring(comma + 1))
							}
						}
					}
				}
				model.images.add(VrmModelData.ImageData(imgBytes, mime))
			}
		}

		val textures = getArr(root, "textures")
		if (textures != null) {
			for (elem in textures) {
				val texObj = elem.asJsonObject
				model.textureToImageIndex.add(getInt(texObj, "source", -1))
			}
		}
	}

	private fun parseMaterials(root: JsonObject, vrm0: JsonObject?, model: VrmModelData) {
		val materials = getArr(root, "materials") ?: return
		val vrm0Props = vrm0?.let { getArr(it, "materialProperties") }

		for (i in 0 until materials.size()) {
			val matObj = materials[i].asJsonObject
			val mat = VrmMaterialData(getString(matObj, "name", "mat_$i"))
			mat.doubleSided = getBool(matObj, "doubleSided", false)
			mat.alphaCutoff = getFloat(matObj, "alphaCutoff", 0.5f)

			val alphaMode = getString(matObj, "alphaMode", "OPAQUE") ?: "OPAQUE"
			mat.alphaMode = when (alphaMode.uppercase(Locale.ROOT)) {
				"MASK" -> VrmMaterialData.AlphaMode.MASK
				"BLEND" -> VrmMaterialData.AlphaMode.BLEND
				else -> VrmMaterialData.AlphaMode.OPAQUE
			}

			val pbr = getObj(matObj, "pbrMetallicRoughness")
			if (pbr != null) {
				val color = getArr(pbr, "baseColorFactor")
				if (color != null && color.size() >= 4) {
					mat.r = color[0].asFloat
					mat.g = color[1].asFloat
					mat.b = color[2].asFloat
					mat.a = color[3].asFloat
				}
				val baseTex = getObj(pbr, "baseColorTexture")
				if (baseTex != null) {
					mat.baseColorTextureIndex = getInt(baseTex, "index", -1)
				}
			}

			val matExt = getObj(matObj, "extensions")
			if (matExt != null && (matExt.has("KHR_materials_unlit") || matExt.has("VRMC_materials_mtoon"))) {
				mat.unlit = true
			}

			if (vrm0Props != null && i < vrm0Props.size()) {
				val mprop = vrm0Props[i].asJsonObject
				val shader = getString(mprop, "shader", "") ?: ""
				if (shader.contains("MToon") || shader.contains("Unlit")) {
					mat.unlit = true
				}
				val texProps = getObj(mprop, "textureProperties")
				if (texProps != null && texProps.has("_MainTex") && mat.baseColorTextureIndex < 0) {
					mat.baseColorTextureIndex = texProps["_MainTex"].asInt
				}
				val vecProps = getObj(mprop, "vectorProperties")
				if (vecProps != null && vecProps.has("_Color")) {
					val col = vecProps.getAsJsonArray("_Color")
					if (col != null && col.size() >= 4) {
						mat.r = col[0].asFloat
						mat.g = col[1].asFloat
						mat.b = col[2].asFloat
						mat.a = col[3].asFloat
					}
				}
				val floatProps = getObj(mprop, "floatProperties")
				if (floatProps != null) {
					if (floatProps.has("_Cutoff")) {
						mat.alphaCutoff = floatProps["_Cutoff"].asFloat
					}
					if (floatProps.has("_CullMode") && floatProps["_CullMode"].asFloat == 0f) {
						mat.doubleSided = true
					}
					if (floatProps.has("_BlendMode")) {
						val blendMode = floatProps["_BlendMode"].asFloat.roundToInt()
						if (blendMode == 1) {
							mat.alphaMode = VrmMaterialData.AlphaMode.MASK
						} else if (blendMode >= 2) {
							mat.alphaMode = VrmMaterialData.AlphaMode.BLEND
						}
					}
				}
				val kwMap = getObj(mprop, "keywordMap")
				if (kwMap != null) {
					if (getBool(kwMap, "_ALPHABLEND_ON", false)) {
						mat.alphaMode = VrmMaterialData.AlphaMode.BLEND
					} else if (getBool(kwMap, "_ALPHATEST_ON", false)) {
						mat.alphaMode = VrmMaterialData.AlphaMode.MASK
					}
				}
			}

			model.materials.add(mat)
		}
	}

	private fun parseNodes(root: JsonObject, model: VrmModelData) {
		val nodesArr = getArr(root, "nodes") ?: return
		for (i in 0 until nodesArr.size()) {
			val nObj = nodesArr[i].asJsonObject
			val node = VrmNodeData(i, getString(nObj, "name", "node_$i"))
			node.meshIndex = getInt(nObj, "mesh", -1)
			node.skinIndex = getInt(nObj, "skin", -1)

			if (nObj.has("matrix")) {
				val m = nObj.getAsJsonArray("matrix")
				val mf = FloatArray(16)
				for (k in 0 until min(16, m.size())) {
					mf[k] = m[k].asFloat
				}
				val mat = Matrix4f().set(mf)
				mat.getTranslation(node.restTranslation)
				mat.getUnnormalizedRotation(node.restRotation)
				mat.getScale(node.restScale)
			} else {
				if (nObj.has("translation")) {
					val t = nObj.getAsJsonArray("translation")
					node.restTranslation.set(t[0].asFloat, t[1].asFloat, t[2].asFloat)
				}
				if (nObj.has("rotation")) {
					val r = nObj.getAsJsonArray("rotation")
					node.restRotation.set(r[0].asFloat, r[1].asFloat, r[2].asFloat, r[3].asFloat).normalize()
				}
				if (nObj.has("scale")) {
					val s = nObj.getAsJsonArray("scale")
					node.restScale.set(s[0].asFloat, s[1].asFloat, s[2].asFloat)
				}
			}
			node.computeRestLocalMatrix()

			getArr(nObj, "children")?.forEach { c -> node.children.add(c.asInt) }
			model.nodes.add(node)
		}

		for (node in model.nodes) {
			for (childIdx in node.children) {
				if (childIdx in 0 until model.nodes.size) {
					model.nodes[childIdx].parentIndex = node.index
				}
			}
		}

		val sceneRoots = HashSet<Int>()
		val scenes = getArr(root, "scenes")
		val defaultScene = getInt(root, "scene", 0)
		if (scenes != null && defaultScene in 0 until scenes.size()) {
			getArr(scenes[defaultScene].asJsonObject, "nodes")?.forEach { e -> sceneRoots.add(e.asInt) }
		}
		for (node in model.nodes) {
			if (node.parentIndex == -1 && (sceneRoots.isEmpty() || node.index in sceneRoots)) {
				model.rootNodeIndices.add(node.index)
			}
		}
		if (model.rootNodeIndices.isEmpty()) {
			for (node in model.nodes) {
				if (node.parentIndex == -1) {
					model.rootNodeIndices.add(node.index)
				}
			}
		}

		val visited = BooleanArray(model.nodes.size)
		for (rootIdx in model.rootNodeIndices) {
			dfsOrder(rootIdx, model, visited)
		}
		for (i in 0 until model.nodes.size) {
			if (!visited[i]) {
				dfsOrder(i, model, visited)
			}
		}
	}

	private fun dfsOrder(nodeIdx: Int, model: VrmModelData, visited: BooleanArray) {
		if (nodeIdx !in 0 until model.nodes.size || visited[nodeIdx]) return
		visited[nodeIdx] = true
		model.topologicalNodeOrder.add(nodeIdx)
		for (child in model.nodes[nodeIdx].children) {
			dfsOrder(child, model, visited)
		}
	}

	private fun parseMeshes(root: JsonObject, bin: ByteArray, model: VrmModelData) {
		val meshesArr = getArr(root, "meshes") ?: return
		for (m in 0 until meshesArr.size()) {
			val mObj = meshesArr[m].asJsonObject
			val mesh = VrmMeshData(getString(mObj, "name", "mesh_$m"))
			val primitives = getArr(mObj, "primitives")
			if (primitives != null) {
				for (pElem in primitives) {
					val pObj = pElem.asJsonObject
					val mode = getInt(pObj, "mode", 4)
					if (mode != 4) continue
					val attrs = getObj(pObj, "attributes")
					if (attrs == null || !attrs.has("POSITION")) continue

					val positions = readFloatAccessor(root, bin, attrs["POSITION"].asInt, 3)
					val vertexCount = positions.size / 3

					val normals = if (attrs.has("NORMAL")) {
						readFloatAccessor(root, bin, attrs["NORMAL"].asInt, 3)
					} else {
						defaultNormals(vertexCount)
					}
					val texCoords = if (attrs.has("TEXCOORD_0")) {
						readFloatAccessor(root, bin, attrs["TEXCOORD_0"].asInt, 2)
					} else {
						FloatArray(vertexCount * 2)
					}
					val joints = if (attrs.has("JOINTS_0")) {
						readIntAccessor(root, bin, attrs["JOINTS_0"].asInt, 4)
					} else {
						IntArray(vertexCount * 4)
					}
					val weights = if (attrs.has("WEIGHTS_0")) {
						readFloatAccessor(root, bin, attrs["WEIGHTS_0"].asInt, 4)
					} else {
						defaultWeights(vertexCount)
					}

					for (v in 0 until vertexCount) {
						val base = v * 4
						val sum = weights[base] + weights[base + 1] + weights[base + 2] + weights[base + 3]
						if (sum > 1e-6f) {
							val inv = 1f / sum
							weights[base] *= inv
							weights[base + 1] *= inv
							weights[base + 2] *= inv
							weights[base + 3] *= inv
						} else {
							weights[base] = 1f
						}
					}

					val indices = if (pObj.has("indices")) {
						readIntAccessor(root, bin, pObj["indices"].asInt, 1)
					} else {
						IntArray(vertexCount) { it }
					}

					val materialIndex = getInt(pObj, "material", -1)
					val prim = VrmMeshData.Primitive(
						positions, normals, texCoords, joints, weights, indices, materialIndex
					)

					val targets = getArr(pObj, "targets")
					if (targets != null) {
						for (tElem in targets) {
							val tObj = tElem.asJsonObject
							val posDeltas = if (tObj.has("POSITION")) {
								readFloatAccessor(root, bin, tObj["POSITION"].asInt, 3)
							} else {
								FloatArray(vertexCount * 3)
							}
							val normDeltas = if (tObj.has("NORMAL")) {
								readFloatAccessor(root, bin, tObj["NORMAL"].asInt, 3)
							} else {
								FloatArray(vertexCount * 3)
							}
							prim.morphTargets.add(VrmMeshData.MorphTarget(posDeltas, normDeltas))
						}
					}

					mesh.primitives.add(prim)
				}
			}
			model.meshes.add(mesh)
		}
	}

	private fun parseSkins(root: JsonObject, bin: ByteArray, model: VrmModelData) {
		val skinsArr = getArr(root, "skins") ?: return
		for (sElem in skinsArr) {
			val sObj = sElem.asJsonObject
			val jointsArr = getArr(sObj, "joints")
			if (jointsArr == null) {
				model.skins.add(VrmSkinData(IntArray(0), emptyArray(), -1))
				continue
			}
			val joints = IntArray(jointsArr.size()) { jointsArr[it].asInt }
			val ibms = if (sObj.has("inverseBindMatrices")) {
				val raw = readFloatAccessor(root, bin, sObj["inverseBindMatrices"].asInt, 16)
				Array(joints.size) { i ->
					val m = Matrix4f()
					if ((i + 1) * 16 <= raw.size) {
						m.set(raw, i * 16)
					}
					m
				}
			} else {
				Array(joints.size) { Matrix4f() }
			}
			val skeleton = getInt(sObj, "skeleton", -1)
			model.skins.add(VrmSkinData(joints, ibms, skeleton))
		}
	}

	private fun parseVrm0Humanoid(vrm0: JsonObject, model: VrmModelData) {
		val humanoid = getObj(vrm0, "humanoid") ?: return
		val bones = getArr(humanoid, "humanBones") ?: return
		for (bElem in bones) {
			val bObj = bElem.asJsonObject
			val boneName = getString(bObj, "bone", null)
			val nodeIdx = getInt(bObj, "node", -1)
			val bone = HumanoidBone.fromVrmName(boneName)
			if (bone != null && nodeIdx in 0 until model.nodes.size) {
				model.humanoidBones[bone] = nodeIdx
			}
		}
	}

	private fun parseVrm1Humanoid(vrm1: JsonObject, model: VrmModelData) {
		val humanoid = getObj(vrm1, "humanoid") ?: return
		val bones = getObj(humanoid, "humanBones") ?: return
		for ((key, value) in bones.entrySet()) {
			val bone = HumanoidBone.fromVrmName(key)
			if (bone != null && value.isJsonObject) {
				val nodeIdx = getInt(value.asJsonObject, "node", -1)
				if (nodeIdx in 0 until model.nodes.size) {
					model.humanoidBones[bone] = nodeIdx
				}
			}
		}
	}

	private fun parseVrm0Expressions(vrm0: JsonObject, model: VrmModelData) {
		val bsm = getObj(vrm0, "blendShapeMaster") ?: return
		val groups = getArr(bsm, "blendShapeGroups") ?: return
		for (gElem in groups) {
			val gObj = gElem.asJsonObject
			val preset = getString(gObj, "presetName", "unknown") ?: "unknown"
			val rawName = getString(gObj, "name", preset) ?: preset
			val canonical = normalizeVrm0ExpressionName(preset, rawName)
			val isBinary = getBool(gObj, "isBinary", false)
			val expr = VrmExpressionData(canonical, isBinary)

			val binds = getArr(gObj, "binds")
			if (binds != null) {
				for (bElem in binds) {
					val bObj = bElem.asJsonObject
					val mesh = getInt(bObj, "mesh", -1)
					val index = getInt(bObj, "index", -1)
					val weight = getFloat(bObj, "weight", 100f) / 100f
					if (mesh >= 0 && index >= 0) {
						expr.morphBinds.add(VrmExpressionData.MorphBind(mesh, index, weight))
					}
				}
			}
			model.expressions.putIfAbsent(canonical, expr)
		}
	}

	private fun normalizeVrm0ExpressionName(preset: String?, rawName: String): String {
		if (preset == null) return rawName.lowercase(Locale.ROOT)
		return when (preset.lowercase(Locale.ROOT)) {
			"joy" -> "happy"
			"sorrow" -> "sad"
			"fun" -> "relaxed"
			"blink_l" -> "blinkLeft"
			"blink_r" -> "blinkRight"
			"a" -> "aa"
			"i" -> "ih"
			"u" -> "ou"
			"e" -> "ee"
			"o" -> "oh"
			"unknown" -> rawName.lowercase(Locale.ROOT)
			else -> preset.lowercase(Locale.ROOT)
		}
	}

	private fun parseVrm1Expressions(vrm1: JsonObject, model: VrmModelData) {
		val exprRoot = getObj(vrm1, "expressions") ?: return
		parseVrm1ExprMap(getObj(exprRoot, "preset"), model)
		parseVrm1ExprMap(getObj(exprRoot, "custom"), model)
	}

	private fun parseVrm1ExprMap(mapObj: JsonObject?, model: VrmModelData) {
		if (mapObj == null) return
		for ((key, value) in mapObj.entrySet()) {
			if (!value.isJsonObject) continue
			val eObj = value.asJsonObject
			val isBinary = getBool(eObj, "isBinary", false)
			val expr = VrmExpressionData(key, isBinary)
			val binds = getArr(eObj, "morphTargetBinds")
			if (binds != null) {
				for (bElem in binds) {
					val bObj = bElem.asJsonObject
					val nodeIdx = getInt(bObj, "node", -1)
					val index = getInt(bObj, "index", -1)
					val weight = getFloat(bObj, "weight", 1f)
					if (nodeIdx in 0 until model.nodes.size && index >= 0) {
						val meshIdx = model.nodes[nodeIdx].meshIndex
						if (meshIdx >= 0) {
							expr.morphBinds.add(VrmExpressionData.MorphBind(meshIdx, index, weight))
						}
					}
				}
			}
			model.expressions[key] = expr
		}
	}

	private fun parseVrm0SpringBones(secAnim: JsonObject, model: VrmModelData) {
		val colGroups = getArr(secAnim, "colliderGroups")
		if (colGroups != null) {
			for (cgElem in colGroups) {
				val cgObj = cgElem.asJsonObject
				val nodeIdx = getInt(cgObj, "node", -1)
				val group = VrmSpringBoneData.ColliderGroup()
				val cols = getArr(cgObj, "colliders")
				if (cols != null && nodeIdx in 0 until model.nodes.size) {
					for (cElem in cols) {
						val cObj = cElem.asJsonObject
						val offset = readVec3Obj(getObj(cObj, "offset"), 0f, 0f, 0f)
						val radius = getFloat(cObj, "radius", 0.05f)
						val idx = model.springBoneData.colliders.size
						model.springBoneData.colliders.add(
							VrmSpringBoneData.Collider(nodeIdx, offset, Vector3f(offset), radius, false)
						)
						group.colliderIndices.add(idx)
					}
				}
				model.springBoneData.colliderGroups.add(group)
			}
		}

		val boneGroups = getArr(secAnim, "boneGroups")
		if (boneGroups != null) {
			for (g in 0 until boneGroups.size()) {
				val bgObj = boneGroups[g].asJsonObject
				val stiffness = if (bgObj.has("stiffiness")) {
					getFloat(bgObj, "stiffiness", 1f)
				} else {
					getFloat(bgObj, "stiffness", 1f)
				}
				val gravityPower = getFloat(bgObj, "gravityPower", 0f)
				val gravityDir = readVec3Obj(getObj(bgObj, "gravityDir"), 0f, -1f, 0f)
				if (gravityDir.lengthSquared() > 1e-6f) {
					gravityDir.normalize()
				} else {
					gravityDir.set(0f, -1f, 0f)
				}
				val dragForce = getFloat(bgObj, "dragForce", 0.4f)
				val hitRadius = getFloat(bgObj, "hitRadius", 0.02f)
				val center = getInt(bgObj, "center", -1)
				val comment = getString(bgObj, "comment", "group_$g")

				val cgIndices = ArrayList<Int>()
				getArr(bgObj, "colliderGroups")?.forEach { e -> cgIndices.add(e.asInt) }

				val roots = getArr(bgObj, "bones")
				if (roots != null) {
					for (rElem in roots) {
						val rootNode = rElem.asInt
						if (rootNode !in 0 until model.nodes.size) continue
						val chain = VrmSpringBoneData.SpringChain(comment, center)
						chain.colliderGroupIndices.addAll(cgIndices)
						collectVrm0SpringChain(model, rootNode, hitRadius, stiffness, gravityPower, gravityDir, dragForce, chain)
						if (chain.joints.isNotEmpty()) {
							model.springBoneData.chains.add(chain)
						}
					}
				}
			}
		}
	}

	private fun collectVrm0SpringChain(
		model: VrmModelData,
		nodeIdx: Int,
		hitRadius: Float,
		stiffness: Float,
		gravityPower: Float,
		gravityDir: Vector3f,
		dragForce: Float,
		chain: VrmSpringBoneData.SpringChain
	) {
		val node = model.nodes[nodeIdx]
		chain.joints.add(
			VrmSpringBoneData.Joint(nodeIdx, hitRadius, stiffness, gravityPower, Vector3f(gravityDir), dragForce)
		)
		if (node.children.isNotEmpty()) {
			collectVrm0SpringChain(model, node.children[0], hitRadius, stiffness, gravityPower, gravityDir, dragForce, chain)
		}
	}

	private fun parseVrm1SpringBones(spring1: JsonObject, model: VrmModelData) {
		val colliders = getArr(spring1, "colliders")
		if (colliders != null) {
			for (cElem in colliders) {
				val cObj = cElem.asJsonObject
				val nodeIdx = getInt(cObj, "node", -1)
				val shape = getObj(cObj, "shape")
				var offset = Vector3f()
				var tail = Vector3f()
				var radius = 0.05f
				var isCapsule = false
				if (shape != null) {
					if (shape.has("sphere")) {
						val s = getObj(shape, "sphere")
						offset = readVec3Arr(getArr(s, "offset"), 0f, 0f, 0f)
						radius = getFloat(s, "radius", 0.05f)
					} else if (shape.has("capsule")) {
						val cap = getObj(shape, "capsule")
						offset = readVec3Arr(getArr(cap, "offset"), 0f, 0f, 0f)
						tail = readVec3Arr(getArr(cap, "tail"), 0f, 0.1f, 0f)
						radius = getFloat(cap, "radius", 0.05f)
						isCapsule = true
					}
				}
				model.springBoneData.colliders.add(
					VrmSpringBoneData.Collider(nodeIdx, offset, tail, radius, isCapsule)
				)
			}
		}

		val colGroups = getArr(spring1, "colliderGroups")
		if (colGroups != null) {
			for (cgElem in colGroups) {
				val cgObj = cgElem.asJsonObject
				val group = VrmSpringBoneData.ColliderGroup()
				getArr(cgObj, "colliders")?.forEach { e -> group.colliderIndices.add(e.asInt) }
				model.springBoneData.colliderGroups.add(group)
			}
		}

		val springs = getArr(spring1, "springs")
		if (springs != null) {
			for (i in 0 until springs.size()) {
				val sObj = springs[i].asJsonObject
				val chain = VrmSpringBoneData.SpringChain(
					getString(sObj, "name", "spring_$i"),
					getInt(sObj, "center", -1)
				)
				getArr(sObj, "colliderGroups")?.forEach { e -> chain.colliderGroupIndices.add(e.asInt) }
				val joints = getArr(sObj, "joints")
				if (joints != null) {
					for (jElem in joints) {
						val jObj = jElem.asJsonObject
						val nodeIdx = getInt(jObj, "node", -1)
						if (nodeIdx !in 0 until model.nodes.size) continue
						val hitRadius = getFloat(jObj, "hitRadius", 0.02f)
						val stiffness = getFloat(jObj, "stiffness", 1f)
						val gravityPower = getFloat(jObj, "gravityPower", 0f)
						val gravityDir = readVec3Arr(getArr(jObj, "gravityDir"), 0f, -1f, 0f)
						if (gravityDir.lengthSquared() > 1e-6f) {
							gravityDir.normalize()
						} else {
							gravityDir.set(0f, -1f, 0f)
						}
						val dragForce = getFloat(jObj, "dragForce", 0.5f)
						chain.joints.add(
							VrmSpringBoneData.Joint(nodeIdx, hitRadius, stiffness, gravityPower, gravityDir, dragForce)
						)
					}
				}
				if (chain.joints.isNotEmpty()) {
					model.springBoneData.chains.add(chain)
				}
			}
		}
	}

	private fun computeModelHeight(model: VrmModelData) {
		if (model.nodes.isEmpty()) return
		val world = arrayOfNulls<Matrix4f>(model.nodes.size)
		for (nodeIdx in model.topologicalNodeOrder) {
			val node = model.nodes[nodeIdx]
			val parentMat = if (node.parentIndex >= 0) world[node.parentIndex] else null
			world[nodeIdx] = if (parentMat != null) {
				Matrix4f(parentMat).mul(node.restLocalMatrix)
			} else {
				Matrix4f(node.restLocalMatrix)
			}
		}

		val headIdx = model.getHumanoidNode(HumanoidBone.HEAD)
		val leftFootIdx = model.getHumanoidNode(HumanoidBone.LEFT_FOOT)
		val rightFootIdx = model.getHumanoidNode(HumanoidBone.RIGHT_FOOT)
		val headMat = if (headIdx >= 0) world[headIdx] else null
		if (headMat != null) {
			val headY = headMat.m31()
			val footY = when {
				leftFootIdx >= 0 && world[leftFootIdx] != null -> world[leftFootIdx]!!.m31()
				rightFootIdx >= 0 && world[rightFootIdx] != null -> world[rightFootIdx]!!.m31()
				else -> 0f
			}
			val span = abs(headY - footY)
			if (span > 0.3f && span < 5.0f) {
				model.modelHeightMeters = span + 0.18f
				return
			}
		}

		var minY = Float.POSITIVE_INFINITY
		var maxY = Float.NEGATIVE_INFINITY
		for (mesh in model.meshes) {
			for (prim in mesh.primitives) {
				var i = 1
				while (i < prim.positions.size) {
					minY = min(minY, prim.positions[i])
					maxY = max(maxY, prim.positions[i])
					i += 3
				}
			}
		}
		if (minY.isFinite() && maxY.isFinite() && maxY > minY) {
			model.modelHeightMeters = maxY - minY
		}
	}

	private fun readFloatAccessor(root: JsonObject, bin: ByteArray, accessorIndex: Int, expectedComponents: Int): FloatArray {
		val accessors = getArr(root, "accessors")
		if (accessors == null || accessorIndex !in 0 until accessors.size()) return FloatArray(0)
		val acc = accessors[accessorIndex].asJsonObject
		val count = getInt(acc, "count", 0)
		val componentType = getInt(acc, "componentType", COMPONENT_FLOAT)
		val normalized = getBool(acc, "normalized", false)
		val compCount = max(expectedComponents, componentCountForType(getString(acc, "type", "SCALAR") ?: "SCALAR"))
		val out = FloatArray(count * compCount)

		if (acc.has("bufferView")) {
			val bufferViews = getArr(root, "bufferViews")!!
			val bv = bufferViews[acc["bufferView"].asInt].asJsonObject
			val bvOffset = getInt(bv, "byteOffset", 0)
			val accOffset = getInt(acc, "byteOffset", 0)
			val compSize = componentByteSize(componentType)
			val stride = getInt(bv, "byteStride", compSize * compCount)
			val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)

			for (i in 0 until count) {
				val elemStart = bvOffset + accOffset + i * stride
				for (c in 0 until compCount) {
					val pos = elemStart + c * compSize
					if (pos + compSize <= bin.size) {
						out[i * compCount + c] = readAsFloat(buf, pos, componentType, normalized)
					}
				}
			}
		}

		if (acc.has("sparse")) {
			applySparseFloat(root, bin, getObj(acc, "sparse"), compCount, out)
		}
		return out
	}

	private fun applySparseFloat(root: JsonObject, bin: ByteArray, sparse: JsonObject?, compCount: Int, out: FloatArray) {
		if (sparse == null) return
		val sparseCount = getInt(sparse, "count", 0)
		val indicesObj = getObj(sparse, "indices")
		val valuesObj = getObj(sparse, "values")
		val bufferViews = getArr(root, "bufferViews")
		if (sparseCount <= 0 || indicesObj == null || valuesObj == null || bufferViews == null) return

		val idxBvIdx = getInt(indicesObj, "bufferView", -1)
		val idxBvOff = getInt(bufferViews[idxBvIdx].asJsonObject, "byteOffset", 0)
		val idxOff = getInt(indicesObj, "byteOffset", 0)
		val idxCompType = getInt(indicesObj, "componentType", COMPONENT_UNSIGNED_SHORT)
		val idxCompSize = componentByteSize(idxCompType)

		val valBvIdx = getInt(valuesObj, "bufferView", -1)
		val valBvOff = getInt(bufferViews[valBvIdx].asJsonObject, "byteOffset", 0)
		val valOff = getInt(valuesObj, "byteOffset", 0)

		val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
		for (i in 0 until sparseCount) {
			val idxPos = idxBvOff + idxOff + i * idxCompSize
			val targetVertex = readAsInt(buf, idxPos, idxCompType)
			if (targetVertex < 0 || (targetVertex + 1) * compCount > out.size) continue
			val valPos = valBvOff + valOff + i * compCount * 4
			for (c in 0 until compCount) {
				if (valPos + c * 4 + 4 <= bin.size) {
					out[targetVertex * compCount + c] = buf.getFloat(valPos + c * 4)
				}
			}
		}
	}

	private fun readIntAccessor(root: JsonObject, bin: ByteArray, accessorIndex: Int, expectedComponents: Int): IntArray {
		val accessors = getArr(root, "accessors")
		if (accessors == null || accessorIndex !in 0 until accessors.size()) return IntArray(0)
		val acc = accessors[accessorIndex].asJsonObject
		val count = getInt(acc, "count", 0)
		val componentType = getInt(acc, "componentType", COMPONENT_UNSIGNED_SHORT)
		val compCount = max(expectedComponents, componentCountForType(getString(acc, "type", "SCALAR") ?: "SCALAR"))
		val out = IntArray(count * compCount)

		if (acc.has("bufferView")) {
			val bufferViews = getArr(root, "bufferViews")!!
			val bv = bufferViews[acc["bufferView"].asInt].asJsonObject
			val bvOffset = getInt(bv, "byteOffset", 0)
			val accOffset = getInt(acc, "byteOffset", 0)
			val compSize = componentByteSize(componentType)
			val stride = getInt(bv, "byteStride", compSize * compCount)
			val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)

			for (i in 0 until count) {
				val elemStart = bvOffset + accOffset + i * stride
				for (c in 0 until compCount) {
					val pos = elemStart + c * compSize
					if (pos + compSize <= bin.size) {
						out[i * compCount + c] = readAsInt(buf, pos, componentType)
					}
				}
			}
		}
		return out
	}

	private fun readAsFloat(buf: ByteBuffer, pos: Int, componentType: Int, normalized: Boolean): Float =
		when (componentType) {
			COMPONENT_FLOAT -> buf.getFloat(pos)
			COMPONENT_UNSIGNED_BYTE -> {
				val v = java.lang.Byte.toUnsignedInt(buf.get(pos))
				if (normalized) v / 255.0f else v.toFloat()
			}
			COMPONENT_BYTE -> {
				val v = buf.get(pos).toInt()
				if (normalized) max(v / 127.0f, -1.0f) else v.toFloat()
			}
			COMPONENT_UNSIGNED_SHORT -> {
				val v = java.lang.Short.toUnsignedInt(buf.getShort(pos))
				if (normalized) v / 65535.0f else v.toFloat()
			}
			COMPONENT_SHORT -> {
				val v = buf.getShort(pos).toInt()
				if (normalized) max(v / 32767.0f, -1.0f) else v.toFloat()
			}
			COMPONENT_UNSIGNED_INT -> Integer.toUnsignedLong(buf.getInt(pos)).toFloat()
			else -> 0f
		}

	private fun readAsInt(buf: ByteBuffer, pos: Int, componentType: Int): Int =
		when (componentType) {
			COMPONENT_UNSIGNED_BYTE -> java.lang.Byte.toUnsignedInt(buf.get(pos))
			COMPONENT_BYTE -> buf.get(pos).toInt()
			COMPONENT_UNSIGNED_SHORT -> java.lang.Short.toUnsignedInt(buf.getShort(pos))
			COMPONENT_SHORT -> buf.getShort(pos).toInt()
			COMPONENT_UNSIGNED_INT -> buf.getInt(pos)
			COMPONENT_FLOAT -> buf.getFloat(pos).roundToInt()
			else -> 0
		}

	private fun componentByteSize(componentType: Int): Int = when (componentType) {
		COMPONENT_BYTE, COMPONENT_UNSIGNED_BYTE -> 1
		COMPONENT_SHORT, COMPONENT_UNSIGNED_SHORT -> 2
		else -> 4
	}

	private fun componentCountForType(type: String): Int = when (type) {
		"VEC2" -> 2
		"VEC3" -> 3
		"VEC4", "MAT2" -> 4
		"MAT3" -> 9
		"MAT4" -> 16
		else -> 1
	}

	private fun defaultNormals(vertexCount: Int): FloatArray {
		val normals = FloatArray(vertexCount * 3)
		for (i in 0 until vertexCount) {
			normals[i * 3 + 1] = 1f
		}
		return normals
	}

	private fun defaultWeights(vertexCount: Int): FloatArray {
		val weights = FloatArray(vertexCount * 4)
		for (i in 0 until vertexCount) {
			weights[i * 4] = 1f
		}
		return weights
	}

	private fun readVec3Obj(obj: JsonObject?, dx: Float, dy: Float, dz: Float): Vector3f =
		if (obj == null) Vector3f(dx, dy, dz)
		else Vector3f(getFloat(obj, "x", dx), getFloat(obj, "y", dy), getFloat(obj, "z", dz))

	private fun readVec3Arr(arr: JsonArray?, dx: Float, dy: Float, dz: Float): Vector3f =
		if (arr == null || arr.size() < 3) Vector3f(dx, dy, dz)
		else Vector3f(arr[0].asFloat, arr[1].asFloat, arr[2].asFloat)

	private fun getObj(parent: JsonObject?, key: String): JsonObject? =
		if (parent == null || !parent.has(key) || !parent[key].isJsonObject) null else parent.getAsJsonObject(key)

	private fun getArr(parent: JsonObject?, key: String): JsonArray? =
		if (parent == null || !parent.has(key) || !parent[key].isJsonArray) null else parent.getAsJsonArray(key)

	private fun getString(parent: JsonObject?, key: String, def: String?): String? =
		if (parent == null || !parent.has(key) || parent[key].isJsonNull) def else parent[key].asString

	private fun getInt(parent: JsonObject?, key: String, def: Int): Int =
		if (parent == null || !parent.has(key) || parent[key].isJsonNull) def else parent[key].asInt

	private fun getFloat(parent: JsonObject?, key: String, def: Float): Float =
		if (parent == null || !parent.has(key) || parent[key].isJsonNull) def else parent[key].asFloat

	private fun getBool(parent: JsonObject?, key: String, def: Boolean): Boolean =
		if (parent == null || !parent.has(key) || parent[key].isJsonNull) def else parent[key].asBoolean

	@JvmStatic
	fun sha256Hex(data: ByteArray): String {
		try {
			val digest = MessageDigest.getInstance("SHA-256")
			val hash = digest.digest(data)
			val sb = StringBuilder(hash.size * 2)
			for (b in hash) {
				sb.append(String.format("%02x", b))
			}
			return sb.toString()
		} catch (e: NoSuchAlgorithmException) {
			throw IllegalStateException(e)
		}
	}
}
