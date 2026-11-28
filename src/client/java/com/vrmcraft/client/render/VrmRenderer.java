package com.vrmcraft.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.vrmcraft.animation.CpuSkinner;
import com.vrmcraft.animation.VrmPoseSolver;
import com.vrmcraft.animation.VrmPoseState;
import com.vrmcraft.animation.VrmSkeletonInstance;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.network.VrmSyncState;
import com.vrmcraft.vrm.HumanoidBone;
import com.vrmcraft.vrm.VrmMaterialData;
import com.vrmcraft.vrm.VrmMeshData;
import com.vrmcraft.vrm.VrmModelData;
import com.vrmcraft.vrm.VrmNodeData;
import com.vrmcraft.vrm.VrmSkinData;
import com.vrmcraft.vrm.VrmVersion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ElytraModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders posed & CPU-skinned VRM avatars into Minecraft's {@link PoseStack} and {@link MultiBufferSource}.
 */
public final class VrmRenderer {
	private static final Map<VrmSkeletonInstance, Long> LAST_FRAME_NANOS = new ConcurrentHashMap<>();
	private static final ResourceLocation DEFAULT_ELYTRA_TEXTURE = ResourceLocation.withDefaultNamespace("textures/entity/equipment/wings/elytra.png");
	private static ElytraModel previewElytraModel;
	private static final HumanoidRenderState PREVIEW_ELYTRA_STATE = new HumanoidRenderState();

	private VrmRenderer() {
	}

	public static boolean isVrmActiveFor(PlayerRenderState state) {
		if (!(state instanceof VrmRenderStateExt ext)) {
			return false;
		}
		UUID uuid = ext.vrmcraft$getPlayerUuid();
		return VrmPlayerManager.getRenderEntry(uuid) != null;
	}

	public static boolean renderPlayerVrm(
			PlayerRenderState state,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		if (!(state instanceof VrmRenderStateExt ext)) {
			return false;
		}
		UUID uuid = ext.vrmcraft$getPlayerUuid();
		VrmPlayerManager.PlayerVrmEntry entry = VrmPlayerManager.getRenderEntry(uuid);
		if (entry == null) {
			return false;
		}

		if (state.isInvisible && state.isInvisibleToPlayer) {
			return true; // Skip rendering completely while invisible to viewer
		}

		VrmSkeletonInstance skeleton = entry.skeleton;
		VrmSyncState sync = entry.syncState;
		VrmModelData model = skeleton.model;

		VrmPoseState pose = buildPoseState(state, ext, skeleton);
		VrmPoseSolver.solve(skeleton, pose, sync.springBoneEnabled());
		CpuSkinner.skinAll(skeleton);

		float autoScale = computeAutoScale(model) * sync.scale();
		int overlay = LivingEntityRenderer.getOverlayCoords(state, 0.0f);
		float alphaMult = state.isInvisible ? 0.15f : 1.0f;

		poseStack.pushPose();
		// Undo PlayerRenderer.getRenderOffset (-2/16) when crouching so bent-leg VRM feet stay on the ground
		float crouchRenderOffsetFix = state.isCrouching ? (2.0f / 16.0f) : 0.0f;
		poseStack.translate(sync.offsetX(), sync.offsetY() + crouchRenderOffsetFix, sync.offsetZ());
		poseStack.scale(autoScale, autoScale, autoScale);
		if (model.version == VrmVersion.VRM_1_0) {
			poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
		}

		renderModelMeshes(skeleton, poseStack, bufferSource, packedLight, overlay, alphaMult, false);

		// Render held items attached to VRM hands
		if (!state.isSpectator) {
			renderHeldItem(skeleton, HumanoidBone.RIGHT_HAND, state.rightHandItem, autoScale, poseStack, bufferSource, packedLight);
			renderHeldItem(skeleton, HumanoidBone.LEFT_HAND, state.leftHandItem, autoScale, poseStack, bufferSource, packedLight);
		}

		poseStack.popPose();
		return true;
	}

