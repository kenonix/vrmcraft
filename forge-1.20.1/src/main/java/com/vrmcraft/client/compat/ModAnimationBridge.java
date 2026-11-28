package com.vrmcraft.client.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.animation.ExternalPoseData;
import com.vrmcraft.animation.VrmSkeletonInstance;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.vrm.HumanoidBone;
import com.vrmcraft.vrm.VrmVersion;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Optional soft-compatibility bridge that extracts live skeletal animations from
 * Epic Fight (20.x) and playerAnimator when installed in the modpack.
 */
public final class ModAnimationBridge {
	private static boolean epicFightChecked = false;
	private static boolean epicFightAvailable = false;
	private static Method efGetPlayerPatch;
	private static Method efOverrideRender;
	private static Method efGetAccurateYRot;
	private static Method efGetArmature;
	private static Method efGetAnimator;
	private static Method efGetPose;
	private static Method efSetPose;
	private static Method efGetPoseMatrices;
	private static Method efGetPoseAsTransformMatrix;
	private static Method efSearchJointByName;
	private static Method efJointGetId;
	private static Method efJointGetLocalTransform;
	private static Method efExportToMojangMatrix;
	private static Class<?> efOpenMatClass;
	private static Constructor<?> efOpenMatCopyCtor;
	private static Field efM30;
	private static Field efM31;
	private static Field efM32;
	private static Method efIsOffhandItemValid;
	private static Method efClientEngineGetInstance;
	private static Field efRenderEngineField;
	private static Method efGetItemRenderer;
	private static Method efRenderItemInHand;
	private static Method efSkinnedMeshDraw;
	private static Class<?> avalonRenderMeshItemClass;
	private static Class<?> avalonAnimItemClass;
	private static Field avalonMeshMainField;
	private static Field avalonMeshOffField;
	private static Field avalonTextureField;
	private static Field avalonTextureLField;
	private static Method efAssetAccessorGet;
	private static Class<?> avalonAbstractAnimRendererClass;
	private static Method avalonRenderAnimItem;
	private static Method avalonSetUseAnimArmature;

	private static boolean playerAnimChecked = false;
	private static boolean playerAnimAvailable = false;
	private static Class<?> paAnimatedPlayerClass;
	private static Method paGetAnimation;
	private static Method paIsActive;
	private static Method paGet3DTransform;
	private static Object paTransformRotation;
	private static Object paTransformPosition;
	private static Object paVec3fZero;
	private static Method paVecGetX;
	private static Method paVecGetY;
	private static Method paVecGetZ;

	private static boolean warnedError = false;

	private ModAnimationBridge() {
	}

	public static ExternalPoseData extractExternalPose(AbstractClientPlayer player, float partialTick) {
		if (player == null) {
			return null;
		}
		ExternalPoseData efPose = tryExtractEpicFight(player, partialTick);
		if (efPose != null) {
			return efPose;
		}
		return tryExtractPlayerAnimator(player, partialTick);
	}

	/**
	 * Renders held weapons/tools using Epic Fight's own {@code RenderItemBase} registry (bows in left hand,
	 * crossbows aimed forward, katana + hip scabbard, dual weapons, shields, modded Epic Fight addons).
	 */
	public static boolean renderEpicFightHeldItems(
			AbstractClientPlayer player,
			VrmSkeletonInstance skeleton,
			ExternalPoseData extPose,
			float autoScale,
			float efScale,
			float partialTick,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight
	) {
		if (!epicFightAvailable || extPose == null || extPose.efPatch == null
				|| extPose.efLayerPoseMatrices == null || extPose.efPosedMatrices == null || extPose.efArmature == null) {
			return false;
		}
		try {
			Object clientEngine = efClientEngineGetInstance.invoke(null);
			if (clientEngine == null) {
				return false;
			}
			Object renderEngine = efRenderEngineField.get(clientEngine);
			if (renderEngine == null) {
				return false;
			}

			// Build a per-joint snapped copy of efLayerPoseMatrices AND temporarily offset Hand_R/Hand_L
			// localTransforms on the Armature so addon renderers that call armature.setPose() internally
			// (RenderMurasama, RenderYamato_DMC, RenderMortalBlade, RenderFalchion, Avalon RenderMeshItem, etc.)
			// automatically snap their skinned blades/sheaths onto the VRM avatar's actual palms.
			ItemStack mainHand = player.getMainHandItem();
			ItemStack offHand = player.getOffhandItem();
			boolean offhandValid = !offHand.isEmpty() && Boolean.TRUE.equals(efIsOffhandItemValid.invoke(extPose.efPatch));
			ItemStack leftStack = offhandValid ? offHand : mainHand;
			Object snappedMats = buildSnappedPoseMatrices(skeleton, extPose, mainHand, leftStack, autoScale, efScale);

			SavedJointOffset savedRight = applyTempArmatureHandOffset(extPose, skeleton, "Arm_R", "Hand_R", "Tool_R",
					HumanoidBone.RIGHT_HAND, mainHand, autoScale, efScale);
			SavedJointOffset savedLeft = applyTempArmatureHandOffset(extPose, skeleton, "Arm_L", "Hand_L", "Tool_L",
					HumanoidBone.LEFT_HAND, leftStack, autoScale, efScale);
			try {
				poseStack.pushPose();
				poseStack.scale(efScale, efScale, efScale);
				if (!mainHand.isEmpty()) {
					Object itemRenderer = efGetItemRenderer.invoke(renderEngine, mainHand);
					if (itemRenderer != null) {
						if (avalonAbstractAnimRendererClass != null && avalonRenderAnimItem != null
								&& avalonAbstractAnimRendererClass.isInstance(itemRenderer)) {
							renderAvalonAnimationItem(player, mainHand, itemRenderer, extPose, skeleton,
									autoScale, efScale, bufferSource, poseStack, packedLight, partialTick);
						} else {
							efRenderItemInHand.invoke(itemRenderer, mainHand, extPose.efPatch, InteractionHand.MAIN_HAND,
									snappedMats, bufferSource, poseStack, packedLight, partialTick);
						}
					}
				}
				if (offhandValid) {
					Object itemRenderer = efGetItemRenderer.invoke(renderEngine, offHand);
					if (itemRenderer != null) {
						if (avalonAbstractAnimRendererClass != null && avalonRenderAnimItem != null
								&& avalonAbstractAnimRendererClass.isInstance(itemRenderer)) {
							renderAvalonAnimationItem(player, offHand, itemRenderer, extPose, skeleton,
									autoScale, efScale, bufferSource, poseStack, packedLight, partialTick);
						} else {
							efRenderItemInHand.invoke(itemRenderer, offHand, extPose.efPatch, InteractionHand.OFF_HAND,
									snappedMats, bufferSource, poseStack, packedLight, partialTick);
						}
					}
				}
				poseStack.popPose();
			} finally {
				restoreTempJointOffset(savedRight);
				restoreTempJointOffset(savedLeft);
				if (extPose.efPose != null) {
					efSetPose.invoke(extPose.efArmature, extPose.efPose);
				}
			}
			return true;
		} catch (Throwable t) {
			if (!warnedError) {
				warnedError = true;
				VrmCraftMod.LOGGER.warn("VRMCraft: Epic Fight held item render failed: {}", t.toString());
			}
			return false;
		}
	}

