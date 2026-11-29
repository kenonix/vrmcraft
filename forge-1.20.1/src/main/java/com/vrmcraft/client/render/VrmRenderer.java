package com.vrmcraft.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.vrmcraft.animation.CpuSkinner;
import com.vrmcraft.animation.ExternalPoseData;
import com.vrmcraft.animation.VrmPoseSolver;
import com.vrmcraft.animation.VrmPoseState;
import com.vrmcraft.animation.VrmSkeletonInstance;
import com.vrmcraft.client.compat.ModAnimationBridge;
import com.vrmcraft.client.compat.TaczCompatBridge;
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
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.ElytraModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders posed & CPU-skinned VRM avatars into Minecraft 1.20.1's {@link PoseStack} and {@link MultiBufferSource}.
 */
public final class VrmRenderer {
	private static final Map<VrmSkeletonInstance, Long> LAST_FRAME_NANOS = new ConcurrentHashMap<>();
	private static final ResourceLocation DEFAULT_ELYTRA_TEXTURE = new ResourceLocation("textures/entity/elytra.png");
	private static ElytraModel<AbstractClientPlayer> elytraModel;

	private VrmRenderer() {
	}

	public static boolean isVrmActiveFor(AbstractClientPlayer player) {
		return player != null && VrmPlayerManager.getRenderEntry(player.getUUID()) != null;
	}

