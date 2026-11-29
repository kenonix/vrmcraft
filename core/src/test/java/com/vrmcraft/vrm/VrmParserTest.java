package com.vrmcraft.vrm;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class VrmParserTest {

	@Test
	void parsesVrm0WithSparseMorphAndSpringBones() throws Exception {
		byte[] glb = buildSyntheticVrm0Glb();
		VrmModelData model = VrmParser.parse(glb);

		assertEquals(VrmVersion.VRM_0_X, model.version);
		assertEquals("TestVrm0", model.title);
		assertEquals("Tester", model.author);
		assertEquals(64, model.sha256.length());

		// Humanoid mapping
		assertEquals(0, model.getHumanoidNode(HumanoidBone.HIPS));
		assertEquals(1, model.getHumanoidNode(HumanoidBone.SPINE));
		assertEquals(2, model.getHumanoidNode(HumanoidBone.HEAD));
		assertEquals(3, model.getHumanoidNode(HumanoidBone.LEFT_UPPER_ARM));

		// Sparse morph target on primitive 0
		assertEquals(1, model.meshes.size());
		VrmMeshData.Primitive prim = model.meshes.get(0).primitives.get(0);
		assertEquals(3, prim.getVertexCount());
		assertEquals(1, prim.morphTargets.size());
		// Sparse delta applied to vertex 1 (+0.25 on Y)
		assertEquals(0.0f, prim.morphTargets.get(0).positionDeltas[0], 1e-5f);
		assertEquals(0.25f, prim.morphTargets.get(0).positionDeltas[4], 1e-5f);

		// VRM 0.x "joy" mapped to canonical "happy", weight 100 -> 1.0
		assertTrue(model.expressions.containsKey("happy"));
		VrmExpressionData happy = model.expressions.get("happy");
		assertEquals(1, happy.morphBinds.size());
		assertEquals(1.0f, happy.morphBinds.get(0).weight, 1e-5f);

		// SpringBone with VRM 0.x "stiffiness" typo
		assertEquals(1, model.springBoneData.colliders.size());
		assertEquals(1, model.springBoneData.chains.size());
		assertEquals(1.5f, model.springBoneData.chains.get(0).joints.get(0).stiffness, 1e-5f);
		assertEquals(1, model.images.size());
		assertArrayEquals(new byte[]{1, 2, 3, 4}, model.images.get(0).bytes);
	}

	@Test
	void parsesVrm1WithCapsuleSpringAndExpressions() throws Exception {
		byte[] glb = buildSyntheticVrm1Glb();
		VrmModelData model = VrmParser.parse(glb);

		assertEquals(VrmVersion.VRM_1_0, model.version);
		assertEquals("TestVrm1", model.title);
		assertEquals(0, model.getHumanoidNode(HumanoidBone.HIPS));
		assertEquals(2, model.getHumanoidNode(HumanoidBone.HEAD));
		assertTrue(model.expressions.containsKey("blink"));
		assertTrue(model.expressions.get("blink").isBinary);
		assertEquals(1, model.springBoneData.colliders.size());
		assertTrue(model.springBoneData.colliders.get(0).isCapsule);
		assertEquals(1, model.springBoneData.chains.size());
	}

	@Test
	void rejectsInvalidGlb() {
		assertThrows(IOException.class, () -> GlbParser.parse(new byte[]{1, 2, 3, 4}));
		byte[] badMagic = new byte[24];
		assertThrows(IOException.class, () -> GlbParser.parse(badMagic));
	}

	private static byte[] buildSyntheticVrm0Glb() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		// 0: 3 vertex positions (36 bytes)
		writeFloats(bin, 0f, 0f, 0f, 0.5f, 1.5f, 0f, -0.5f, 1.5f, 0f);
		// 36: 3 normals (36 bytes)
		writeFloats(bin, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f);
		// 72: 3 joints UNSIGNED_BYTE x 4 (12 bytes)
		for (int i = 0; i < 3; i++) {
			bin.write(new byte[]{0, 0, 0, 0});
		}
		// 84: 3 weights float x 4 (48 bytes)
		writeFloats(bin, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f);
		// 132: 3 indices UNSIGNED_SHORT (6 bytes) + 2 bytes padding = 8
		writeShorts(bin, 0, 1, 2);
		bin.write(0);
		bin.write(0);
		// 140: sparse index (UNSIGNED_SHORT: vertex 1) + 2 bytes pad
		writeShorts(bin, 1);
		bin.write(0);
		bin.write(0);
		// 144: sparse value (VEC3: 0, 0.25, 0) (12 bytes)
		writeFloats(bin, 0f, 0.25f, 0f);
		// 156: 4 inverseBindMatrices (4 * 64 = 256 bytes)
		for (int j = 0; j < 4; j++) {
			writeFloats(bin,
					1, 0, 0, 0,
					0, 1, 0, 0,
					0, 0, 1, 0,
					0, 0, 0, 1);
		}
		// 412: 4-byte image payload
		bin.write(new byte[]{1, 2, 3, 4});
		while (bin.size() % 4 != 0) bin.write(0);

		JsonObject root = new JsonObject();
		JsonObject asset = new JsonObject();
		asset.addProperty("version", "2.0");
		root.add("asset", asset);

		JsonArray buffers = new JsonArray();
		JsonObject buf0 = new JsonObject();
		buf0.addProperty("byteLength", bin.size());
		buffers.add(buf0);
		root.add("buffers", buffers);

		JsonArray bvs = new JsonArray();
		bvs.add(bv(0, 36));     // 0 pos
		bvs.add(bv(36, 36));    // 1 norm
		bvs.add(bv(72, 12));    // 2 joints
		bvs.add(bv(84, 48));    // 3 weights
		bvs.add(bv(132, 6));    // 4 indices
		bvs.add(bv(140, 2));    // 5 sparse idx
		bvs.add(bv(144, 12));   // 6 sparse val
		bvs.add(bv(156, 256));  // 7 ibms
		bvs.add(bv(412, 4));    // 8 image
		root.add("bufferViews", bvs);

		JsonArray accs = new JsonArray();
		accs.add(acc(0, 5126, 3, "VEC3"));
		accs.add(acc(1, 5126, 3, "VEC3"));
		accs.add(acc(2, 5121, 3, "VEC4"));
		accs.add(acc(3, 5126, 3, "VEC4"));
		accs.add(acc(4, 5123, 3, "SCALAR"));
		JsonObject sparseAcc = new JsonObject();
		sparseAcc.addProperty("componentType", 5126);
		sparseAcc.addProperty("count", 3);
		sparseAcc.addProperty("type", "VEC3");
		JsonObject sparse = new JsonObject();
		sparse.addProperty("count", 1);
		JsonObject sIdx = new JsonObject();
		sIdx.addProperty("bufferView", 5);
		sIdx.addProperty("componentType", 5123);
		JsonObject sVal = new JsonObject();
		sVal.addProperty("bufferView", 6);
		sparse.add("indices", sIdx);
		sparse.add("values", sVal);
		sparseAcc.add("sparse", sparse);
		accs.add(sparseAcc); // 5
		accs.add(acc(7, 5126, 4, "MAT4")); // 6
		root.add("accessors", accs);

		JsonArray images = new JsonArray();
		JsonObject img = new JsonObject();
		img.addProperty("bufferView", 8);
		img.addProperty("mimeType", "image/png");
		images.add(img);
		root.add("images", images);

		JsonArray nodes = new JsonArray();
		nodes.add(node("hips", new float[]{0, 0.9f, 0}, new int[]{1}));
		nodes.add(node("spine", new float[]{0, 0.2f, 0}, new int[]{2, 3}));
		nodes.add(node("head", new float[]{0, 0.4f, 0}, new int[0]));
		JsonObject arm = node("leftUpperArm", new float[]{-0.2f, 0.3f, 0}, new int[0]);
		arm.addProperty("mesh", 0);
		arm.addProperty("skin", 0);
		nodes.add(arm);
		root.add("nodes", nodes);

		JsonArray meshes = new JsonArray();
		JsonObject mesh = new JsonObject();
		JsonArray prims = new JsonArray();
		JsonObject prim = new JsonObject();
		JsonObject attrs = new JsonObject();
		attrs.addProperty("POSITION", 0);
		attrs.addProperty("NORMAL", 1);
		attrs.addProperty("JOINTS_0", 2);
		attrs.addProperty("WEIGHTS_0", 3);
		prim.add("attributes", attrs);
		prim.addProperty("indices", 4);
		JsonArray targets = new JsonArray();
		JsonObject t0 = new JsonObject();
		t0.addProperty("POSITION", 5);
		targets.add(t0);
		prim.add("targets", targets);
		prims.add(prim);
		mesh.add("primitives", prims);
		meshes.add(mesh);
		root.add("meshes", meshes);

		JsonArray skins = new JsonArray();
		JsonObject skin = new JsonObject();
		JsonArray joints = new JsonArray();
		joints.add(0); joints.add(1); joints.add(2); joints.add(3);
		skin.add("joints", joints);
		skin.addProperty("inverseBindMatrices", 6);
		skins.add(skin);
		root.add("skins", skins);

		JsonObject vrm0 = new JsonObject();
		JsonObject meta = new JsonObject();
		meta.addProperty("title", "TestVrm0");
		meta.addProperty("author", "Tester");
		vrm0.add("meta", meta);

		JsonObject humanoid = new JsonObject();
		JsonArray hb = new JsonArray();
		hb.add(hBone("hips", 0));
		hb.add(hBone("spine", 1));
		hb.add(hBone("head", 2));
		hb.add(hBone("leftUpperArm", 3));
		humanoid.add("humanBones", hb);
		vrm0.add("humanoid", humanoid);

		JsonObject bsm = new JsonObject();
		JsonArray bsg = new JsonArray();
		JsonObject g = new JsonObject();
		g.addProperty("presetName", "joy");
		g.addProperty("name", "Joy");
		JsonArray binds = new JsonArray();
		JsonObject b = new JsonObject();
		b.addProperty("mesh", 0);
		b.addProperty("index", 0);
		b.addProperty("weight", 100.0f);
		binds.add(b);
		g.add("binds", binds);
		bsg.add(g);
		bsm.add("blendShapeGroups", bsg);
		vrm0.add("blendShapeMaster", bsm);

		JsonObject sec = new JsonObject();
		JsonArray colGroups = new JsonArray();
		JsonObject cg = new JsonObject();
		cg.addProperty("node", 2);
		JsonArray cols = new JsonArray();
		JsonObject c = new JsonObject();
		c.addProperty("radius", 0.1f);
		cols.add(c);
		cg.add("colliders", cols);
		colGroups.add(cg);
		sec.add("colliderGroups", colGroups);

		JsonArray boneGroups = new JsonArray();
		JsonObject bg = new JsonObject();
		bg.addProperty("stiffiness", 1.5f);
		bg.addProperty("gravityPower", 0.5f);
		JsonArray roots = new JsonArray();
		roots.add(2);
		bg.add("bones", roots);
		JsonArray bgCgs = new JsonArray();
		bgCgs.add(0);
		bg.add("colliderGroups", bgCgs);
		boneGroups.add(bg);
		sec.add("boneGroups", boneGroups);
		vrm0.add("secondaryAnimation", sec);

		JsonObject ext = new JsonObject();
		ext.add("VRM", vrm0);
		root.add("extensions", ext);

		return assembleGlb(root.toString(), bin.toByteArray());
	}

	private static byte[] buildSyntheticVrm1Glb() throws IOException {
		JsonObject root = new JsonObject();
		JsonObject asset = new JsonObject();
		asset.addProperty("version", "2.0");
		root.add("asset", asset);

		JsonArray nodes = new JsonArray();
		nodes.add(node("hips", new float[]{0, 0.9f, 0}, new int[]{1}));
		nodes.add(node("spine", new float[]{0, 0.2f, 0}, new int[]{2}));
		JsonObject head = node("head", new float[]{0, 0.4f, 0}, new int[0]);
		head.addProperty("mesh", 0);
		nodes.add(head);
		root.add("nodes", nodes);

		JsonObject vrm1 = new JsonObject();
		JsonObject meta = new JsonObject();
		meta.addProperty("name", "TestVrm1");
		vrm1.add("meta", meta);
		JsonObject humanoid = new JsonObject();
		JsonObject hb = new JsonObject();
		JsonObject h0 = new JsonObject(); h0.addProperty("node", 0); hb.add("hips", h0);
		JsonObject h1 = new JsonObject(); h1.addProperty("node", 1); hb.add("spine", h1);
		JsonObject h2 = new JsonObject(); h2.addProperty("node", 2); hb.add("head", h2);
		humanoid.add("humanBones", hb);
		vrm1.add("humanoid", humanoid);

		JsonObject exprs = new JsonObject();
		JsonObject preset = new JsonObject();
		JsonObject blink = new JsonObject();
		blink.addProperty("isBinary", true);
		preset.add("blink", blink);
		exprs.add("preset", preset);
		vrm1.add("expressions", exprs);

		JsonObject sb = new JsonObject();
		JsonArray cols = new JsonArray();
		JsonObject col = new JsonObject();
		col.addProperty("node", 1);
		JsonObject shape = new JsonObject();
		JsonObject cap = new JsonObject();
		cap.addProperty("radius", 0.08f);
		shape.add("capsule", cap);
		col.add("shape", shape);
		cols.add(col);
		sb.add("colliders", cols);

		JsonArray springs = new JsonArray();
		JsonObject s0 = new JsonObject();
		s0.addProperty("name", "hair");
		JsonArray jts = new JsonArray();
		JsonObject jt = new JsonObject();
		jt.addProperty("node", 2);
		jt.addProperty("stiffness", 1.2f);
		jts.add(jt);
		s0.add("joints", jts);
		springs.add(s0);
		sb.add("springs", springs);

		JsonObject ext = new JsonObject();
		ext.add("VRMC_vrm", vrm1);
		ext.add("VRMC_springBone", sb);
		root.add("extensions", ext);

		return assembleGlb(root.toString(), new byte[0]);
	}

	private static byte[] assembleGlb(String jsonStr, byte[] binBytes) throws IOException {
		byte[] jsonBytes = jsonStr.getBytes(StandardCharsets.UTF_8);
		int jsonPad = (4 - (jsonBytes.length % 4)) % 4;
		int binPad = (4 - (binBytes.length % 4)) % 4;
		int totalLen = 12 + 8 + jsonBytes.length + jsonPad + (binBytes.length > 0 ? 8 + binBytes.length + binPad : 0);

		ByteBuffer buf = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
		buf.putInt(GlbParser.GLB_MAGIC);
		buf.putInt(2);
		buf.putInt(totalLen);

		buf.putInt(jsonBytes.length + jsonPad);
		buf.putInt(GlbParser.CHUNK_JSON);
		buf.put(jsonBytes);
		for (int i = 0; i < jsonPad; i++) buf.put((byte) ' ');

		if (binBytes.length > 0) {
			buf.putInt(binBytes.length + binPad);
			buf.putInt(GlbParser.CHUNK_BIN);
			buf.put(binBytes);
			for (int i = 0; i < binPad; i++) buf.put((byte) 0);
		}
		return buf.array();
	}

	private static JsonObject bv(int offset, int len) {
		JsonObject o = new JsonObject();
		o.addProperty("buffer", 0);
		o.addProperty("byteOffset", offset);
		o.addProperty("byteLength", len);
		return o;
	}

	private static JsonObject acc(int bv, int compType, int count, String type) {
		JsonObject o = new JsonObject();
		o.addProperty("bufferView", bv);
		o.addProperty("componentType", compType);
		o.addProperty("count", count);
		o.addProperty("type", type);
		return o;
	}

	private static JsonObject node(String name, float[] tr, int[] children) {
		JsonObject o = new JsonObject();
		o.addProperty("name", name);
		JsonArray t = new JsonArray();
		t.add(tr[0]); t.add(tr[1]); t.add(tr[2]);
		o.add("translation", t);
		if (children.length > 0) {
			JsonArray c = new JsonArray();
			for (int ch : children) c.add(ch);
			o.add("children", c);
		}
		return o;
	}

	private static JsonObject hBone(String bone, int node) {
		JsonObject o = new JsonObject();
		o.addProperty("bone", bone);
		o.addProperty("node", node);
		return o;
	}

	private static void writeFloats(ByteArrayOutputStream out, float... vals) {
		ByteBuffer b = ByteBuffer.allocate(vals.length * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (float v : vals) b.putFloat(v);
		out.writeBytes(b.array());
	}

	private static void writeShorts(ByteArrayOutputStream out, int... vals) {
		ByteBuffer b = ByteBuffer.allocate(vals.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (int v : vals) b.putShort((short) v);
		out.writeBytes(b.array());
	}
}
