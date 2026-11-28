package com.vrmcraft.client.gui;

import com.vrmcraft.client.config.VrmClientConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Dedicated screen for tuning first-person VRM hand scale, position, and rotation.
 * Leaves the left side unobstructed so the player can see their live first-person hand while adjusting sliders.
 */
public class VrmFirstPersonScreen extends Screen {
	private final Screen parent;
	private int panelLeft;
	private int panelTop;
	private int panelWidth;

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
		this.panelWidth = Math.min(204, Math.max(164, (int) (this.width * 0.38f)));
		this.panelLeft = this.width - this.panelWidth - margin;
		this.panelTop = 30;

		int ry = this.panelTop;
		int btnH = 17;
		int rowGap = 19;
		int colGap = 4;
		int colW = (panelWidth - colGap) / 2;

		this.addRenderableWidget(Button.builder(
				Component.translatable("gui.vrmcraft.first_person_arm",
						cfg.firstPersonArmEnabled ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF),
				btn -> {
					cfg.firstPersonArmEnabled = !cfg.firstPersonArmEnabled;
					cfg.save();
					btn.setMessage(Component.translatable("gui.vrmcraft.first_person_arm",
							cfg.firstPersonArmEnabled ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF));
				}
		).bounds(panelLeft, ry, panelWidth, btnH).build());
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.fp_scale", 0.5f, 3.0f, cfg.fpArmScale, val -> {
			cfg.fpArmScale = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.fp_pos_x", -1.0f, 1.0f, cfg.fpArmOffsetX, val -> {
			cfg.fpArmOffsetX = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.fp_pos_y", -1.0f, 1.0f, cfg.fpArmOffsetY, val -> {
			cfg.fpArmOffsetY = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.fp_pos_z", -1.0f, 1.0f, cfg.fpArmOffsetZ, val -> {
			cfg.fpArmOffsetZ = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.fp_rot_x", -60.0f, 60.0f, cfg.fpArmRotX, val -> {
			cfg.fpArmRotX = val;
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new FloatSlider(panelLeft, ry, colW, btnH, "gui.vrmcraft.fp_rot_y", -60.0f, 60.0f, cfg.fpArmRotY, val -> {
			cfg.fpArmRotY = val;
			cfg.save();
		}));
		this.addRenderableWidget(new FloatSlider(panelLeft + colW + colGap, ry, colW, btnH, "gui.vrmcraft.fp_rot_z", -90.0f, 90.0f, cfg.fpArmRotZ, val -> {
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
		}).bounds(panelLeft, ry, colW, btnH).build());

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
		}).bounds(panelLeft + colW + colGap, ry, colW, btnH).build());
		ry += rowGap + 4;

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
		}).bounds(panelLeft, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, btn -> this.onClose())
				.bounds(panelLeft + colW + colGap, ry, colW, btnH).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
		int boxTop = panelTop - 6;
		int boxBottom = panelTop + 196;
		guiGraphics.fill(panelLeft - 8, boxTop, panelLeft + panelWidth + 8, boxBottom, 0xAA101018);
		guiGraphics.outline(panelLeft - 8, boxTop, panelWidth + 16, boxBottom - boxTop, 0xFF555566);

		super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
		guiGraphics.centeredText(this.font, this.title, panelLeft + panelWidth / 2, panelTop - 18, 0xFFFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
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