	public static boolean renderPlayerVrm(
			AbstractClientPlayer player,
			float partialTick,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		VrmPlayerManager.PlayerVrmEntry entry = VrmPlayerManager.getRenderEntry(player.getUUID());
		if (entry == null) {
			return false;
		}

		Minecraft mc = Minecraft.getInstance();
		boolean invisibleToViewer = player.isInvisible() && (mc.player == null || player.isInvisibleTo(mc.player));
		if (invisibleToViewer) {
			return true;
		}

		VrmSkeletonInstance skeleton = entry.skeleton;
		VrmSyncState sync = entry.syncState;
		VrmModelData model = skeleton.model;

		VrmPoseState pose = buildPoseState(player, partialTick, skeleton);
		ExternalPoseData extPose = VrmClientConfig.get().useModAnimations
				? ModAnimationBridge.extractExternalPose(player, partialTick)
				: null;
		if (extPose != null) {
			if (extPose.hasCustomBodyYaw) {
				pose.bodyYawDeg = extPose.customBodyYawDeg;
			}
			VrmPoseSolver.solveExternalPose(skeleton, pose, extPose, sync.springBoneEnabled());
		} else {
			VrmPoseSolver.solve(skeleton, pose, sync.springBoneEnabled());
		}
		CpuSkinner.skinAll(skeleton);

		float autoScale = computeAutoScale(model) * sync.scale();
		int overlay = LivingEntityRenderer.getOverlayCoords(player, 0.0f);
		float alphaMult = player.isInvisible() ? 0.15f : 1.0f;

		poseStack.pushPose();
		applyEntityBodySetup(player, partialTick, poseStack, extPose);

		// Undo PlayerRenderer.getRenderOffset (-2/16) when crouching so bent-leg VRM feet stay on the ground
		float crouchRenderOffsetFix = player.isCrouching() ? (2.0f / 16.0f) : 0.0f;
		poseStack.pushPose();
		poseStack.translate(sync.offsetX(), sync.offsetY() + crouchRenderOffsetFix, sync.offsetZ());
		poseStack.scale(autoScale, autoScale, autoScale);
		if (model.version == VrmVersion.VRM_1_0) {
			poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
		}

		renderModelMeshes(skeleton, poseStack, bufferSource, packedLight, overlay, alphaMult, false);

		boolean renderedByEpicFight = false;
		if (!player.isSpectator() && extPose != null && extPose.efPatch != null) {
			poseStack.popPose();
			poseStack.pushPose();
			poseStack.translate(sync.offsetX(), sync.offsetY() + crouchRenderOffsetFix, sync.offsetZ());
			float efScale = 0.9375f * sync.scale();
			renderedByEpicFight = ModAnimationBridge.renderEpicFightHeldItems(
					player, skeleton, extPose, autoScale, efScale, partialTick, poseStack, bufferSource, packedLight
			);
			poseStack.popPose();
		} else {
			if (!player.isSpectator()) {
				ItemStack rightItem = player.getMainArm() == HumanoidArm.RIGHT ? player.getMainHandItem() : player.getOffhandItem();
				ItemStack leftItem = player.getMainArm() == HumanoidArm.RIGHT ? player.getOffhandItem() : player.getMainHandItem();
				Quaternionf rightToolExtra = extPose != null ? extPose.rightToolExtraRot : null;
				Quaternionf leftToolExtra = extPose != null ? extPose.leftToolExtraRot : null;
				renderHeldItem(player, skeleton, HumanoidBone.RIGHT_HAND, rightItem, rightToolExtra, autoScale, poseStack, bufferSource, packedLight);
				renderHeldItem(player, skeleton, HumanoidBone.LEFT_HAND, leftItem, leftToolExtra, autoScale, poseStack, bufferSource, packedLight);
			}
			poseStack.popPose();
		}
		if (!renderedByEpicFight && !player.isSpectator() && extPose != null && extPose.efPatch != null) {
			poseStack.pushPose();
			poseStack.translate(sync.offsetX(), sync.offsetY() + crouchRenderOffsetFix, sync.offsetZ());
			poseStack.scale(autoScale, autoScale, autoScale);
			if (model.version == VrmVersion.VRM_1_0) {
				poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
			}
			ItemStack rightItem = player.getMainArm() == HumanoidArm.RIGHT ? player.getMainHandItem() : player.getOffhandItem();
			ItemStack leftItem = player.getMainArm() == HumanoidArm.RIGHT ? player.getOffhandItem() : player.getMainHandItem();
			renderHeldItem(player, skeleton, HumanoidBone.RIGHT_HAND, rightItem, extPose.rightToolExtraRot, autoScale, poseStack, bufferSource, packedLight);
			renderHeldItem(player, skeleton, HumanoidBone.LEFT_HAND, leftItem, extPose.leftToolExtraRot, autoScale, poseStack, bufferSource, packedLight);
			poseStack.popPose();
		}

		// Render Elytra wings when equipped on chest slot
		ItemStack chestStack = player.getItemBySlot(EquipmentSlot.CHEST);
		if (!chestStack.isEmpty() && chestStack.getItem() instanceof ElytraItem) {
			renderWorldElytra(player, chestStack, sync, partialTick, poseStack, bufferSource, packedLight);
		}

		poseStack.popPose();

		renderNameTagIfVisible(player, entry, poseStack, bufferSource, packedLight);
		return true;
	}

