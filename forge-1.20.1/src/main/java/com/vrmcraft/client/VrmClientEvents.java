package com.vrmcraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.vrmcraft.VrmCraftMod;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.gui.VrmExpressionScreen;
import com.vrmcraft.client.gui.VrmManagerScreen;
import com.vrmcraft.client.render.VrmPlayerManager;
import com.vrmcraft.client.render.VrmRenderer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Registers Forge 1.20.1 client keybindings, world join/leave hooks, player VRM rendering, and first-person arm rendering.
 */
public final class VrmClientEvents {
	public static KeyMapping openManagerKey;
	public static KeyMapping expressionMenuKey;
	private static KeyMapping registerOpenManager;
	private static KeyMapping registerExpressionMenu;

	private VrmClientEvents() {
	}

	@Mod.EventBusSubscriber(modid = VrmCraftMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
	public static final class ModBusEvents {
		@SubscribeEvent
		public static void onClientSetup(FMLClientSetupEvent event) {
			event.enqueueWork(() -> {
				VrmClientConfig.get();
				VrmPlayerManager.getVrmDirectory();
				VrmPlayerManager.loadLocalSelectedModel();
			});
		}

		@SubscribeEvent
		public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
			registerOpenManager = new KeyMapping(
					"key.vrmcraft.open_manager",
					KeyConflictContext.IN_GAME,
					InputConstants.Type.KEYSYM,
					GLFW.GLFW_KEY_V,
					"category.vrmcraft"
			);
			registerExpressionMenu = new KeyMapping(
					"key.vrmcraft.open_expressions",
					KeyConflictContext.IN_GAME,
					InputConstants.Type.KEYSYM,
					GLFW.GLFW_KEY_B,
					"category.vrmcraft"
			);
			openManagerKey = registerOpenManager;
			expressionMenuKey = registerExpressionMenu;
			event.register(registerOpenManager);
			event.register(registerExpressionMenu);
		}
	}

	@Mod.EventBusSubscriber(modid = VrmCraftMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
	public static final class ForgeBusEvents {
		@SubscribeEvent
		public static void onClientTick(TickEvent.ClientTickEvent event) {
			if (event.phase != TickEvent.Phase.END) {
				return;
			}
			Minecraft mc = Minecraft.getInstance();
			if (openManagerKey != null) {
				while (openManagerKey.consumeClick()) {
					mc.setScreen(new VrmManagerScreen(mc.screen));
				}
			}
			if (expressionMenuKey != null) {
				while (expressionMenuKey.consumeClick()) {
					mc.setScreen(new VrmExpressionScreen(mc.screen));
				}
			}
		}

		@SubscribeEvent
		public static void onClientLogin(ClientPlayerNetworkEvent.LoggingIn event) {
			VrmPlayerManager.syncLocalStateToServer();
		}

		@SubscribeEvent
		public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
			VrmPlayerManager.onDisconnect();
		}

		@SubscribeEvent(priority = EventPriority.HIGH)
		public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
			if (!(event.getEntity() instanceof AbstractClientPlayer player)) {
				return;
			}
			if (VrmRenderer.renderPlayerVrm(
					player,
					event.getPartialTick(),
					event.getPoseStack(),
					event.getMultiBufferSource(),
					event.getPackedLight()
			)) {
				event.setCanceled(true);
			}
		}

		@SubscribeEvent
		public static void onRenderHand(RenderHandEvent event) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.player == null || mc.player.isScoping()) {
				return;
			}
			if (event.getHand() != InteractionHand.MAIN_HAND || !event.getItemStack().isEmpty()) {
				return;
			}
			boolean isRight = mc.player.getMainArm() == HumanoidArm.RIGHT;
			if (VrmRenderer.renderFirstPersonArmFromEvent(
					isRight,
					event.getEquipProgress(),
					event.getSwingProgress(),
					event.getPoseStack(),
					event.getMultiBufferSource(),
					event.getPackedLight()
			)) {
				event.setCanceled(true);
			}
		}
	}
}
