package com.vrmcraft.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.render.VrmPlayerManager;
import com.vrmcraft.client.render.VrmRenderStateExt;
import com.vrmcraft.client.render.VrmRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.WingsLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
	@Inject(
			method = "render(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
			at = @At(
					value = "INVOKE",
					target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V",
					ordinal = 1
			)
	)
	private void vrmcraft$renderVrmPlayer(
			LivingEntityRenderState state,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight,
			CallbackInfo ci
	) {
		if ((Object) this instanceof PlayerRenderer && state instanceof PlayerRenderState playerState) {
			VrmRenderer.renderPlayerVrm(playerState, poseStack, bufferSource, packedLight);
		}
	}

	@Inject(
			method = "getRenderType(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;ZZZ)Lnet/minecraft/client/renderer/RenderType;",
			at = @At("HEAD"),
			cancellable = true
	)
	private void vrmcraft$suppressVanillaPlayerModel(
			LivingEntityRenderState state,
			boolean bodyVisible,
			boolean translucent,
			boolean glowing,
			CallbackInfoReturnable<RenderType> cir
	) {
		if ((Object) this instanceof PlayerRenderer && state instanceof PlayerRenderState playerState && VrmRenderer.isVrmActiveFor(playerState)) {
			cir.setReturnValue(null);
		}
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	@WrapOperation(
			method = "render(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V"
			)
	)
	private void vrmcraft$filterVrmPlayerLayers(
			RenderLayer layer,
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			int packedLight,
			EntityRenderState state,
			float yRot,
			float xRot,
			Operation<Void> original
	) {
		if ((Object) this instanceof PlayerRenderer && state instanceof PlayerRenderState playerState && VrmRenderer.isVrmActiveFor(playerState)) {
			if (layer instanceof PlayerItemInHandLayer<?, ?>) {
				return;
			}
			if (VrmClientConfig.get().hideVanillaArmor && !(layer instanceof WingsLayer<?, ?>)) {
				return;
			}
			if (layer instanceof WingsLayer<?, ?> && playerState instanceof VrmRenderStateExt ext) {
				VrmPlayerManager.PlayerVrmEntry entry = VrmPlayerManager.getRenderEntry(ext.vrmcraft$getPlayerUuid());
				if (entry != null) {
					float es = entry.syncState.elytraScale();
					poseStack.pushPose();
					// Layer space has Y inverted (-1,-1,1): negative Y moves up, positive Z moves back
					poseStack.translate(0.0f, -entry.syncState.elytraOffsetY(), entry.syncState.elytraOffsetZ());
					poseStack.scale(es, es, es);
					original.call(layer, poseStack, bufferSource, packedLight, state, yRot, xRot);
					poseStack.popPose();
					return;
				}
			}
		}
		original.call(layer, poseStack, bufferSource, packedLight, state, yRot, xRot);
	}
}