	public static void renderPreview(
			VrmSkeletonInstance skeleton,
			float scale,
			float yawDeg,
			float pitchDeg,
			PoseStack poseStack,
			MultiBufferSource bufferSource
	) {
		VrmPoseState previewPose = new VrmPoseState();
		long now = System.nanoTime();
		Long prev = LAST_FRAME_NANOS.put(skeleton, now);
		float dt = prev != null ? Math.min(0.05f, Math.max(0.001f, (now - prev) / 1_000_000_000.0f)) : 1f / 60f;
		previewPose.deltaSeconds = dt;
		previewPose.ageInTicks = (now / 50_000_000.0f) % 100000f;
		previewPose.headYawRad = 0.0f;
		previewPose.headPitchRad = 0.0f;

		VrmPoseSolver.solve(skeleton, previewPose, VrmClientConfig.get().springBoneEnabled);
		CpuSkinner.skinAll(skeleton);

		float autoScale = computeAutoScale(skeleton.model) * scale;
		poseStack.pushPose();
		poseStack.mulPose(Axis.XP.rotationDegrees(pitchDeg));
		poseStack.mulPose(Axis.YP.rotationDegrees(yawDeg));

		poseStack.pushPose();
		poseStack.scale(autoScale, autoScale, autoScale);
		if (skeleton.model.version == VrmVersion.VRM_1_0) {
			poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
		}
		renderModelMeshes(skeleton, poseStack, bufferSource, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0f, true);
		poseStack.popPose();

		VrmClientConfig cfg = VrmClientConfig.get();
		if (cfg.previewElytra) {
			renderPreviewElytra(cfg, poseStack, bufferSource);
		}
		poseStack.popPose();
	}

	private static void renderPreviewElytra(VrmClientConfig cfg, PoseStack poseStack, MultiBufferSource bufferSource) {
		Minecraft mc = Minecraft.getInstance();
		if (previewElytraModel == null) {
			previewElytraModel = new ElytraModel(mc.getEntityModels().bakeLayer(ModelLayers.ELYTRA));
		}
		ResourceLocation tex = DEFAULT_ELYTRA_TEXTURE;
		if (mc.player != null) {
			PlayerSkin skin = mc.player.getSkin();
			if (skin.elytraTexture() != null) {
				tex = skin.elytraTexture();
			} else if (skin.capeTexture() != null) {
				tex = skin.capeTexture();
			}
		}

		PREVIEW_ELYTRA_STATE.isCrouching = false;
		PREVIEW_ELYTRA_STATE.elytraRotX = (float) (Math.PI / 12.0);
		PREVIEW_ELYTRA_STATE.elytraRotY = 0.0f;
		PREVIEW_ELYTRA_STATE.elytraRotZ = (float) (-Math.PI / 12.0);
		previewElytraModel.setupAnim(PREVIEW_ELYTRA_STATE);

		poseStack.pushPose();
		poseStack.scale(-1.0f, -1.0f, 1.0f);
		poseStack.scale(0.9375f, 0.9375f, 0.9375f);
		poseStack.translate(0.0f, -1.501f, 0.0f);
		poseStack.translate(0.0f, -cfg.elytraOffsetY, cfg.elytraOffsetZ);
		poseStack.scale(cfg.elytraScale, cfg.elytraScale, cfg.elytraScale);
		poseStack.translate(0.0f, 0.0f, 0.125f);
		previewElytraModel.renderToBuffer(
				poseStack,
				bufferSource.getBuffer(RenderType.armorCutoutNoCull(tex)),
				LightTexture.FULL_BRIGHT,
				OverlayTexture.NO_OVERLAY
		);
		poseStack.popPose();
	}

	public static boolean renderFirstPersonArm(
			boolean isRight,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || !VrmClientConfig.get().firstPersonArmEnabled) {
			return false;
		}
		VrmPlayerManager.PlayerVrmEntry entry = VrmPlayerManager.getRenderEntry(mc.player.getUUID());
		if (entry == null) {
			return false;
		}

		VrmSkeletonInstance skeleton = entry.skeleton;
		VrmModelData model = skeleton.model;
		int upperArmNode = model.getHumanoidNode(isRight ? HumanoidBone.RIGHT_UPPER_ARM : HumanoidBone.LEFT_UPPER_ARM);
		int lowerArmNode = model.getHumanoidNode(isRight ? HumanoidBone.RIGHT_LOWER_ARM : HumanoidBone.LEFT_LOWER_ARM);
		int handNode = model.getHumanoidNode(isRight ? HumanoidBone.RIGHT_HAND : HumanoidBone.LEFT_HAND);
		if (upperArmNode < 0) {
			return false;
		}

