package com.vrmcraft.client.gui;

import com.mojang.blaze3d.platform.Lighting;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.render.VrmRenderer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Dedicated screen for tuning first-person VRM hand scale, position, and rotation with a live 3D preview.
 */
public class VrmFirstPersonScreen extends Screen {
	private final Screen parent;
	private int previewLeft;
	private int previewRight;
	private int previewTop;
	private int previewBottom;

	public VrmFirstPersonScreen(Screen parent) {
		super(Component.translatable("screen.vrmcraft.first_person.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		rebuildWidgets();
	}

	@Override
	protected void rebuildWidgets() {
		this.clearWidgets();
		VrmClientConfig cfg = VrmClientConfig.get();

		int margin = 14;
		int rightW = Math.min(198, Math.max(156, (int) (this.width * 0.38f)));
		int rightX = this.width - rightW - margin;

		this.previewLeft = margin;
		this.previewRight = rightX - 10;
		this.previewTop = 30;
		this.previewBottom = this.height - 32;

		int ry = this.previewTop;
		int btnH = 17;
		int rowGap = 19;
		int colGap = 4;
		int colW = (rightW - colGap) / 2;

		this.addRenderableWidget(Button.builder(
				Component.translatable("gui.vrmcraft.first_person_arm",
						cfg.firstPersonArmEnabled ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF),
				btn -> {
					cfg.firstPersonArmEnabled = !cfg.firstPersonArmEnabled;
					cfg.save();
					btn.setMessage(Component.translatable("gui.vrmcraft.first_person_arm",
							cfg.firstPersonArmEnabled ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF));
				}
		).bounds(rightX, ry, rightW, btnH).build());
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.fp_scale", 0.5f, 3.0f, cfg.fpArmScale, val -> {
			cfg.fpArmScale = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.fp_pos_x", -1.0f, 1.0f, cfg.fpArmOffsetX, val -> {
			cfg.fpArmOffsetX = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.fp_pos_y", -1.0f, 1.0f, cfg.fpArmOffsetY, val -> {
			cfg.fpArmOffsetY = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.fp_pos_z", -1.0f, 1.0f, cfg.fpArmOffsetZ, val -> {
			cfg.fpArmOffsetZ = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, rightW, btnH, "gui.vrmcraft.fp_rot_x", -60.0f, 60.0f, cfg.fpArmRotX, val -> {
			cfg.fpArmRotX = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(rightX, ry, colW, btnH, "gui.vrmcraft.fp_rot_y", -60.0f, 60.0f, cfg.fpArmRotY, val -> {
			cfg.fpArmRotY = val;
			cfg.save();
		}));
		this.addRenderableWidget(new FloatSlider(rightX + colW + colGap, ry, colW, btnH, "gui.vrmcraft.fp_rot_z", -90.0f, 90.0f, cfg.fpArmRotZ, val -> {
			cfg.fpArmRotZ = val;
			cfg.save();
		}));
		ry += rowGap + 2;

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.fp_preset_1"), btn -> {
			cfg.fpArmScale = 2.0f;
			cfg.fpArmOffsetX = -0.5f;
			cfg.fpArmOffsetY = -0.5f;
			cfg.fpArmOffsetZ = 0.5f;
			cfg.fpArmRotX = -8.10f;
			cfg.fpArmRotY = 32.96f;
			cfg.fpArmRotZ = -21.11f;
			cfg.save();
			rebuildWidgets();
		}).bounds(rightX, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.fp_preset_2"), btn -> {
			cfg.fpArmScale = 2.0f;
			cfg.fpArmOffsetX = -0.42f;
			cfg.fpArmOffsetY = -1.0f;
			cfg.fpArmOffsetZ = 0.22f;
			cfg.fpArmRotX = -16.84f;
			cfg.fpArmRotY = 11.91f;
			cfg.fpArmRotZ = -4.38f;
			cfg.save();
			rebuildWidgets();
		}).bounds(rightX + colW + colGap, ry, colW, btnH).build());

		int bottomY = this.height - 25;
		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.reset_transform"), btn -> {
			cfg.fpArmScale = 2.0f;
			cfg.fpArmOffsetX = -0.5f;
			cfg.fpArmOffsetY = -0.5f;
			cfg.fpArmOffsetZ = 0.5f;
			cfg.fpArmRotX = -8.10f;
			cfg.fpArmRotY = 32.96f;
			cfg.fpArmRotZ = -21.11f;
			cfg.save();
			rebuildWidgets();
		}).bounds(this.width / 2 - 104, bottomY, 100, 18).build());

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, btn -> this.onClose())
				.bounds(this.width / 2 + 4, bottomY, 100, 18).build());
	}

	@Override
	public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
		this.renderBackground(guiGraphics);
		super.render(guiGraphics, mouseX, mouseY, partialTick);

		guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFFFFF);

		int pw = previewRight - previewLeft;
		int ph = previewBottom - previewTop;
		if (pw > 60 && ph > 60) {
			guiGraphics.fill(previewLeft, previewTop, previewRight, previewBottom, 0x66000000);
			guiGraphics.renderOutline(previewLeft, previewTop, pw, ph, 0xFF555555);

			int midX = (previewLeft + previewRight) / 2;
			int midY = (previewTop + previewBottom) / 2;
			guiGraphics.hLine(midX - 5, midX + 5, midY, 0x88FFFFFF);
			guiGraphics.vLine(midX, midY - 5, midY + 5, 0x88FFFFFF);

			if (VrmClientConfig.get().firstPersonArmEnabled) {
				guiGraphics.enableScissor(previewLeft + 1, previewTop + 1, previewRight - 1, previewBottom - 1);
				guiGraphics.pose().pushPose();
				guiGraphics.pose().translate(midX, midY, 180.0f);
				float viewScale = Math.min(pw * 0.42f, ph * 0.52f);
				guiGraphics.pose().scale(viewScale, -viewScale, viewScale);
				guiGraphics.flush();
				Lighting.setupForEntityInInventory();
				VrmRenderer.renderFirstPersonPreview(guiGraphics.pose(), guiGraphics.bufferSource());
				guiGraphics.flush();
				Lighting.setupFor3DItems();
				guiGraphics.pose().popPose();
				guiGraphics.disableScissor();
			}
		}
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}

	private static final class FloatSlider extends AbstractSliderButton {
		private final String key;
		private final float min;
		private final float max;
		private final java.util.function.Consumer<Float> onChange;

		FloatSlider(int x, int y, int w, int h, String key, float min, float max, float current, java.util.function.Consumer<Float> onChange) {
			super(x, y, w, h, Component.empty(), (current - min) / (max - min));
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
			this.setMessage(Component.translatable(key, String.format("%.2f", currentValue())));
		}

		@Override
		protected void applyValue() {
			onChange.accept(currentValue());
		}
	}
}
