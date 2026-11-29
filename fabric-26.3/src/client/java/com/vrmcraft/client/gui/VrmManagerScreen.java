package com.vrmcraft.client.gui;

import com.mojang.blaze3d.Blaze3D;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.render.VrmPlayerManager;
import com.vrmcraft.client.render.VrmRenderStateExt;
import com.vrmcraft.vrm.VrmModelData;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-game VRM Avatar Manager GUI: model browser, live 3D preview (drag to rotate, scroll to zoom),
 * scale/offset sliders, physics/expression/armor/multiplayer toggles.
 */
public class VrmManagerScreen extends Screen {
	private final Screen parent;
	private List<String> availableFiles = new ArrayList<>();
	private int fileScrollOffset = 0;

	private float previewYaw = 0.0f;
	private float previewPitch = 0.0f;
	private float previewZoom = 1.0f;
	private float previewPanX = 0.0f;
	private float previewPanY = 0.0f;
	private boolean draggingPreview = false;
	private boolean panningPreview = false;

	private int previewLeft;
	private int previewRight;
	private int previewTop;
	private int previewBottom;

	public VrmManagerScreen(Screen parent) {
		super(Component.translatable("screen.vrmcraft.manager.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		this.availableFiles = VrmPlayerManager.listAvailableVrmFiles();
		rebuildWidgets();
	}

	@Override
	protected void rebuildWidgets() {
		this.clearWidgets();
		VrmClientConfig cfg = VrmClientConfig.get();

		int margin = 12;
		int leftW = Math.min(148, Math.max(110, (int) (this.width * 0.25f)));
		int rightW = Math.min(182, Math.max(146, (int) (this.width * 0.34f)));
		int rightX = this.width - rightW - margin;

		this.previewLeft = margin + leftW + 8;
		this.previewRight = rightX - 8;
		this.previewTop = 30;
		this.previewBottom = this.height - 32;

		int listTop = 36;
		int listBottom = this.previewBottom - 62;
		int rowStep = 20;
		int filesPerPage = Math.max(1, (listBottom - listTop) / rowStep);
		int maxIdx = Math.min(availableFiles.size(), fileScrollOffset + filesPerPage);

		for (int i = fileScrollOffset; i < maxIdx; i++) {
			String fileName = availableFiles.get(i);
			boolean selected = fileName.equals(cfg.selectedVrmFile);
			String label = (selected ? "> " : "") + trimName(fileName, Math.max(12, leftW / 7));
			int rowY = listTop + (i - fileScrollOffset) * rowStep;
			this.addRenderableWidget(Button.builder(Component.literal(label), btn -> {
				cfg.selectedVrmFile = fileName;
				cfg.save();
				VrmPlayerManager.loadLocalSelectedModel();
				rebuildWidgets();
			}).bounds(margin, rowY, leftW, 18).build());
		}

		int footerBase = this.previewBottom - 58;
		int halfLeftW = (leftW - 4) / 2;
		this.addRenderableWidget(Button.builder(Component.literal("<"), btn -> {
			if (fileScrollOffset > 0) {
				fileScrollOffset = Math.max(0, fileScrollOffset - filesPerPage);
				rebuildWidgets();
			}
		}).bounds(margin, footerBase, halfLeftW, 16).build());
		this.addRenderableWidget(Button.builder(Component.literal(">"), btn -> {
			if (fileScrollOffset + filesPerPage < availableFiles.size()) {
				fileScrollOffset += filesPerPage;
				rebuildWidgets();
			}
		}).bounds(margin + halfLeftW + 4, footerBase, halfLeftW, 16).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.open_folder"), btn -> {
			Blaze3D.openPath(VrmPlayerManager.getVrmDirectory());
		}).bounds(margin, footerBase + 19, leftW, 18).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.reload"), btn -> {
			this.availableFiles = VrmPlayerManager.listAvailableVrmFiles();
			fileScrollOffset = 0;
			VrmPlayerManager.loadLocalSelectedModel();
			rebuildWidgets();
		}).bounds(margin, footerBase + 39, leftW, 18).build());

		int ry = this.previewTop;
		int btnH = 16;
		int rowGap = 17;
		int colGap = 4;
		int colW = (rightW - colGap) / 2;

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.enabled", cfg.enabled), btn -> {
			cfg.enabled = !cfg.enabled;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
			btn.setMessage(toggleLabel("gui.vrmcraft.enabled", cfg.enabled));
		}).bounds(rightX, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.spring_bone", cfg.springBoneEnabled), btn -> {
			cfg.springBoneEnabled = !cfg.springBoneEnabled;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
			btn.setMessage(toggleLabel("gui.vrmcraft.spring_bone", cfg.springBoneEnabled));
		}).bounds(rightX + colW + colGap, ry, colW, btnH).build());
		ry += rowGap;

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.lock_front_hair", cfg.lockFrontHair), btn -> {
			cfg.lockFrontHair = !cfg.lockFrontHair;
			cfg.save();
			btn.setMessage(toggleLabel("gui.vrmcraft.lock_front_hair", cfg.lockFrontHair));
		}).bounds(rightX, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.hair_body_collision", cfg.hairBodyCollision), btn -> {
			cfg.hairBodyCollision = !cfg.hairBodyCollision;
			cfg.save();
			btn.setMessage(toggleLabel("gui.vrmcraft.hair_body_collision", cfg.hairBodyCollision));
		}).bounds(rightX + colW + colGap, ry, colW, btnH).build());
		ry += rowGap;

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.auto_blink", cfg.autoBlinkEnabled), btn -> {
			cfg.autoBlinkEnabled = !cfg.autoBlinkEnabled;
			cfg.save();
			btn.setMessage(toggleLabel("gui.vrmcraft.auto_blink", cfg.autoBlinkEnabled));
		}).bounds(rightX, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.first_person_arm", cfg.firstPersonArmEnabled), btn -> {
			cfg.firstPersonArmEnabled = !cfg.firstPersonArmEnabled;
			cfg.save();
			btn.setMessage(toggleLabel("gui.vrmcraft.first_person_arm", cfg.firstPersonArmEnabled));
		}).bounds(rightX + colW + colGap, ry, colW, btnH).build());
		ry += rowGap;

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.hide_armor", cfg.hideVanillaArmor), btn -> {
			cfg.hideVanillaArmor = !cfg.hideVanillaArmor;
			cfg.save();
			btn.setMessage(toggleLabel("gui.vrmcraft.hide_armor", cfg.hideVanillaArmor));
		}).bounds(rightX, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.sync_mp", cfg.syncMultiplayer), btn -> {
			cfg.syncMultiplayer = !cfg.syncMultiplayer;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
			btn.setMessage(toggleLabel("gui.vrmcraft.sync_mp", cfg.syncMultiplayer));
		}).bounds(rightX + colW + colGap, ry, colW, btnH).build());
		ry += rowGap + 2;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.scale", 0.3f, 2.5f, cfg.scale, val -> {
			cfg.scale = val;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, colW, btnH, "gui.vrmcraft.offset_y", -1.0f, 1.0f, cfg.offsetY, val -> {
			cfg.offsetY = val;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
		}));
		this.addRenderableWidget(new FloatSlider(rightX + colW + colGap, ry, colW, btnH, "gui.vrmcraft.offset_z", -1.0f, 1.0f, cfg.offsetZ, val -> {
			cfg.offsetZ = val;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.sit_offset_y", -0.6f, 0.6f, cfg.sitOffsetY, val -> {
			cfg.sitOffsetY = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.elytra_scale", 0.3f, 1.5f, cfg.elytraScale, val -> {
			cfg.elytraScale = val;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, colW, btnH, "gui.vrmcraft.elytra_y", -0.8f, 0.8f, cfg.elytraOffsetY, val -> {
			cfg.elytraOffsetY = val;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
		}));
		this.addRenderableWidget(new FloatSlider(rightX + colW + colGap, ry, colW, btnH, "gui.vrmcraft.elytra_z", -0.5f, 0.5f, cfg.elytraOffsetZ, val -> {
			cfg.elytraOffsetZ = val;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
		}));
		ry += rowGap + 2;

		this.addRenderableWidget(Button.builder(
				Component.translatable("gui.vrmcraft.expressions", cfg.activeExpression),
				btn -> this.minecraft.gui.setScreen(new VrmExpressionScreen(this))
		).bounds(rightX, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(
				toggleLabel("gui.vrmcraft.mc_lighting", cfg.useMinecraftLighting),
				btn -> {
					cfg.useMinecraftLighting = !cfg.useMinecraftLighting;
					cfg.save();
					btn.setMessage(toggleLabel("gui.vrmcraft.mc_lighting", cfg.useMinecraftLighting));
				}
		).bounds(rightX + colW + colGap, ry, colW, btnH).build());

		int bottomY = this.height - 25;
		int bW = 80;
		int bGap = 5;
		int bStartX = (this.width - (bW * 4 + bGap * 3)) / 2;
		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.reset_transform"), btn -> {
			cfg.scale = 1.0f;
			cfg.elytraScale = 1.0f;
			cfg.elytraOffsetY = 0.0f;
			cfg.elytraOffsetZ = 0.0f;
			cfg.offsetX = 0.0f;
			cfg.offsetY = 0.0f;
			cfg.offsetZ = 0.0f;
			cfg.sitOffsetY = 0.0f;
			previewYaw = 0.0f;
			previewPitch = 0.0f;
			previewZoom = 1.0f;
			previewPanX = 0.0f;
			previewPanY = 0.0f;
			cfg.save();
			VrmPlayerManager.syncLocalStateToServer();
			rebuildWidgets();
		}).bounds(bStartX, bottomY, bW, 18).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.fp_config"), btn ->
				this.minecraft.gui.setScreen(new VrmFirstPersonScreen(this))
		).bounds(bStartX + bW + bGap, bottomY, bW, 18).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.item_grip_config"), btn ->
				this.minecraft.gui.setScreen(new VrmItemOffsetScreen(this))
		).bounds(bStartX + (bW + bGap) * 2, bottomY, bW, 18).build());

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, btn -> this.onClose())
				.bounds(bStartX + (bW + bGap) * 3, bottomY, bW, 18).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);

		guiGraphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);
		guiGraphics.text(this.font, Component.translatable("gui.vrmcraft.models_header"), 12, 24, 0xFFCCCCCC);

		if (previewRight - previewLeft > 50 && previewBottom - previewTop > 60) {
			guiGraphics.fill(previewLeft, previewTop, previewRight, previewBottom, 0x66000000);
			guiGraphics.outline(previewLeft, previewTop, previewRight - previewLeft, previewBottom - previewTop, 0xFF555555);

			VrmModelData model = VrmPlayerManager.getLocalModel();
			int cx = (previewLeft + previewRight) / 2;
			if (model != null && this.minecraft != null && this.minecraft.player != null) {
				renderPlayerEntityPreview(guiGraphics);
				String info = model.title + " (" + model.version + ")";
				guiGraphics.centeredText(this.font, info, cx, previewBottom - 22, 0xFFAADDFF);
				guiGraphics.centeredText(this.font, Component.translatable("gui.vrmcraft.preview_hint"), cx, previewBottom - 11, 0xFF888888);
			} else if (availableFiles.isEmpty()) {
				int cy = (previewTop + previewBottom) / 2;
				guiGraphics.centeredText(this.font, Component.translatable("gui.vrmcraft.no_models"), cx, cy - 8, 0xFFFFAA66);
				guiGraphics.centeredText(this.font, Component.literal("vrm_models/"), cx, cy + 6, 0xFFAAAAAA);
			}
		}

		String err = VrmPlayerManager.getLastLoadError();
		if (err != null && !err.isEmpty()) {
			guiGraphics.centeredText(this.font, err, this.width / 2, this.previewBottom - 12, 0xFFFF6666);
		}
	}

	private float getPreviewScale() {
		return Math.max(10.0f, Math.min(previewBottom - previewTop - 48, previewRight - previewLeft - 20) * 0.42f * previewZoom);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private void renderPlayerEntityPreview(GuiGraphicsExtractor guiGraphics) {
		if (this.minecraft == null || this.minecraft.player == null) {
			return;
		}
		EntityRenderDispatcher dispatcher = this.minecraft.getEntityRenderDispatcher();
		EntityRenderer renderer = dispatcher.getRenderer(this.minecraft.player);
		EntityRenderState renderState = renderer.createRenderState(this.minecraft.player, 1.0f);
		renderState.lightCoords = 0x00F000F0;
		if (renderState instanceof LivingEntityRenderState living) {
			// Normalize yaw/pitch so the preview always opens facing straight toward the viewer
			living.bodyRot = 180.0f;
			living.yRot = 0.0f;
			living.xRot = 0.0f;
		}
		if (renderState instanceof VrmRenderStateExt ext) {
			// Always show full head in the manager preview even when opened from 1st-person camera
			ext.vrmcraft$setFirstPersonCamera(false);
		}

		float scale = getPreviewScale();
		Quaternionf rotation = new Quaternionf()
				.rotateZ((float) Math.PI)
				.rotateX((float) Math.toRadians(previewPitch))
				.rotateY((float) Math.toRadians(previewYaw));
		Vector3f translation = new Vector3f(previewPanX, 0.9f + previewPanY, 0.0f);
		guiGraphics.entity(renderState, scale, translation, rotation, null, previewLeft + 1, previewTop + 1, previewRight - 1, previewBottom - 26);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		boolean inPreview = event.x() >= previewLeft && event.x() <= previewRight
				&& event.y() >= previewTop && event.y() <= previewBottom;
		if (inPreview) {
			if (doubleClick && event.button() == 0) {
				previewYaw = 0.0f;
				previewPitch = 0.0f;
				previewZoom = 1.0f;
				previewPanX = 0.0f;
				previewPanY = 0.0f;
				draggingPreview = false;
				panningPreview = false;
				return true;
			}
			if (event.button() == 0) {
				draggingPreview = true;
				return true;
			}
			if (event.button() == 1 || event.button() == 2) {
				panningPreview = true;
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (draggingPreview && event.button() == 0) {
			previewYaw += (float) dragX * 1.4f;
			previewPitch = Math.max(-75f, Math.min(75f, previewPitch - (float) dragY * 0.8f));
			return true;
		}
		if (panningPreview && (event.button() == 1 || event.button() == 2)) {
			float scale = getPreviewScale();
			previewPanX = Math.max(-1.8f, Math.min(1.8f, previewPanX + (float) dragX / scale));
			previewPanY = Math.max(-1.8f, Math.min(1.8f, previewPanY + (float) dragY / scale));
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (mouseX >= previewLeft && mouseX <= previewRight && mouseY >= previewTop && mouseY <= previewBottom) {
			float delta = (float) (scrollY != 0.0 ? scrollY : scrollX);
			previewYaw = (previewYaw + delta * 18.0f) % 360.0f;
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == 0) {
			draggingPreview = false;
		}
		if (event.button() == 1 || event.button() == 2) {
			panningPreview = false;
		}
		return super.mouseReleased(event);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	private static Component toggleLabel(String key, boolean enabled) {
		return Component.translatable(key, enabled ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
	}

	private static String trimName(String s, int max) {
		return s.length() <= max ? s : s.substring(0, max - 2) + "..";
	}

	private static final class FloatSlider extends AbstractSliderButton {
		private final String key;
		private final float min;
		private final float max;
		private final java.util.function.Consumer<Float> onChange;

		FloatSlider(int x, int y, int w, int h, String key, float min, float max, float current, java.util.function.Consumer<Float> onChange) {
			super(x, y, w, h, Component.empty(), clamp01((current - min) / (max - min)));
			this.key = key;
			this.min = min;
			this.max = max;
			this.onChange = onChange;
			updateMessage();
		}

		private float currentValue() {
			return min + (float) this.value * (max - min);
		}

		@Override
		protected void updateMessage() {
			this.setMessage(Component.translatable(key, String.format(Locale.ROOT, "%.2f", currentValue())));
		}

		@Override
		protected void applyValue() {
			onChange.accept(currentValue());
		}

		private static double clamp01(double v) {
			return Math.max(0.0, Math.min(1.0, v));
		}
	}
}