		// Collect arm bone subtree nodes
		Set<Integer> armNodes = new HashSet<>();
		collectSubtree(model, upperArmNode, armNodes);
		if (lowerArmNode >= 0) {
			collectSubtree(model, lowerArmNode, armNodes);
		}
		if (handNode >= 0) {
			collectSubtree(model, handNode, armNodes);
		}

		// Pose arm in rest T-pose with relaxed fingers for clean first-person hand rendering
		skeleton.resetToRestPose();
		VrmPoseSolver.applyFingerCurl(skeleton, model.version == VrmVersion.VRM_1_0, new Vector3f(0f, 1f, 0f), new Vector3f(0f, 0f, 1f));
		// Subtle relaxed wrist tilt so fingers don't look stiffly straight
		float wristRelax = (model.version == VrmVersion.VRM_1_0) ? (isRight ? -0.08f : 0.08f) : (isRight ? 0.08f : -0.08f);
		VrmPoseSolver.applyWorldDelta(skeleton,
				isRight ? HumanoidBone.RIGHT_HAND : HumanoidBone.LEFT_HAND,
				new Quaternionf().rotateAxis(wristRelax, new Vector3f(0f, 0f, 1f)));
		skeleton.updateWorldMatrices();
		skeleton.updateSkinMatrices();
		skeleton.expressionWeights.clear();
		CpuSkinner.skinAll(skeleton);

		Vector3f anchor = new Vector3f();
		skeleton.restWorldMatrices[upperArmNode].getTranslation(anchor);

		VrmClientConfig cfg = VrmClientConfig.get();
		float autoScale = computeAutoScale(model) * entry.syncState.scale();
		if (handNode >= 0) {
			Vector3f handPos = new Vector3f();
			skeleton.restWorldMatrices[handNode].getTranslation(handPos);
			float armMeters = handPos.distance(anchor);
			if (armMeters > 0.15f) {
				autoScale = (0.54f / armMeters) * 1.22f;
			}
		}
		autoScale *= cfg.fpArmScale;

		float sideSign = isRight ? 1.0f : -1.0f;
		poseStack.pushPose();
		// Apply user position offset in first-person view frame before vanilla ModelPart arm transform
		poseStack.translate((isRight ? -4.5f : 4.5f) / 16.0f, 1.0f / 16.0f, 0.0f);
		poseStack.translate(sideSign * cfg.fpArmOffsetX, cfg.fpArmOffsetY, cfg.fpArmOffsetZ);
		poseStack.mulPose(Axis.ZP.rotation(isRight ? 0.08f : -0.08f));
		poseStack.mulPose(Axis.XP.rotationDegrees(cfg.fpArmRotX));
		poseStack.mulPose(Axis.YP.rotationDegrees(sideSign * cfg.fpArmRotY));
		poseStack.mulPose(Axis.ZP.rotationDegrees(sideSign * cfg.fpArmRotZ));
		poseStack.scale(-autoScale, -autoScale, autoScale);
		// Map VRM T-pose arm axis (+X/-X) down along upright -Y (which scale(-1,-1,1) maps to vanilla +Y)
		boolean isVrm1 = (model.version == VrmVersion.VRM_1_0);
		float zRot = (isRight ^ isVrm1) ? -90.0f : 90.0f;
		poseStack.mulPose(Axis.ZP.rotationDegrees(zRot));
		// Subtle natural forearm roll so the outer hand silhouette shows cleanly like vanilla's arm
		float rollDeg = (isRight ^ isVrm1) ? -18.0f : 18.0f;
		poseStack.mulPose(Axis.XP.rotationDegrees(rollDeg));
		if (isVrm1) {
			poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
		}
		poseStack.translate(-anchor.x, -anchor.y, -anchor.z);

		int chestNode = model.getHumanoidNode(HumanoidBone.CHEST);
		int upperChestNode = model.getHumanoidNode(HumanoidBone.UPPER_CHEST);
		int spineNode = model.getHumanoidNode(HumanoidBone.SPINE);
		Set<Integer> torsoNodes = new HashSet<>();
		if (chestNode >= 0) torsoNodes.add(chestNode);
		if (upperChestNode >= 0) torsoNodes.add(upperChestNode);
		if (spineNode >= 0) torsoNodes.add(spineNode);