	private static void applyEntityBodySetup(AbstractClientPlayer player, float partialTick, PoseStack poseStack, ExternalPoseData extPose) {
		if (player.hasPose(Pose.SLEEPING)) {
			Direction bedDir = player.getBedOrientation();
			if (bedDir != null) {
				float eyeOffset = player.getEyeHeight(Pose.STANDING) - 0.1f;
				poseStack.translate(-bedDir.getStepX() * eyeOffset, 0.0f, -bedDir.getStepZ() * eyeOffset);
			}
		}

		boolean epicFightFullBody = extPose != null && extPose.hasCustomBodyYaw;
		float bodyRot = epicFightFullBody
				? extPose.customBodyYawDeg
				: Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
		if (player.isFullyFrozen()) {
			bodyRot += (float) (Math.cos((double) player.tickCount * 3.25) * Math.PI * 0.4f);
		}
		if (!player.hasPose(Pose.SLEEPING)) {
			poseStack.mulPose(Axis.YP.rotationDegrees(180.0f - bodyRot));
		}

		if (epicFightFullBody) {
			// Epic Fight already bakes swimming, elytra gliding, death, and spin rotations into its Root joint;
			// applying vanilla PoseStack pitch/roll again would double-rotate (e.g. -90 + -90 = upside-down swimming).
			if (player.hasPose(Pose.SLEEPING)) {
				Direction bedDir = player.getBedOrientation();
				float sleepYaw = bedDir != null ? sleepDirectionToRotation(bedDir) : bodyRot;
				poseStack.mulPose(Axis.YP.rotationDegrees(sleepYaw));
				poseStack.mulPose(Axis.ZP.rotationDegrees(90.0f));
				poseStack.mulPose(Axis.YP.rotationDegrees(270.0f));
			} else if (LivingEntityRenderer.isEntityUpsideDown(player)) {
				poseStack.translate(0.0f, player.getBbHeight() + 0.1f, 0.0f);
				poseStack.mulPose(Axis.ZP.rotationDegrees(180.0f));
			}
			return;
		}

		if (player.deathTime > 0) {
			float f = Mth.sqrt(Math.min(1.0f, ((float) player.deathTime + partialTick - 1.0f) / 20.0f * 1.6f));
			poseStack.mulPose(Axis.ZP.rotationDegrees(f * 90.0f));
		} else if (player.isAutoSpinAttack()) {
			poseStack.mulPose(Axis.XP.rotationDegrees(-90.0f - player.getXRot()));
			poseStack.mulPose(Axis.YP.rotationDegrees(((float) player.tickCount + partialTick) * -75.0f));
		} else if (player.hasPose(Pose.SLEEPING)) {
			Direction bedDir = player.getBedOrientation();
			float sleepYaw = bedDir != null ? sleepDirectionToRotation(bedDir) : bodyRot;
			poseStack.mulPose(Axis.YP.rotationDegrees(sleepYaw));
			poseStack.mulPose(Axis.ZP.rotationDegrees(90.0f));
			poseStack.mulPose(Axis.YP.rotationDegrees(270.0f));
		} else if (LivingEntityRenderer.isEntityUpsideDown(player)) {
			poseStack.translate(0.0f, player.getBbHeight() + 0.1f, 0.0f);
			poseStack.mulPose(Axis.ZP.rotationDegrees(180.0f));
		}

		float swimAmount = player.getSwimAmount(partialTick);
		if (player.isFallFlying()) {
			float f = (float) player.getFallFlyingTicks() + partialTick;
			float f1 = Mth.clamp(f * f / 100.0f, 0.0f, 1.0f);
			if (!player.isAutoSpinAttack()) {
				poseStack.mulPose(Axis.XP.rotationDegrees(f1 * (-90.0f - player.getXRot())));
			}
			Vec3 viewVec = player.getViewVector(partialTick);
			Vec3 velVec = player.getDeltaMovementLerped(partialTick);
			double d0 = velVec.horizontalDistanceSqr();
			double d1 = viewVec.horizontalDistanceSqr();
			if (d0 > 0.0 && d1 > 0.0) {
				double d2 = (velVec.x * viewVec.x + velVec.z * viewVec.z) / Math.sqrt(d0 * d1);
				double d3 = velVec.x * viewVec.z - velVec.z * viewVec.x;
				poseStack.mulPose(Axis.YP.rotation((float) (Math.signum(d3) * Math.acos(Mth.clamp(d2, -1.0, 1.0)))));
			}
		} else if (swimAmount > 0.0f) {
			boolean inLiquid = player.isInWater() || player.isInFluidType((type, height) -> player.canSwimInFluidType(type));
			float targetAngle = inLiquid ? (-90.0f - player.getXRot()) : -90.0f;
			poseStack.mulPose(Axis.XP.rotationDegrees(Mth.lerp(swimAmount, 0.0f, targetAngle)));
			if (player.isVisuallySwimming()) {
				poseStack.translate(0.0f, -1.0f, 0.3f);
			}
		}
	}

	private static float sleepDirectionToRotation(Direction dir) {
		return switch (dir) {
			case SOUTH -> 90.0f;
			case NORTH -> 270.0f;
			case EAST -> 180.0f;
			default -> 0.0f;
		};
	}