	private record SavedJointOffset(Object localMat, float origX, float origY, float origZ) {
	}

	private static void renderAvalonAnimationItem(
			AbstractClientPlayer player,
			ItemStack stack,
			Object itemRenderer,
			ExternalPoseData extPose,
			VrmSkeletonInstance skeleton,
			float autoScale,
			float efScale,
			MultiBufferSource bufferSource,
			PoseStack poseStack,
			int packedLight,
			float partialTick
	) throws Exception {
		Object item = stack.getItem();
		boolean isAnimItem = avalonAnimItemClass != null && avalonSetUseAnimArmature != null
				&& avalonAnimItemClass.isInstance(item);
		if (isAnimItem) {
			avalonSetUseAnimArmature.invoke(item, player.getId(), true);
		}
		SavedJointOffset animSavedRight = null;
		SavedJointOffset animSavedLeft = null;
		try {
			Object animArmature = efGetArmature.invoke(extPose.efPatch);
			if (animArmature != null && animArmature != extPose.efArmature) {
				animSavedRight = applyTempArmatureHandOffsetOn(animArmature, extPose, skeleton, "Arm_R", "Hand_R", "Tool_R",
						HumanoidBone.RIGHT_HAND, stack, autoScale, efScale);
				animSavedLeft = applyTempArmatureHandOffsetOn(animArmature, extPose, skeleton, "Arm_L", "Hand_L", "Tool_L",
						HumanoidBone.LEFT_HAND, stack, autoScale, efScale);
			}
			Object[] animMats = animArmature != null ? (Object[]) efGetPoseMatrices.invoke(animArmature) : extPose.efLayerPoseMatrices;
			avalonRenderAnimItem.invoke(itemRenderer, extPose.efPatch, animMats, bufferSource,
					poseStack, packedLight, partialTick);
		} finally {
			restoreTempJointOffset(animSavedRight);
			restoreTempJointOffset(animSavedLeft);
			if (isAnimItem) {
				avalonSetUseAnimArmature.invoke(item, player.getId(), false);
			}
		}
	}

	private static SavedJointOffset applyTempArmatureHandOffset(
			ExternalPoseData extPose,
			VrmSkeletonInstance skeleton,
			String parentJointName,
			String handJointName,
			String toolJointName,
			HumanoidBone vrmHandBone,
			ItemStack itemStack,
			float autoScale,
			float efScale
	) {
		return applyTempArmatureHandOffsetOn(extPose.efArmature, extPose, skeleton, parentJointName,
				handJointName, toolJointName, vrmHandBone, itemStack, autoScale, efScale);
	}