		renderArmSubset(skeleton, armNodes, torsoNodes, poseStack, bufferSource, packedLight);
		poseStack.popPose();
		return true;
	}

	/**
	 * Renders the exact first-person right-arm view using Minecraft's {@code ItemInHandRenderer.renderPlayerArm}
	 * camera transform so players can tune arm size, position, and rotation live in the settings GUI.
	 */
	public static void renderFirstPersonPreview(PoseStack poseStack, MultiBufferSource bufferSource) {
		poseStack.pushPose();
		poseStack.translate(0.64f, -0.6f, -0.72f);
		poseStack.mulPose(Axis.YP.rotationDegrees(45.0f));
		poseStack.translate(-1.0f, 3.6f, 3.5f);
		poseStack.mulPose(Axis.ZP.rotationDegrees(120.0f));
		poseStack.mulPose(Axis.XP.rotationDegrees(200.0f));
		poseStack.mulPose(Axis.YP.rotationDegrees(-135.0f));
		poseStack.translate(5.6f, 0.0f, 0.0f);
		renderFirstPersonArm(true, poseStack, bufferSource, LightTexture.FULL_BRIGHT);
		poseStack.popPose();
	}

	private static void collectSubtree(VrmModelData model, int nodeIdx, Set<Integer> out) {
		if (nodeIdx < 0 || nodeIdx >= model.nodes.size() || !out.add(nodeIdx)) {
			return;
		}
		for (int child : model.nodes.get(nodeIdx).children) {
			collectSubtree(model, child, out);
		}
	}

	private static void renderArmSubset(
			VrmSkeletonInstance skeleton,
			Set<Integer> armNodes,
			Set<Integer> torsoNodes,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		VrmModelData model = skeleton.model;
		PoseStack.Pose pose = poseStack.last();
		Matrix4f poseMat = pose.pose();
		Matrix3f normMat = pose.normal();

		for (int nodeIdx = 0; nodeIdx < model.nodes.size(); nodeIdx++) {
			VrmNodeData node = model.nodes.get(nodeIdx);
			if (node.meshIndex < 0 || node.meshIndex >= model.meshes.size()) {
				continue;
			}
			VrmMeshData mesh = model.meshes.get(node.meshIndex);
			VrmSkinData skin = (node.skinIndex >= 0 && node.skinIndex < model.skins.size())
					? model.skins.get(node.skinIndex)
					: null;
			boolean nodeInArm = armNodes.contains(nodeIdx);

			for (int p = 0; p < mesh.primitives.size(); p++) {
				VrmMeshData.Primitive prim = mesh.primitives.get(p);
				VrmSkeletonInstance.SkinnedPrimitiveBuffer buf = skeleton.skinnedBuffers.get(node.meshIndex).get(p);
				VrmMaterialData mat = prim.materialIndex >= 0 && prim.materialIndex < model.materials.size()
						? model.materials.get(prim.materialIndex)
						: new VrmMaterialData("default");
				ResourceLocation tex = VrmTextureManager.getTextureForMaterial(model, mat.baseColorTextureIndex);
				RenderType rt = (mat.alphaMode == VrmMaterialData.AlphaMode.BLEND)
						? RenderType.entityTranslucent(tex)
						: RenderType.entityCutoutNoCull(tex);
				VertexConsumer vc = bufferSource.getBuffer(rt);

				int r = clampByte(mat.r * 255f);
				int g = clampByte(mat.g * 255f);
				int b = clampByte(mat.b * 255f);
				int a = clampByte(mat.a * 255f);
				int light = mat.unlit ? blendUnlitLight(packedLight) : packedLight;

				int[] indices = prim.indices;
				for (int i = 0; i + 2 < indices.length; i += 3) {
					int i0 = indices[i];
					int i1 = indices[i + 1];
					int i2 = indices[i + 2];
					if (!nodeInArm && !(isArmVertex(skin, prim, i0, armNodes, torsoNodes)
							&& isArmVertex(skin, prim, i1, armNodes, torsoNodes)
							&& isArmVertex(skin, prim, i2, armNodes, torsoNodes))) {
						continue;
					}
					emitVertex(vc, poseMat, normMat, buf, prim, null, true, false, i0, r, g, b, a, OverlayTexture.NO_OVERLAY, light);
					emitVertex(vc, poseMat, normMat, buf, prim, null, true, false, i1, r, g, b, a, OverlayTexture.NO_OVERLAY, light);
					emitVertex(vc, poseMat, normMat, buf, prim, null, true, false, i2, r, g, b, a, OverlayTexture.NO_OVERLAY, light);
					emitVertex(vc, poseMat, normMat, buf, prim, null, true, false, i2, r, g, b, a, OverlayTexture.NO_OVERLAY, light);
				}
			}
		}
	}

	private static boolean isArmVertex(
			VrmSkinData skin,
			VrmMeshData.Primitive prim,
			int vIdx,
			Set<Integer> armNodes,
			Set<Integer> torsoNodes
	) {
		if (skin == null) {
			return false;
		}
		int jBase = vIdx * 4;
		float armWeight = 0f;
		float torsoWeight = 0f;
		for (int k = 0; k < 4; k++) {
			int j = prim.joints[jBase + k];
			if (j >= 0 && j < skin.joints.length) {
				int node = skin.joints[j];
				float w = prim.weights[jBase + k];
				if (armNodes.contains(node)) {
					armWeight += w;
				} else if (torsoNodes.contains(node)) {
					torsoWeight += w;
				}
			}
		}
		return armWeight > 0.28f && torsoWeight < 0.45f;
	}

	private static void renderModelMeshes(
			VrmSkeletonInstance skeleton,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight,
			int overlay,
			float alphaMult,
			boolean isGuiPreview
	) {
		VrmModelData model = skeleton.model;
		PoseStack.Pose pose = poseStack.last();
		Matrix4f poseMat = pose.pose();
		Matrix3f normMat = pose.normal();

		// Pass 0: OPAQUE & MASK; Pass 1: BLEND
		for (int pass = 0; pass < 2; pass++) {
			boolean translucentPass = (pass == 1);
			for (int nodeIdx = 0; nodeIdx < model.nodes.size(); nodeIdx++) {
				VrmNodeData node = model.nodes.get(nodeIdx);
				if (node.meshIndex < 0 || node.meshIndex >= model.meshes.size()) {
					continue;
				}
				VrmMeshData mesh = model.meshes.get(node.meshIndex);
				for (int p = 0; p < mesh.primitives.size(); p++) {
					VrmMeshData.Primitive prim = mesh.primitives.get(p);
					VrmMaterialData mat = (prim.materialIndex >= 0 && prim.materialIndex < model.materials.size())
							? model.materials.get(prim.materialIndex)
							: new VrmMaterialData("default");
					boolean isBlend = mat.alphaMode == VrmMaterialData.AlphaMode.BLEND || alphaMult < 0.99f;
					if (isBlend != translucentPass) {
						continue;
					}

					ResourceLocation tex = VrmTextureManager.getTextureForMaterial(model, mat.baseColorTextureIndex);
					RenderType renderType = isBlend
							? RenderType.entityTranslucent(tex)
							: (mat.doubleSided ? RenderType.entityCutoutNoCull(tex) : RenderType.entityCutout(tex));

					VertexConsumer vc = bufferSource.getBuffer(renderType);
					VrmSkeletonInstance.SkinnedPrimitiveBuffer buf = skeleton.skinnedBuffers.get(node.meshIndex).get(p);
					boolean[] headMask = skeleton.headVertexMasks.get(node.meshIndex).get(p);

					int r = clampByte(mat.r * 255f);
					int g = clampByte(mat.g * 255f);
					int b = clampByte(mat.b * 255f);
					int a = clampByte(mat.a * alphaMult * 255f);
					int light = mat.unlit ? blendUnlitLight(packedLight) : packedLight;

					int[] indices = prim.indices;
					for (int i = 0; i + 2 < indices.length; i += 3) {
						int i0 = indices[i];
						int i1 = indices[i + 1];
						int i2 = indices[i + 2];
						emitVertex(vc, poseMat, normMat, buf, prim, headMask, mat.unlit, isGuiPreview, i0, r, g, b, a, overlay, light);
						emitVertex(vc, poseMat, normMat, buf, prim, headMask, mat.unlit, isGuiPreview, i1, r, g, b, a, overlay, light);
						emitVertex(vc, poseMat, normMat, buf, prim, headMask, mat.unlit, isGuiPreview, i2, r, g, b, a, overlay, light);
						emitVertex(vc, poseMat, normMat, buf, prim, headMask, mat.unlit, isGuiPreview, i2, r, g, b, a, overlay, light);
					}
				}
			}
		}
	}

	private static void emitVertex(
			VertexConsumer vc,
			Matrix4f poseMat,
			Matrix3f normMat,
			VrmSkeletonInstance.SkinnedPrimitiveBuffer buf,
			VrmMeshData.Primitive prim,
			boolean[] headMask,
			boolean softenToon,
			boolean isGuiPreview,
			int vIdx,
			int r,
			int g,
			int b,
			int a,
			int overlay,
			int light
	) {
		int pBase = vIdx * 3;
		int uvBase = vIdx * 2;
		float px = buf.positions[pBase];
		float py = buf.positions[pBase + 1];
		float pz = buf.positions[pBase + 2];

		float nx = buf.normals[pBase];
		float ny = buf.normals[pBase + 1];
		float nz = buf.normals[pBase + 2];

		float u = uvBase < prim.texCoords.length ? prim.texCoords[uvBase] : 0f;
		float v = (uvBase + 1) < prim.texCoords.length ? prim.texCoords[uvBase + 1] : 0f;

		float wx = poseMat.m00() * px + poseMat.m10() * py + poseMat.m20() * pz + poseMat.m30();
		float wy = poseMat.m01() * px + poseMat.m11() * py + poseMat.m21() * pz + poseMat.m31();
		float wz = poseMat.m02() * px + poseMat.m12() * py + poseMat.m22() * pz + poseMat.m32();

		float flatUpY = isGuiPreview ? -1.0f : 1.0f;
		float wnx;
		float wny;
		float wnz;
		if (headMask != null && vIdx < headMask.length && headMask[vIdx]) {
			// Use flat diffuse-lit up normal on face/head vertices to eliminate harsh shadows under eyes/nose
			wnx = 0.0f;
			wny = flatUpY;
			wnz = 0.0f;
		} else {
			wnx = normMat.m00() * nx + normMat.m10() * ny + normMat.m20() * nz;
			wny = normMat.m01() * nx + normMat.m11() * ny + normMat.m21() * nz;
			wnz = normMat.m02() * nx + normMat.m12() * ny + normMat.m22() * nz;
			if (softenToon) {
				// Soften MToon body directional shadows by blending toward up-normal
				wnx *= 0.45f;
				wny = wny * 0.45f + flatUpY * 0.55f;
				wnz *= 0.45f;
			}
			float lenSq = wnx * wnx + wny * wny + wnz * wnz;
			if (lenSq > 1e-8f) {
				float inv = (float) (1.0 / Math.sqrt(lenSq));
				wnx *= inv;
				wny *= inv;
				wnz *= inv;
			}
		}

		vc.addVertex(wx, wy, wz)
				.setColor(r, g, b, a)
				.setUv(u, v)
				.setOverlay(overlay)
				.setLight(light)
				.setNormal(wnx, wny, wnz);
	}

	private static void renderHeldItem(
			VrmSkeletonInstance skeleton,
			HumanoidBone handBone,
			ItemStackRenderState itemState,
			float autoScale,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		if (itemState == null || itemState.isEmpty()) {
			return;
		}
		int handNode = skeleton.model.getHumanoidNode(handBone);
		if (handNode < 0) {
			return;
		}
		Matrix4f handMat = skeleton.worldMatrices[handNode];
		Vector3f pos = new Vector3f();
		Quaternionf curRot = new Quaternionf();
		handMat.getTranslation(pos);
		handMat.getUnnormalizedRotation(curRot).normalize();

		// Strip arbitrary exporter bone roll by taking delta rotation relative to rest T-pose
		Quaternionf deltaFromRest = new Quaternionf(curRot)
				.mul(new Quaternionf(skeleton.restWorldRotations[handNode]).conjugate())
				.normalize();

		boolean isRight = (handBone == HumanoidBone.RIGHT_HAND);
		boolean isVrm1 = skeleton.model.version == VrmVersion.VRM_1_0;

		poseStack.pushPose();
		poseStack.translate(pos.x, pos.y, pos.z);
		poseStack.mulPose(deltaFromRest);
		// Undo VRM scale so held items keep standard Minecraft size
		float invScale = 1.0f / Math.max(0.1f, autoScale);
		poseStack.scale(invScale, invScale, invScale);
		// Convert T-pose arm axis (+X/-X) to vanilla hanging-arm axis (-Y), matching ItemInHandLayer
		float zFix = (isRight ^ isVrm1) ? 90.0f : -90.0f;
		poseStack.mulPose(Axis.ZP.rotationDegrees(zFix));
		if (isVrm1) {
			poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
		}
		poseStack.mulPose(Axis.XP.rotationDegrees(-90.0f));
		poseStack.translate(0.0f, 0.06f, -0.06f);
		itemState.render(poseStack, bufferSource, packedLight, OverlayTexture.NO_OVERLAY);
		poseStack.popPose();
	}

	private static VrmPoseState buildPoseState(PlayerRenderState state, VrmRenderStateExt ext, VrmSkeletonInstance skeleton) {
		VrmPoseState pose = new VrmPoseState();
		long now = System.nanoTime();
		Long prev = LAST_FRAME_NANOS.put(skeleton, now);
		pose.deltaSeconds = prev != null ? Math.min(0.05f, Math.max(0.001f, (now - prev) / 1_000_000_000.0f)) : 1f / 60f;

		pose.headYawRad = (float) Math.toRadians(state.yRot);
		pose.headPitchRad = (float) Math.toRadians(state.xRot);
		pose.bodyYawDeg = state.bodyRot;

		pose.walkPosition = state.walkAnimationPos;
		pose.walkSpeed = state.walkAnimationSpeed;
		pose.ageInTicks = state.ageInTicks;

		pose.isCrouching = state.isCrouching;
		pose.isSprinting = ext.vrmcraft$isSprinting();
		pose.onGround = ext.vrmcraft$isOnGround();
		pose.verticalVelocity = ext.vrmcraft$getVerticalVelocity();
		pose.isCreativeFlying = ext.vrmcraft$isCreativeFlying();
		pose.isSwimming = state.isVisuallySwimming;
		pose.isFallFlying = state.isFallFlying;
		pose.isPassenger = state.isPassenger;
		pose.isSleeping = state.hasPose(Pose.SLEEPING);
		pose.isUsingItem = state.isUsingItem;
		pose.mainHandRight = state.mainArm == HumanoidArm.RIGHT;
		pose.useMainHand = state.useItemHand == InteractionHand.MAIN_HAND;
		pose.leftArmPose = mapArmPose(state.leftArmPose);
		pose.rightArmPose = mapArmPose(state.rightArmPose);
		pose.attackProgress = state.attackTime;
		pose.attackMainHand = state.attackArm == state.mainArm;
		pose.ticksUsingItem = state.ticksUsingItem;
		pose.maxCrossbowChargeDuration = state.maxCrossbowChargeDuration;
		pose.swimAmount = state.swimAmount;
		pose.fallFlyingScale = state.fallFlyingScale();
		pose.isInWater = state.isInWater;
		pose.hurtTime = state.hasRedOverlay ? 10.0f : 0.0f;

		pose.worldX = state.x;
		pose.worldY = state.y;
		pose.worldZ = state.z;
		pose.firstPersonHiddenHead = ext.vrmcraft$isFirstPersonCamera();
		return pose;
	}

	private static VrmPoseState.ArmPose mapArmPose(HumanoidModel.ArmPose mcPose) {
		if (mcPose == null) {
			return VrmPoseState.ArmPose.EMPTY;
		}
		return switch (mcPose) {
			case ITEM -> VrmPoseState.ArmPose.ITEM;
			case BLOCK -> VrmPoseState.ArmPose.BLOCK;
			case BOW_AND_ARROW -> VrmPoseState.ArmPose.BOW;
			case CROSSBOW_CHARGE -> VrmPoseState.ArmPose.CROSSBOW_CHARGE;
			case CROSSBOW_HOLD -> VrmPoseState.ArmPose.CROSSBOW_HOLD;
			case THROW_SPEAR -> VrmPoseState.ArmPose.SPEAR;
			case SPYGLASS -> VrmPoseState.ArmPose.SPYGLASS;
			default -> VrmPoseState.ArmPose.EMPTY;
		};
	}

	public static float computeAutoScale(VrmModelData model) {
		return 1.75f / Math.max(0.4f, model.modelHeightMeters);
	}

	private static int blendUnlitLight(int packedLight) {
		int block = LightTexture.block(packedLight);
		int sky = LightTexture.sky(packedLight);
		return LightTexture.pack(Math.max(block, 12), Math.max(sky, 12));
	}

	private static int clampByte(float val) {
		return Math.max(0, Math.min(255, Math.round(val)));
	}
}