	private static void renderWorldElytra(
			AbstractClientPlayer player,
			ItemStack chestStack,
			VrmSyncState sync,
			float partialTick,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		Minecraft mc = Minecraft.getInstance();
		if (elytraModel == null) {
			elytraModel = new ElytraModel<>(mc.getEntityModels().bakeLayer(ModelLayers.ELYTRA));
		}

		ResourceLocation tex = DEFAULT_ELYTRA_TEXTURE;
		if (player.isElytraLoaded() && player.getElytraTextureLocation() != null) {
			tex = player.getElytraTextureLocation();
		} else if (player.isCapeLoaded() && player.getCloakTextureLocation() != null) {
			tex = player.getCloakTextureLocation();
		}

		float walkPos = player.walkAnimation.position(partialTick);
		float walkSpeed = player.walkAnimation.speed(partialTick);
		float ageInTicks = (float) player.tickCount + partialTick;
		float bodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
		float headYaw = Mth.rotLerp(partialTick, player.yHeadRotO, player.yHeadRot);
		float netHeadYaw = Mth.wrapDegrees(headYaw - bodyYaw);
		float headPitch = Mth.lerp(partialTick, player.xRotO, player.getXRot());

		poseStack.pushPose();
		poseStack.scale(-1.0f, -1.0f, 1.0f);
		poseStack.scale(0.9375f, 0.9375f, 0.9375f);
		poseStack.translate(0.0f, -1.501f, 0.0f);
		poseStack.translate(0.0f, -sync.elytraOffsetY(), sync.elytraOffsetZ());
		poseStack.scale(sync.elytraScale(), sync.elytraScale(), sync.elytraScale());
		poseStack.translate(0.0f, 0.0f, 0.125f);
		elytraModel.setupAnim(player, walkPos, walkSpeed, ageInTicks, netHeadYaw, headPitch);
		VertexConsumer vc = ItemRenderer.getArmorFoilBuffer(bufferSource, RenderType.armorCutoutNoCull(tex), false, chestStack.hasFoil());
		elytraModel.renderToBuffer(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY, 1.0f, 1.0f, 1.0f, 1.0f);
		poseStack.popPose();
	}

	private static void renderNameTagIfVisible(
			AbstractClientPlayer player,
			VrmPlayerManager.PlayerVrmEntry entry,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		Minecraft mc = Minecraft.getInstance();
		EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
		if (!Minecraft.renderNames() || player == dispatcher.camera.getEntity() || player.isDiscrete()
				|| player.isVehicle() || dispatcher.distanceToSqr(player) > 4096.0) {
			return;
		}
		if (player.isInvisible() && mc.player != null && player.isInvisibleTo(mc.player)) {
			return;
		}

		float extraY = (entry.syncState.scale() - 1.0f) * 1.75f + entry.syncState.offsetY();
		float tagHeight = player.getNameTagOffsetY() + extraY;

		double distSqr = dispatcher.distanceToSqr(player);
		if (distSqr < 100.0) {
			Scoreboard scoreboard = player.getScoreboard();
			Objective objective = scoreboard.getDisplayObjective(2);
			if (objective != null) {
				Score score = scoreboard.getOrCreatePlayerScore(player.getScoreboardName(), objective);
				Component scoreComp = Component.literal(Integer.toString(score.getScore()))
						.append(" ")
						.append(objective.getDisplayName());
				drawNameTagLine(scoreComp, tagHeight, dispatcher, poseStack, bufferSource, packedLight, !player.isDiscrete());
				tagHeight += 9.0f * 1.15f * 0.025f;
			}
		}
		drawNameTagLine(player.getDisplayName(), tagHeight, dispatcher, poseStack, bufferSource, packedLight, !player.isDiscrete());
	}