	private static SavedJointOffset applyTempArmatureHandOffsetOn(
			Object targetArmature,
			ExternalPoseData extPose,
			VrmSkeletonInstance skeleton,
			String parentJointName,
			String handJointName,
			String toolJointName,
			HumanoidBone vrmHandBone,
			ItemStack itemStack,
			float autoScale,
			float efScale
	) {
		if (skeleton == null || targetArmature == null || efScale <= 1e-4f) {
			return null;
		}
		try {
			int vrmNode = skeleton.model.getHumanoidNode(vrmHandBone);
			if (vrmNode < 0) {
				return null;
			}
			Object handJoint = efSearchJointByName.invoke(targetArmature, handJointName);
			if (handJoint == null) {
				return null;
			}
			Object localMat = efJointGetLocalTransform.invoke(handJoint);
			if (localMat == null) {
				return null;
			}
			Matrix4f parentPosed = getJointMatrix(extPose.efArmature, extPose.efPosedMatrices, parentJointName);
			Matrix4f toolPosed = getJointMatrix(extPose.efArmature, extPose.efPosedMatrices, toolJointName);
			if (parentPosed == null || toolPosed == null) {
				return null;
			}

			float vrmToEf = autoScale / efScale;
			boolean isVrm1 = skeleton.model.version == VrmVersion.VRM_1_0;
			Vector3f efToolPos = toolPosed.getTranslation(new Vector3f());
			Vector3f vrmPalmPos = computeVrmTargetPos(skeleton, vrmHandBone, vrmNode, itemStack).mul(vrmToEf);
			if (isVrm1) {
				vrmPalmPos.x = -vrmPalmPos.x;
				vrmPalmPos.z = -vrmPalmPos.z;
			}
			Vector3f worldDelta = new Vector3f(vrmPalmPos).sub(efToolPos);
			Quaternionf parentRot = parentPosed.getUnnormalizedRotation(new Quaternionf()).normalize();
			Vector3f localDelta = parentRot.conjugate().transform(new Vector3f(worldDelta));

			float origX = efM30.getFloat(localMat);
			float origY = efM31.getFloat(localMat);
			float origZ = efM32.getFloat(localMat);
			efM30.setFloat(localMat, origX + localDelta.x);
			efM31.setFloat(localMat, origY + localDelta.y);
			efM32.setFloat(localMat, origZ + localDelta.z);
			return new SavedJointOffset(localMat, origX, origY, origZ);
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static void restoreTempJointOffset(SavedJointOffset saved) {
		if (saved == null) {
			return;
		}
		try {
			efM30.setFloat(saved.localMat, saved.origX);
			efM31.setFloat(saved.localMat, saved.origY);
			efM32.setFloat(saved.localMat, saved.origZ);
		} catch (Throwable ignored) {
		}
	}

	private static Object buildSnappedPoseMatrices(
			VrmSkeletonInstance skeleton,
			ExternalPoseData extPose,
			ItemStack mainHand,
			ItemStack offHand,
			float autoScale,
			float efScale
	) throws Exception {
		int len = extPose.efLayerPoseMatrices.length;
		Object snappedArr = Array.newInstance(efOpenMatClass, len);
		for (int i = 0; i < len; i++) {
			Array.set(snappedArr, i, extPose.efLayerPoseMatrices[i]);
		}
		if (skeleton == null || efScale <= 1e-4f) {
			return snappedArr;
		}
		float vrmToEf = autoScale / efScale;
		boolean isVrm1 = skeleton.model.version == VrmVersion.VRM_1_0;
		ItemStack leftStack = (offHand != null && !offHand.isEmpty()) ? offHand : mainHand;

		snapJointInArray(snappedArr, extPose, skeleton, "Tool_R", HumanoidBone.RIGHT_HAND, mainHand, vrmToEf, isVrm1);
		snapJointInArray(snappedArr, extPose, skeleton, "Hand_R", HumanoidBone.RIGHT_HAND, mainHand, vrmToEf, isVrm1);
		snapJointInArray(snappedArr, extPose, skeleton, "Tool_L", HumanoidBone.LEFT_HAND, leftStack, vrmToEf, isVrm1);
		snapJointInArray(snappedArr, extPose, skeleton, "Hand_L", HumanoidBone.LEFT_HAND, leftStack, vrmToEf, isVrm1);
		snapJointInArray(snappedArr, extPose, skeleton, "Chest", HumanoidBone.CHEST, null, vrmToEf, isVrm1);
		snapJointInArray(snappedArr, extPose, skeleton, "Torso", HumanoidBone.SPINE, null, vrmToEf, isVrm1);
		snapJointInArray(snappedArr, extPose, skeleton, "Root", HumanoidBone.HIPS, null, vrmToEf, isVrm1);
		return snappedArr;
	}

	private static void snapJointInArray(
			Object snappedArr,
			ExternalPoseData extPose,
			VrmSkeletonInstance skeleton,
			String jointName,
			HumanoidBone vrmBone,
			ItemStack itemStack,
			float vrmToEf,
			boolean isVrm1
	) throws Exception {
		int vrmNode = skeleton.model.getHumanoidNode(vrmBone);
		if (vrmNode < 0) {
			return;
		}
		Object joint = efSearchJointByName.invoke(extPose.efArmature, jointName);
		if (joint == null) {
			return;
		}
		int id = (int) efJointGetId.invoke(joint);
		if (id < 0 || id >= extPose.efLayerPoseMatrices.length || id >= extPose.efPosedMatrices.length) {
			return;
		}
		Object origLayerMat = extPose.efLayerPoseMatrices[id];
		Object origPosedMat = extPose.efPosedMatrices[id];
		if (origLayerMat == null || origPosedMat == null) {
			return;
		}
		Matrix4f posedMat = (Matrix4f) efExportToMojangMatrix.invoke(null, origPosedMat);
		Vector3f efPos = posedMat.getTranslation(new Vector3f());
		Vector3f vrmPos = computeVrmTargetPos(skeleton, vrmBone, vrmNode, itemStack).mul(vrmToEf);
		if (isVrm1) {
			vrmPos.x = -vrmPos.x;
			vrmPos.z = -vrmPos.z;
		}
		float dx = vrmPos.x - efPos.x;
		float dy = vrmPos.y - efPos.y;
		float dz = vrmPos.z - efPos.z;

		Object cloned = efOpenMatCopyCtor.newInstance(origLayerMat);
		efM30.setFloat(cloned, efM30.getFloat(cloned) + dx);
		efM31.setFloat(cloned, efM31.getFloat(cloned) + dy);
		efM32.setFloat(cloned, efM32.getFloat(cloned) + dz);
		Array.set(snappedArr, id, cloned);
	}

	/**
	 * VRM hand bone pivots sit at the wrist; target the curled finger grip center (middle-finger intermediate
	 * phalanx, or ~10.5cm past the wrist along the forearm-to-hand axis) plus 3cm inward into the palm.
	 */
	private static Vector3f computeVrmTargetPos(
			VrmSkeletonInstance skeleton,
			HumanoidBone vrmBone,
			int vrmNode,
			ItemStack itemStack
	) {
		Vector3f base = skeleton.worldMatrices[vrmNode].getTranslation(new Vector3f());
		if (vrmBone != HumanoidBone.RIGHT_HAND && vrmBone != HumanoidBone.LEFT_HAND) {
			return base;
		}
		boolean isRight = (vrmBone == HumanoidBone.RIGHT_HAND);
		Vector3f gripPos;
		int interNode = skeleton.model.getHumanoidNode(
				isRight ? HumanoidBone.RIGHT_MIDDLE_INTERMEDIATE : HumanoidBone.LEFT_MIDDLE_INTERMEDIATE
		);
		int knuckleNode = skeleton.model.getHumanoidNode(
				isRight ? HumanoidBone.RIGHT_MIDDLE_PROXIMAL : HumanoidBone.LEFT_MIDDLE_PROXIMAL
		);
		if (interNode >= 0) {
			gripPos = skeleton.worldMatrices[interNode].getTranslation(new Vector3f());
		} else if (knuckleNode >= 0) {
			Vector3f knuckle = skeleton.worldMatrices[knuckleNode].getTranslation(new Vector3f());
			Vector3f dir = new Vector3f(knuckle).sub(base);
			gripPos = new Vector3f(knuckle).add(dir.mul(0.65f));
		} else {
			int lowerArmNode = skeleton.model.getHumanoidNode(
					isRight ? HumanoidBone.RIGHT_LOWER_ARM : HumanoidBone.LEFT_LOWER_ARM
			);
			if (lowerArmNode >= 0) {
				Vector3f elbow = skeleton.worldMatrices[lowerArmNode].getTranslation(new Vector3f());
				Vector3f dir = new Vector3f(base).sub(elbow);
				if (dir.lengthSquared() > 1e-6f) {
					dir.normalize().mul(0.105f);
					base.add(dir);
				}
			}
			gripPos = base;
		}

		VrmClientConfig.ItemGripOffset custom = VrmClientConfig.get().resolveItemGripOffset(itemStack);
		float axisOffset = 0.028f + (custom != null ? custom.axisFor(isRight) : 0.0f);
		float palmOffset = 0.03f + (custom != null ? custom.palmFor(isRight) : 0.0f);
		float sideOffset = custom != null ? custom.sideFor(isRight) : 0.0f;

		// Offset Tool_R/Tool_L along the wrist -> finger axis
		Vector3f handAxis = new Vector3f(gripPos).sub(base);
		if (handAxis.lengthSquared() > 1e-6f) {
			handAxis.normalize();
			gripPos.fma(axisOffset, handAxis);
		}

		// Shift inward into the palm interior (rest-pose -Y palm normal) and optionally laterally (rest-pose -Z)
		Quaternionf curRot = skeleton.worldMatrices[vrmNode].getUnnormalizedRotation(new Quaternionf()).normalize();
		Quaternionf deltaRot = curRot.mul(new Quaternionf(skeleton.restWorldRotations[vrmNode]).conjugate()).normalize();
		Vector3f inwardPalm = deltaRot.transform(new Vector3f(0.0f, -palmOffset, 0.0f));
		gripPos.add(inwardPalm);
		if (Math.abs(sideOffset) > 1e-5f) {
			boolean isVrm1 = skeleton.model.version == VrmVersion.VRM_1_0;
			float zSign = isVrm1 ? 1.0f : -1.0f;
			Vector3f lateral = deltaRot.transform(new Vector3f(0.0f, 0.0f, sideOffset * zSign));
			gripPos.add(lateral);
		}
		return gripPos;
	}

	private static void initEpicFight() {
		if (epicFightChecked) {
			return;
		}
		epicFightChecked = true;
		try {
			Class<?> capsClass = Class.forName("yesman.epicfight.world.capabilities.EpicFightCapabilities");
			Class<?> clientPatchClass = Class.forName("yesman.epicfight.client.world.capabilites.entitypatch.player.AbstractClientPlayerPatch");
			Class<?> livingPatchClass = Class.forName("yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch");
			Class<?> animatorClass = Class.forName("yesman.epicfight.api.animation.Animator");
			Class<?> poseClass = Class.forName("yesman.epicfight.api.animation.Pose");
			Class<?> armatureClass = Class.forName("yesman.epicfight.api.model.Armature");
			Class<?> jointClass = Class.forName("yesman.epicfight.api.animation.Joint");
			Class<?> openMatClass = Class.forName("yesman.epicfight.api.utils.math.OpenMatrix4f");
			Class<?> openMatArrayClass = Class.forName("[Lyesman.epicfight.api.utils.math.OpenMatrix4f;");
			Class<?> clientEngineClass = Class.forName("yesman.epicfight.client.ClientEngine");
			Class<?> renderEngineClass = Class.forName("yesman.epicfight.client.events.engine.RenderEngine");
			Class<?> renderItemBaseClass = Class.forName("yesman.epicfight.client.renderer.patched.item.RenderItemBase");

			efOpenMatClass = openMatClass;
			efOpenMatCopyCtor = openMatClass.getConstructor(openMatClass);
			efM30 = openMatClass.getField("m30");
			efM31 = openMatClass.getField("m31");
			efM32 = openMatClass.getField("m32");

			efGetPlayerPatch = capsClass.getMethod("getPlayerPatch", Player.class);
			efOverrideRender = clientPatchClass.getMethod("overrideRender");
			efGetAccurateYRot = clientPatchClass.getMethod("getAccurateYRot", float.class);
			efGetArmature = livingPatchClass.getMethod("getArmature");
			efGetAnimator = livingPatchClass.getMethod("getAnimator");
			efIsOffhandItemValid = livingPatchClass.getMethod("isOffhandItemValid");
			efGetPose = animatorClass.getMethod("getPose", float.class);
			efSetPose = armatureClass.getMethod("setPose", poseClass);
			efGetPoseMatrices = armatureClass.getMethod("getPoseMatrices");
			efGetPoseAsTransformMatrix = armatureClass.getMethod("getPoseAsTransformMatrix", poseClass, boolean.class);
			efSearchJointByName = armatureClass.getMethod("searchJointByName", String.class);
			efJointGetId = jointClass.getMethod("getId");
			efJointGetLocalTransform = jointClass.getMethod("getLocalTransform");
			efExportToMojangMatrix = openMatClass.getMethod("exportToMojangMatrix", openMatClass);
			efClientEngineGetInstance = clientEngineClass.getMethod("getInstance");
			efRenderEngineField = clientEngineClass.getField("renderEngine");
			efGetItemRenderer = renderEngineClass.getMethod("getItemRenderer", ItemStack.class);
			efRenderItemInHand = renderItemBaseClass.getMethod(
					"renderItemInHand",
					ItemStack.class,
					livingPatchClass,
					InteractionHand.class,
					openMatArrayClass,
					MultiBufferSource.class,
					PoseStack.class,
					int.class,
					float.class
			);

			// Optional Avalon/EFN RenderMeshItem hook so skinned dual-swords & katanas use our per-joint snapped matrices
			try {
				Class<?> skinnedMeshClass = Class.forName("yesman.epicfight.api.client.model.SkinnedMesh");
				Class<?> assetAccessorClass = Class.forName("yesman.epicfight.api.asset.AssetAccessor");
				efSkinnedMeshDraw = skinnedMeshClass.getMethod(
						"draw",
						PoseStack.class,
						MultiBufferSource.class,
						RenderType.class,
						int.class,
						float.class,
						float.class,
						float.class,
						float.class,
						int.class,
						armatureClass,
						openMatArrayClass
				);
				efAssetAccessorGet = assetAccessorClass.getMethod("get");
				avalonRenderMeshItemClass = Class.forName("com.merlin204.avalon.entity.client.renderer.patch.item.RenderMeshItem");
				try {
					avalonAnimItemClass = Class.forName("com.merlin204.avalon.item.animationitem.IAvalonAnimationItem");
				} catch (Throwable ignored) {
					avalonAnimItemClass = null;
				}
				avalonMeshMainField = avalonRenderMeshItemClass.getDeclaredField("mesh_main");
				avalonMeshMainField.setAccessible(true);
				avalonMeshOffField = avalonRenderMeshItemClass.getDeclaredField("mesh_off");
				avalonMeshOffField.setAccessible(true);
				avalonTextureField = avalonRenderMeshItemClass.getDeclaredField("texture");
				avalonTextureField.setAccessible(true);
				avalonTextureLField = avalonRenderMeshItemClass.getDeclaredField("texture_l");
				avalonTextureLField.setAccessible(true);
			} catch (Throwable ignored) {
				avalonRenderMeshItemClass = null;
			}

			// Optional Avalon AbstractRenderAnimationItem hook (e.g. EFN Thornwheel, Broadblade)
			// whose renderItemInHand() is a no-op because Avalon normally invokes renderAnimationItem() from a layer.
			try {
				avalonAbstractAnimRendererClass = Class.forName(
						"com.merlin204.avalon.entity.client.renderer.patch.item.AbstractRenderAnimationItem"
				);
				avalonRenderAnimItem = avalonAbstractAnimRendererClass.getMethod(
						"renderAnimationItem",
						livingPatchClass,
						openMatArrayClass,
						MultiBufferSource.class,
						PoseStack.class,
						int.class,
						float.class
				);
				if (avalonAnimItemClass != null) {
					avalonSetUseAnimArmature = avalonAnimItemClass.getMethod("setUseAnimationArmature", int.class, boolean.class);
				}
			} catch (Throwable ignored) {
				avalonAbstractAnimRendererClass = null;
				avalonRenderAnimItem = null;
				avalonSetUseAnimArmature = null;
			}

			epicFightAvailable = true;
			VrmCraftMod.LOGGER.info("VRMCraft: Epic Fight animation bridge enabled");
		} catch (Throwable ignored) {
			epicFightAvailable = false;
		}
	}

	private static ExternalPoseData tryExtractEpicFight(AbstractClientPlayer player, float partialTick) {
		initEpicFight();
		if (!epicFightAvailable) {
			return null;
		}
		try {
			Object patch = efGetPlayerPatch.invoke(null, player);
			if (patch == null) {
				return null;
			}
			boolean override = Boolean.TRUE.equals(efOverrideRender.invoke(patch));
			if (!override) {
				return null;
			}
			// Ensure Avalon IAvalonAnimationItem returns the base biped armature for body pose extraction
			ItemStack mainStack = player.getMainHandItem();
			if (avalonAnimItemClass != null && avalonSetUseAnimArmature != null
					&& !mainStack.isEmpty() && avalonAnimItemClass.isInstance(mainStack.getItem())) {
				avalonSetUseAnimArmature.invoke(mainStack.getItem(), player.getId(), false);
			}
			Object armature = efGetArmature.invoke(patch);
			Object animator = efGetAnimator.invoke(patch);
			if (armature == null || animator == null) {
				return null;
			}
			Object pose = efGetPose.invoke(animator, partialTick);
			if (pose == null) {
				return null;
			}
			efSetPose.invoke(armature, pose);
			Object[] layerMats = (Object[]) efGetPoseMatrices.invoke(armature);
			Object[] posedMats = (Object[]) efGetPoseAsTransformMatrix.invoke(armature, pose, false);
			Object[] openMats = (Object[]) efGetPoseAsTransformMatrix.invoke(armature, pose, true);
			if (openMats == null || openMats.length == 0) {
				return null;
			}

			ExternalPoseData out = new ExternalPoseData();
			out.armsRestPoseDown = true;
			out.efPatch = patch;
			out.efArmature = armature;
			out.efPose = pose;
			out.efLayerPoseMatrices = layerMats;
			out.efPosedMatrices = posedMats;

			Matrix4f posedToolR = getJointMatrix(armature, posedMats, "Tool_R");
			Matrix4f posedToolL = getJointMatrix(armature, posedMats, "Tool_L");
			Matrix4f posedChest = getJointMatrix(armature, posedMats, "Chest");
			if (posedToolR != null && posedToolL != null) {
				posedToolR.getTranslation(out.efRightToolPos);
				posedToolL.getTranslation(out.efLeftToolPos);
				if (posedChest != null) {
					posedChest.getTranslation(out.efChestPos);
				} else {
					out.efChestPos.set(0.0f, 1.114f, 0.0f);
				}
				out.hasEfHandPositions = true;
			}

			Object yRotObj = efGetAccurateYRot.invoke(patch, partialTick);
			if (yRotObj instanceof Float f && Float.isFinite(f)) {
				out.hasCustomBodyYaw = true;
				out.customBodyYawDeg = f;
			}

			Matrix4f rootMat = getJointMatrix(armature, openMats, "Root");
			if (rootMat != null) {
				Quaternionf q = new Quaternionf();
				rootMat.getUnnormalizedRotation(q).normalize();
				out.worldDeltaRotations.put(HumanoidBone.HIPS, q);

				// M_skin = M_posed * M_bind^-1 has translation (P_posed - R * P_bind), which spikes +2*P_bind.y
				// during 180-degree rolls. Recover true hip displacement: (M_skin * P_bind) - P_bind = P_posed - P_bind.
				Vector3f bindRootPos = getJointBindTranslation(armature, "Root");
				Vector3f posedRootPos = rootMat.transformPosition(new Vector3f(bindRootPos));
				out.rootTranslation.set(posedRootPos).sub(bindRootPos);
			}

			putJointRotation(armature, openMats, "Torso", HumanoidBone.SPINE, out);
			putJointRotation(armature, openMats, "Chest", HumanoidBone.CHEST, out);
			putJointRotation(armature, openMats, "Head", HumanoidBone.HEAD, out);

			putJointRotation(armature, openMats, "Shoulder_R", HumanoidBone.RIGHT_SHOULDER, out);
			putJointRotation(armature, openMats, "Arm_R", HumanoidBone.RIGHT_UPPER_ARM, out);
			Quaternionf handR = putJointRotation(armature, openMats, "Hand_R", HumanoidBone.RIGHT_LOWER_ARM, out);
			if (handR != null) {
				out.worldDeltaRotations.put(HumanoidBone.RIGHT_HAND, new Quaternionf(handR));
				Matrix4f toolRMat = getJointMatrix(armature, openMats, "Tool_R");
				if (toolRMat != null) {
					Quaternionf toolR = new Quaternionf();
					toolRMat.getUnnormalizedRotation(toolR).normalize();
					// Extra rotation of weapon socket relative to forearm
					out.rightToolExtraRot = new Quaternionf(toolR).mul(new Quaternionf(handR).conjugate()).normalize();
				}
			}

			putJointRotation(armature, openMats, "Shoulder_L", HumanoidBone.LEFT_SHOULDER, out);
			putJointRotation(armature, openMats, "Arm_L", HumanoidBone.LEFT_UPPER_ARM, out);
			Quaternionf handL = putJointRotation(armature, openMats, "Hand_L", HumanoidBone.LEFT_LOWER_ARM, out);
			if (handL != null) {
				out.worldDeltaRotations.put(HumanoidBone.LEFT_HAND, new Quaternionf(handL));
				Matrix4f toolLMat = getJointMatrix(armature, openMats, "Tool_L");
				if (toolLMat != null) {
					Quaternionf toolL = new Quaternionf();
					toolLMat.getUnnormalizedRotation(toolL).normalize();
					out.leftToolExtraRot = new Quaternionf(toolL).mul(new Quaternionf(handL).conjugate()).normalize();
				}
			}

			putJointRotation(armature, openMats, "Thigh_R", HumanoidBone.RIGHT_UPPER_LEG, out);
			putJointRotation(armature, openMats, "Leg_R", HumanoidBone.RIGHT_LOWER_LEG, out);
			putJointRotation(armature, openMats, "Thigh_L", HumanoidBone.LEFT_UPPER_LEG, out);
			putJointRotation(armature, openMats, "Leg_L", HumanoidBone.LEFT_LOWER_LEG, out);

			return out.worldDeltaRotations.isEmpty() ? null : out;
		} catch (Throwable t) {
			if (!warnedError) {
				warnedError = true;
				VrmCraftMod.LOGGER.warn("VRMCraft: Epic Fight pose extraction failed: {}", t.toString());
			}
			return null;
		}
	}

	private static Matrix4f getJointMatrix(Object armature, Object[] openMats, String jointName) throws Exception {
		Object joint = efSearchJointByName.invoke(armature, jointName);
		if (joint == null) {
			return null;
		}
		int id = (int) efJointGetId.invoke(joint);
		if (id < 0 || id >= openMats.length || openMats[id] == null) {
			return null;
		}
		return (Matrix4f) efExportToMojangMatrix.invoke(null, openMats[id]);
	}

	private static Vector3f getJointBindTranslation(Object armature, String jointName) throws Exception {
		Object joint = efSearchJointByName.invoke(armature, jointName);
		if (joint == null) {
			return new Vector3f(0.0f, 0.764f, 0.0f);
		}
		Object localMatObj = efJointGetLocalTransform.invoke(joint);
		if (localMatObj == null) {
			return new Vector3f(0.0f, 0.764f, 0.0f);
		}
		Matrix4f bindMat = (Matrix4f) efExportToMojangMatrix.invoke(null, localMatObj);
		return bindMat != null ? bindMat.getTranslation(new Vector3f()) : new Vector3f(0.0f, 0.764f, 0.0f);
	}

	private static Quaternionf putJointRotation(
			Object armature,
			Object[] openMats,
			String jointName,
			HumanoidBone bone,
			ExternalPoseData out
	) throws Exception {
		Matrix4f m = getJointMatrix(armature, openMats, jointName);
		if (m == null) {
			return null;
		}
		Quaternionf q = new Quaternionf();
		m.getUnnormalizedRotation(q).normalize();
		out.worldDeltaRotations.put(bone, q);
		return q;
	}

	private static void initPlayerAnimator() {
		if (playerAnimChecked) {
			return;
		}
		playerAnimChecked = true;
		try {
			paAnimatedPlayerClass = Class.forName("dev.kosmx.playerAnim.impl.IAnimatedPlayer");
			Class<?> animClass = Class.forName("dev.kosmx.playerAnim.api.layered.IAnimation");
			Class<?> transformTypeClass = Class.forName("dev.kosmx.playerAnim.api.TransformType");
			Class<?> vec3fClass = Class.forName("dev.kosmx.playerAnim.core.util.Vec3f");

			paGetAnimation = paAnimatedPlayerClass.getMethod("playerAnimator_getAnimation");
			paIsActive = animClass.getMethod("isActive");
			paGet3DTransform = animClass.getMethod("get3DTransform", String.class, transformTypeClass, float.class, vec3fClass);
			paTransformRotation = Enum.valueOf((Class<Enum>) transformTypeClass, "ROTATION");
			paTransformPosition = Enum.valueOf((Class<Enum>) transformTypeClass, "POSITION");
			paVec3fZero = vec3fClass.getField("ZERO").get(null);
			paVecGetX = vec3fClass.getMethod("getX");
			paVecGetY = vec3fClass.getMethod("getY");
			paVecGetZ = vec3fClass.getMethod("getZ");

			playerAnimAvailable = true;
			VrmCraftMod.LOGGER.info("VRMCraft: playerAnimator bridge enabled");
		} catch (Throwable ignored) {
			playerAnimAvailable = false;
		}
	}

	private static ExternalPoseData tryExtractPlayerAnimator(AbstractClientPlayer player, float partialTick) {
		initPlayerAnimator();
		if (!playerAnimAvailable || !paAnimatedPlayerClass.isInstance(player)) {
			return null;
		}
		try {
			Object anim = paGetAnimation.invoke(player);
			if (anim == null || !Boolean.TRUE.equals(paIsActive.invoke(anim))) {
				return null;
			}
			ExternalPoseData out = new ExternalPoseData();
			out.armsRestPoseDown = true;

			Vector3f bodyPos = readPaVec(anim, "body", paTransformPosition, partialTick);
			// Vanilla ModelPart position is in 1/16 blocks with Y down
			out.rootTranslation.set(-bodyPos.x / 16.0f, -bodyPos.y / 16.0f, bodyPos.z / 16.0f);

			Quaternionf qBody = paEulerToVrm0Quat(readPaVec(anim, "body", paTransformRotation, partialTick));
			Quaternionf qTorso = new Quaternionf(qBody).mul(paEulerToVrm0Quat(readPaVec(anim, "torso", paTransformRotation, partialTick))).normalize();
			Quaternionf qHead = new Quaternionf(qTorso).mul(paEulerToVrm0Quat(readPaVec(anim, "head", paTransformRotation, partialTick))).normalize();
			Quaternionf qRightArm = new Quaternionf(qTorso).mul(paEulerToVrm0Quat(readPaVec(anim, "rightArm", paTransformRotation, partialTick))).normalize();
			Quaternionf qLeftArm = new Quaternionf(qTorso).mul(paEulerToVrm0Quat(readPaVec(anim, "leftArm", paTransformRotation, partialTick))).normalize();
			Quaternionf qRightLeg = new Quaternionf(qBody).mul(paEulerToVrm0Quat(readPaVec(anim, "rightLeg", paTransformRotation, partialTick))).normalize();
			Quaternionf qLeftLeg = new Quaternionf(qBody).mul(paEulerToVrm0Quat(readPaVec(anim, "leftLeg", paTransformRotation, partialTick))).normalize();

			out.worldDeltaRotations.put(HumanoidBone.HIPS, qBody);
			out.worldDeltaRotations.put(HumanoidBone.SPINE, qTorso);
			out.worldDeltaRotations.put(HumanoidBone.CHEST, new Quaternionf(qTorso));
			out.worldDeltaRotations.put(HumanoidBone.HEAD, qHead);
			out.worldDeltaRotations.put(HumanoidBone.RIGHT_UPPER_ARM, qRightArm);
			out.worldDeltaRotations.put(HumanoidBone.RIGHT_LOWER_ARM, new Quaternionf(qRightArm));
			out.worldDeltaRotations.put(HumanoidBone.RIGHT_HAND, new Quaternionf(qRightArm));
			out.worldDeltaRotations.put(HumanoidBone.LEFT_UPPER_ARM, qLeftArm);
			out.worldDeltaRotations.put(HumanoidBone.LEFT_LOWER_ARM, new Quaternionf(qLeftArm));
			out.worldDeltaRotations.put(HumanoidBone.LEFT_HAND, new Quaternionf(qLeftArm));
			out.worldDeltaRotations.put(HumanoidBone.RIGHT_UPPER_LEG, qRightLeg);
			out.worldDeltaRotations.put(HumanoidBone.RIGHT_LOWER_LEG, new Quaternionf(qRightLeg));
			out.worldDeltaRotations.put(HumanoidBone.LEFT_UPPER_LEG, qLeftLeg);
			out.worldDeltaRotations.put(HumanoidBone.LEFT_LOWER_LEG, new Quaternionf(qLeftLeg));
			return out;
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static Vector3f readPaVec(Object anim, String part, Object type, float partialTick) throws Exception {
		Object v = paGet3DTransform.invoke(anim, part, type, partialTick, paVec3fZero);
		if (v == null) {
			return new Vector3f();
		}
		float x = ((Number) paVecGetX.invoke(v)).floatValue();
		float y = ((Number) paVecGetY.invoke(v)).floatValue();
		float z = ((Number) paVecGetZ.invoke(v)).floatValue();
		return new Vector3f(x, y, z);
	}

	private static Quaternionf paEulerToVrm0Quat(Vector3f euler) {
		// ModelPart uses ZYX Euler with +Y down; negative xRot raises arms forward (-Z), which is +X rot in VRM 0.x
		return new Quaternionf().rotationZYX(-euler.z, -euler.y, -euler.x).normalize();
	}
}
