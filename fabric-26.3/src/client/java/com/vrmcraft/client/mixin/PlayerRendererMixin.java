package com.vrmcraft.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vrmcraft.client.compat.TaczCompatBridge;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.render.VrmPlayerManager;
import com.vrmcraft.client.render.VrmRenderStateExt;
import com.vrmcraft.client.render.VrmRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AvatarRenderer.class)
public class PlayerRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void vrmcraft$extractPlayerUuid(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
		if (avatar instanceof AbstractClientPlayer player && state instanceof VrmRenderStateExt ext) {
			ext.vrmcraft$setPlayerUuid(player.getUUID());
			Minecraft mc = Minecraft.getInstance();
			boolean isFp = mc.getCameraEntity() == player && mc.options.getCameraType().isFirstPerson() && mc.gui.screen() == null;
			ext.vrmcraft$setFirstPersonCamera(isFp);
			ext.vrmcraft$setSprinting(player.isSprinting());
			ext.vrmcraft$setOnGround(player.onGround() || player.onClimbable());
			ext.vrmcraft$setVerticalVelocity((float) player.getDeltaMovement().y);
			ext.vrmcraft$setCreativeFlying(player.getAbilities().flying);
			boolean mainRight = player.getMainArm() == HumanoidArm.RIGHT;
			ext.vrmcraft$setRightHandStack(mainRight ? player.getMainHandItem() : player.getOffhandItem());
			ext.vrmcraft$setLeftHandStack(mainRight ? player.getOffhandItem() : player.getMainHandItem());
			TaczCompatBridge.extractToRenderState(player, ext);
		}
	}

	@Inject(method = "shouldRenderLayers(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)Z", at = @At("HEAD"), cancellable = true)
	private void vrmcraft$filterVanillaLayers(AvatarRenderState state, CallbackInfoReturnable<Boolean> cir) {
		if (VrmRenderer.isVrmActiveFor(state) && VrmClientConfig.get().hideVanillaArmor) {
			if (state.chestEquipment.isEmpty()) {
				cir.setReturnValue(false);
			}
		}
	}

	@Inject(method = "submitNameDisplay(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At("HEAD"))
	private void vrmcraft$adjustNameTagHeight(AvatarRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState cameraState, CallbackInfo ci) {
		if (state instanceof VrmRenderStateExt ext) {
			VrmPlayerManager.PlayerVrmEntry entry = VrmPlayerManager.getRenderEntry(ext.vrmcraft$getPlayerUuid());
			if (entry != null) {
				float extraY = (entry.syncState.scale() - 1.0f) * 1.75f + entry.syncState.offsetY();
				if (Math.abs(extraY) > 0.01f) {
					poseStack.translate(0.0f, extraY, 0.0f);
				}
			}
		}
	}

	@Inject(method = "renderRightHand", at = @At("HEAD"), cancellable = true)
	private void vrmcraft$renderVrmRightHand(PoseStack poseStack, SubmitNodeCollector collector, int light, Identifier texture, boolean sleeve, CallbackInfo ci) {
		if (VrmRenderer.renderFirstPersonArm(true, poseStack, collector, light)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderLeftHand", at = @At("HEAD"), cancellable = true)
	private void vrmcraft$renderVrmLeftHand(PoseStack poseStack, SubmitNodeCollector collector, int light, Identifier texture, boolean sleeve, CallbackInfo ci) {
		if (VrmRenderer.renderFirstPersonArm(false, poseStack, collector, light)) {
			ci.cancel();
		}
	}
}