	private static void drawNameTagLine(
			Component text,
			float height,
			EntityRenderDispatcher dispatcher,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight,
			boolean notSneaking
	) {
		Minecraft mc = Minecraft.getInstance();
		Font font = mc.font;
		poseStack.pushPose();
		poseStack.translate(0.0f, height, 0.0f);
		poseStack.mulPose(dispatcher.cameraOrientation());
		poseStack.scale(-0.025f, -0.025f, 0.025f);
		Matrix4f mat = poseStack.last().pose();
		float bgOpacity = mc.options.getBackgroundOpacity(0.25f);
		int bgColor = (int) (bgOpacity * 255.0f) << 24;
		float halfW = (float) (-font.width(text) / 2);
		font.drawInBatch(text, halfW, 0, 0x20FFFFFF, false, mat, bufferSource,
				notSneaking ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL, bgColor, packedLight);
		if (notSneaking) {
			font.drawInBatch(text, halfW, 0, -1, false, mat, bufferSource,
					Font.DisplayMode.NORMAL, 0, packedLight);
		}
		poseStack.popPose();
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
		if (elytraModel == null) {
			elytraModel = new ElytraModel<>(mc.getEntityModels().bakeLayer(ModelLayers.ELYTRA));
		}
		ResourceLocation tex = DEFAULT_ELYTRA_TEXTURE;
		if (mc.player != null) {
			if (mc.player.isElytraLoaded() && mc.player.getElytraTextureLocation() != null) {
				tex = mc.player.getElytraTextureLocation();
			} else if (mc.player.isCapeLoaded() && mc.player.getCloakTextureLocation() != null) {
				tex = mc.player.getCloakTextureLocation();
			}
		}

		poseStack.pushPose();
		poseStack.scale(-1.0f, -1.0f, 1.0f);
		poseStack.scale(0.9375f, 0.9375f, 0.9375f);
		poseStack.translate(0.0f, -1.501f, 0.0f);
		poseStack.translate(0.0f, -cfg.elytraOffsetY, cfg.elytraOffsetZ);
		poseStack.scale(cfg.elytraScale, cfg.elytraScale, cfg.elytraScale);
		poseStack.translate(0.0f, 0.0f, 0.125f);
		if (mc.player != null) {
			elytraModel.setupAnim(mc.player, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
		}
		elytraModel.renderToBuffer(
				poseStack,
				bufferSource.getBuffer(RenderType.armorCutoutNoCull(tex)),
				LightTexture.FULL_BRIGHT,
				OverlayTexture.NO_OVERLAY,
				1.0f, 1.0f, 1.0f, 1.0f
		);
		poseStack.popPose();
	}

	/**
	 * Applies vanilla ItemInHandRenderer.renderPlayerArm transforms before invoking {@link #renderFirstPersonArm}.
	 */
	public static boolean renderFirstPersonArmFromEvent(
			boolean isRight,
			float equipProgress,
			float swingProgress,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || !VrmClientConfig.get().firstPersonArmEnabled) {
			return false;
		}
		if (VrmPlayerManager.getRenderEntry(mc.player.getUUID()) == null) {
			return false;
		}

		float side = isRight ? 1.0f : -1.0f;
		float f = Mth.sqrt(swingProgress);
		float f1 = -0.3f * Mth.sin(f * (float) Math.PI);
		float f2 = 0.4f * Mth.sin(f * ((float) Math.PI * 2.0f));
		float f3 = -0.4f * Mth.sin(swingProgress * (float) Math.PI);
		float f4 = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
		float f5 = Mth.sin(f * (float) Math.PI);

		poseStack.pushPose();
		poseStack.translate(side * (f1 + 0.64000005f), f2 + -0.6f + equipProgress * -0.6f, f3 + -0.71999997f);
		poseStack.mulPose(Axis.YP.rotationDegrees(side * 45.0f));
		poseStack.mulPose(Axis.YP.rotationDegrees(side * f5 * 70.0f));
		poseStack.mulPose(Axis.ZP.rotationDegrees(side * f4 * -20.0f));
		poseStack.translate(side * -1.0f, 3.6f, 3.5f);
		poseStack.mulPose(Axis.ZP.rotationDegrees(side * 120.0f));
		poseStack.mulPose(Axis.XP.rotationDegrees(200.0f));
		poseStack.mulPose(Axis.YP.rotationDegrees(side * -135.0f));
		poseStack.translate(side * 5.6f, 0.0f, 0.0f);
		boolean rendered = renderFirstPersonArm(isRight, poseStack, bufferSource, packedLight);
		poseStack.popPose();
		return rendered;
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

		Set<Integer> armNodes = new HashSet<>();
		collectSubtree(model, upperArmNode, armNodes);
		if (lowerArmNode >= 0) {
			collectSubtree(model, lowerArmNode, armNodes);
		}
		if (handNode >= 0) {
			collectSubtree(model, handNode, armNodes);
		}

		skeleton.resetToRestPose();
		VrmPoseSolver.applyFingerCurl(skeleton, model.version == VrmVersion.VRM_1_0, new Vector3f(0f, 1f, 0f), new Vector3f(0f, 0f, 1f));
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
		poseStack.translate((isRight ? -4.5f : 4.5f) / 16.0f, 1.0f / 16.0f, 0.0f);
		poseStack.translate(sideSign * cfg.fpArmOffsetX, cfg.fpArmOffsetY, cfg.fpArmOffsetZ);
		poseStack.mulPose(Axis.ZP.rotation(isRight ? 0.08f : -0.08f));
		poseStack.mulPose(Axis.XP.rotationDegrees(cfg.fpArmRotX));
		poseStack.mulPose(Axis.YP.rotationDegrees(sideSign * cfg.fpArmRotY));
		poseStack.mulPose(Axis.ZP.rotationDegrees(sideSign * cfg.fpArmRotZ));
		poseStack.scale(-autoScale, -autoScale, autoScale);
		boolean isVrm1 = (model.version == VrmVersion.VRM_1_0);
		float zRot = (isRight ^ isVrm1) ? -90.0f : 90.0f;
		poseStack.mulPose(Axis.ZP.rotationDegrees(zRot));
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
				boolean mcLighting = VrmClientConfig.get().useMinecraftLighting;
				int light = mcLighting ? packedLight : (mat.unlit ? blendUnlitLight(packedLight) : packedLight);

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
					boolean mcLighting = VrmClientConfig.get().useMinecraftLighting;
					int light = mcLighting ? packedLight : (mat.unlit ? blendUnlitLight(packedLight) : packedLight);
					boolean softenToon = !mcLighting && mat.unlit;
					boolean[] activeHeadMask = mcLighting ? null : headMask;

					int[] indices = prim.indices;
					for (int i = 0; i + 2 < indices.length; i += 3) {
						int i0 = indices[i];
						int i1 = indices[i + 1];
						int i2 = indices[i + 2];
						emitVertex(vc, poseMat, normMat, buf, prim, activeHeadMask, softenToon, isGuiPreview, i0, r, g, b, a, overlay, light);
						emitVertex(vc, poseMat, normMat, buf, prim, activeHeadMask, softenToon, isGuiPreview, i1, r, g, b, a, overlay, light);
						emitVertex(vc, poseMat, normMat, buf, prim, activeHeadMask, softenToon, isGuiPreview, i2, r, g, b, a, overlay, light);
						emitVertex(vc, poseMat, normMat, buf, prim, activeHeadMask, softenToon, isGuiPreview, i2, r, g, b, a, overlay, light);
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
			wnx = 0.0f;
			wny = flatUpY;
			wnz = 0.0f;
		} else {
			wnx = normMat.m00() * nx + normMat.m10() * ny + normMat.m20() * nz;
			wny = normMat.m01() * nx + normMat.m11() * ny + normMat.m21() * nz;
			wnz = normMat.m02() * nx + normMat.m12() * ny + normMat.m22() * nz;
			if (softenToon) {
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

		vc.vertex(wx, wy, wz)
				.color(r, g, b, a)
				.uv(u, v)
				.overlayCoords(overlay)
				.uv2(light)
				.normal(wnx, wny, wnz)
				.endVertex();
	}

	private static void renderHeldItem(
			AbstractClientPlayer player,
			VrmSkeletonInstance skeleton,
			HumanoidBone handBone,
			ItemStack stack,
			Quaternionf toolExtraRot,
			float autoScale,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		if (stack == null || stack.isEmpty()) {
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

		Quaternionf deltaFromRest = new Quaternionf(curRot)
				.mul(new Quaternionf(skeleton.restWorldRotations[handNode]).conjugate())
				.normalize();

		boolean isRight = (handBone == HumanoidBone.RIGHT_HAND);
		boolean isVrm1 = skeleton.model.version == VrmVersion.VRM_1_0;
		if (toolExtraRot != null) {
			Quaternionf extraVrm = isVrm1
					? new Quaternionf(-toolExtraRot.x, toolExtraRot.y, -toolExtraRot.z, toolExtraRot.w).normalize()
					: new Quaternionf(toolExtraRot).normalize();
			deltaFromRest = new Quaternionf(extraVrm).mul(deltaFromRest).normalize();
		}

		poseStack.pushPose();
		poseStack.translate(pos.x, pos.y, pos.z);
		poseStack.mulPose(deltaFromRest);
		VrmClientConfig.ItemGripOffset custom = VrmClientConfig.get().resolveItemGripOffset(stack);
		if (custom != null && !custom.isZero()) {
			float xSign = (isRight ^ isVrm1) ? 1.0f : -1.0f;
			float zSign = isVrm1 ? 1.0f : -1.0f;
			poseStack.translate(custom.axisFor(isRight) * xSign, -custom.palmFor(isRight), custom.sideFor(isRight) * zSign);
		}
		float invScale = 1.0f / Math.max(0.1f, autoScale);
		poseStack.scale(invScale, invScale, invScale);
		float zFix = (isRight ^ isVrm1) ? 90.0f : -90.0f;
		poseStack.mulPose(Axis.ZP.rotationDegrees(zFix));
		if (isVrm1) {
			poseStack.mulPose(Axis.YP.rotationDegrees(180.0f));
		}
		poseStack.mulPose(Axis.XP.rotationDegrees(-90.0f));
		poseStack.translate(0.0f, 0.06f, -0.06f);
		Minecraft.getInstance().getItemRenderer().renderStatic(
				player,
				stack,
				isRight ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
				!isRight,
				poseStack,
				bufferSource,
				player.level(),
				packedLight,
				OverlayTexture.NO_OVERLAY,
				player.getId()
		);
		poseStack.popPose();
	}

	private static VrmPoseState buildPoseState(AbstractClientPlayer player, float partialTick, VrmSkeletonInstance skeleton) {
		VrmPoseState pose = new VrmPoseState();
		long now = System.nanoTime();
		Long prev = LAST_FRAME_NANOS.put(skeleton, now);
		pose.deltaSeconds = prev != null ? Math.min(0.05f, Math.max(0.001f, (now - prev) / 1_000_000_000.0f)) : 1f / 60f;

		float bodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
		float headYaw = Mth.rotLerp(partialTick, player.yHeadRotO, player.yHeadRot);
		float netHeadYaw = Mth.wrapDegrees(headYaw - bodyYaw);
		if (player.isPassenger() && player.getVehicle() instanceof net.minecraft.world.entity.LivingEntity vehicle) {
			bodyYaw = Mth.rotLerp(partialTick, vehicle.yBodyRotO, vehicle.yBodyRot);
			netHeadYaw = Mth.clamp(Mth.wrapDegrees(headYaw - bodyYaw), -85.0f, 85.0f);
		}

		pose.headYawRad = (float) Math.toRadians(netHeadYaw);
		pose.headPitchRad = (float) Math.toRadians(Mth.lerp(partialTick, player.xRotO, player.getXRot()));
		pose.bodyYawDeg = bodyYaw;

		pose.walkPosition = player.walkAnimation.position(partialTick);
		pose.walkSpeed = Math.min(1.0f, player.walkAnimation.speed(partialTick));
		pose.ageInTicks = (float) player.tickCount + partialTick;

		pose.isCrouching = player.isCrouching();
		pose.isSprinting = player.isSprinting();
		pose.onGround = player.onGround() || player.onClimbable();
		pose.verticalVelocity = (float) player.getDeltaMovementLerped(partialTick).y;
		pose.isCreativeFlying = player.getAbilities().flying;
		pose.isSwimming = player.isVisuallySwimming();
		pose.isFallFlying = player.isFallFlying();
		pose.isPassenger = player.isPassenger();
		pose.isSleeping = player.hasPose(Pose.SLEEPING);
		pose.isUsingItem = player.isUsingItem();
		pose.mainHandRight = player.getMainArm() == HumanoidArm.RIGHT;
		pose.useMainHand = player.getUsedItemHand() == InteractionHand.MAIN_HAND;

		HumanoidModel.ArmPose mainPose = resolveArmPose(player, InteractionHand.MAIN_HAND);
		HumanoidModel.ArmPose offPose = resolveArmPose(player, InteractionHand.OFF_HAND);
		if (pose.mainHandRight) {
			pose.rightArmPose = mapArmPose(mainPose);
			pose.leftArmPose = mapArmPose(offPose);
		} else {
			pose.leftArmPose = mapArmPose(mainPose);
			pose.rightArmPose = mapArmPose(offPose);
		}

		pose.attackProgress = player.getAttackAnim(partialTick);
		pose.attackMainHand = player.swingingArm == InteractionHand.MAIN_HAND;
		pose.ticksUsingItem = player.getTicksUsingItem();
		ItemStack useItem = player.getUseItem();
		pose.maxCrossbowChargeDuration = useItem.getItem() instanceof CrossbowItem ? CrossbowItem.getChargeDuration(useItem) : 25.0f;
		pose.swimAmount = player.getSwimAmount(partialTick);
		float fallTicks = (float) player.getFallFlyingTicks() + partialTick;
		pose.fallFlyingScale = Mth.clamp(fallTicks * fallTicks / 100.0f, 0.0f, 1.0f);
		pose.isInWater = player.isInWater();
		pose.hurtTime = (player.hurtTime > 0 || player.deathTime > 0) ? 10.0f : 0.0f;

		pose.worldX = Mth.lerp(partialTick, player.xo, player.getX());
		pose.worldY = Mth.lerp(partialTick, player.yo, player.getY());
		pose.worldZ = Mth.lerp(partialTick, player.zo, player.getZ());

		Minecraft mc = Minecraft.getInstance();
		pose.firstPersonHiddenHead = mc.getCameraEntity() == player && mc.options.getCameraType().isFirstPerson() && mc.screen == null;
		VrmClientConfig cfg = VrmClientConfig.get();
		pose.lockFrontHair = cfg.lockFrontHair;
		pose.hairBodyCollision = cfg.hairBodyCollision;
		pose.sitOffsetY = cfg.sitOffsetY;
		TaczCompatBridge.populateGunPose(player, pose);
		return pose;
	}

	private static HumanoidModel.ArmPose resolveArmPose(AbstractClientPlayer player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (stack.isEmpty()) {
			return HumanoidModel.ArmPose.EMPTY;
		}
		if (player.getUsedItemHand() == hand && player.getUseItemRemainingTicks() > 0) {
			UseAnim anim = stack.getUseAnimation();
			if (anim == UseAnim.BLOCK) {
				return HumanoidModel.ArmPose.BLOCK;
			}
			if (anim == UseAnim.BOW) {
				return HumanoidModel.ArmPose.BOW_AND_ARROW;
			}
			if (anim == UseAnim.SPEAR) {
				return HumanoidModel.ArmPose.THROW_SPEAR;
			}
			if (anim == UseAnim.CROSSBOW) {
				return HumanoidModel.ArmPose.CROSSBOW_CHARGE;
			}
			if (anim == UseAnim.SPYGLASS) {
				return HumanoidModel.ArmPose.SPYGLASS;
			}
		} else if (!player.swinging && stack.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(stack)) {
			return HumanoidModel.ArmPose.CROSSBOW_HOLD;
		}
		return HumanoidModel.ArmPose.ITEM;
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
