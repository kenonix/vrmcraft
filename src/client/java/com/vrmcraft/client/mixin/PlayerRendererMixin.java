package com.vrmcraft.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.render.VrmPlayerManager;
import com.vrmcraft.client.render.VrmRenderStateExt;
import com.vrmcraft.client.render.VrmRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerRenderer.class)
public class PlayerRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;F)V", at = @At("TAIL"))
	private void vrmcraft$extractPlayerUuid(AbstractClientPlayer player, PlayerRenderState state, float partialTick, CallbackInfo ci) {
		if (state instanceof VrmRenderStateExt ext) {
			ext.vrmcraft$setPlayerUuid(player.getUUID());
			Minecraft mc = Minecraft.getInstance();
			boolean isFp = mc.getCameraEntity() == player && mc.options.getCameraType().isFirstPerson();
			ext.vrmcraft$setFirstPersonCamera(isFp);
			ext.vrmcraft$setSprinting(player.isSprinting());
			ext.vrmcraft$setOnGround(player.onGround() || player.onClimbable());
			ext.vrmcraft$setVerticalVelocity((float) player.getDeltaMovementLerped(partialTick).y);
			ext.vrmcraft$setCreativeFlying(player.getAbilities().flying);
		}
	}

	@Inject(method = "shouldRenderLayers(Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;)Z", at = @At("HEAD"), cancellable = true)
	private void vrmcraft$filterVanillaLayers(PlayerRenderState state, CallbackInfoReturnable<Boolean> cir) {
		if (VrmRenderer.isVrmActiveFor(state) && VrmClientConfig.get().hideVanillaArmor) {
			// Keep layers enabled only when player has elytra wings equipped; LivingEntityRendererMixin filters out armor/items
			if (state.chestEquipment.isEmpty()) {
				cir.setReturnValue(false);
			}
		}
	}

	@Inject(method = "renderNameTag(Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"))
	private void vrmcraft$adjustNameTagHeight(PlayerRenderState state, Component component, PoseStack poseStack, MultiBufferSource bufferSource, int light, CallbackInfo ci) {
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
	private void vrmcraft$renderVrmRightHand(PoseStack poseStack, MultiBufferSource bufferSource, int light, ResourceLocation texture, boolean sleeve, CallbackInfo ci) {
		if (VrmRenderer.renderFirstPersonArm(true, poseStack, bufferSource, light)) {
			ci.cancel();
		}
	}

	@Inject(method = "renderLeftHand", at = @At("HEAD"), cancellable = true)
	private void vrmcraft$renderVrmLeftHand(PoseStack poseStack, MultiBufferSource bufferSource, int light, ResourceLocation texture, boolean sleeve, CallbackInfo ci) {
		if (VrmRenderer.renderFirstPersonArm(false, poseStack, bufferSource, light)) {
			ci.cancel();
		}
	}
}
