package com.vrmcraft.client.gui;

import com.vrmcraft.client.config.VrmClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/**
 * Dedicated screen for fine-tuning 3rd-person held weapon grip offsets per item, per mod, or globally.
 * Leaves the left side unobstructed so the player can adjust sliders in real time in F5 3rd-person view.
 */
public class VrmItemOffsetScreen extends Screen {
	private enum Scope {
		ITEM,
		MOD,
		GLOBAL
	}

	private enum HandMode {
		BOTH,
		RIGHT,
		LEFT
	}

	private final Screen parent;
	private Scope scope = Scope.ITEM;
	private HandMode handMode = HandMode.BOTH;
	private int panelLeft;
	private int panelTop;
	private int panelWidth;

	public VrmItemOffsetScreen(Screen parent) {
		super(Component.translatable("screen.vrmcraft.item_grip.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		ItemStack held = getHeldStack();
		if (held.isEmpty()) {
			scope = Scope.GLOBAL;
		}
		rebuildWidgets();
	}

	private ItemStack getHeldStack() {
		if (this.minecraft == null || this.minecraft.player == null) {
			return ItemStack.EMPTY;
		}
		return this.minecraft.player.getMainHandItem();
	}

	private String activeKey(ItemStack held) {
		if (scope == Scope.ITEM) {
			String key = VrmClientConfig.itemGripKey(held);
			if (key != null) {
				return key;
			}
		} else if (scope == Scope.MOD) {
			String ns = VrmClientConfig.itemNamespace(held);
			if (ns != null) {
				return VrmClientConfig.modGripKey(ns);
			}
		}
		return VrmClientConfig.GLOBAL_GRIP_KEY;
	}

	private Component scopeLabel(ItemStack held) {
		if (scope == Scope.ITEM && !held.isEmpty()) {
			return Component.translatable("gui.vrmcraft.grip_scope_item");
		}
		if (scope == Scope.MOD && !held.isEmpty()) {
			String ns = VrmClientConfig.itemNamespace(held);
			return Component.translatable("gui.vrmcraft.grip_scope_mod", ns != null ? ns : "?");
		}
		return Component.translatable("gui.vrmcraft.grip_scope_global");
	}

	private Component handModeLabel() {
		return switch (handMode) {
			case BOTH -> Component.translatable("gui.vrmcraft.grip_hand_both");
			case RIGHT -> Component.translatable("gui.vrmcraft.grip_hand_right");
			case LEFT -> Component.translatable("gui.vrmcraft.grip_hand_left");
		};
	}

	@Override
	protected void rebuildWidgets() {
		this.clearWidgets();
		VrmClientConfig cfg = VrmClientConfig.get();
		ItemStack held = getHeldStack();
		if (held.isEmpty() && scope != Scope.GLOBAL) {
			scope = Scope.GLOBAL;
		}

		String key = activeKey(held);
		VrmClientConfig.ItemGripOffset existing = cfg.getGripOffsetExact(key);
		if (existing != null && existing.perHand && handMode == HandMode.BOTH) {
			handMode = HandMode.RIGHT;
		} else if ((existing == null || !existing.perHand) && handMode != HandMode.BOTH) {
			handMode = HandMode.BOTH;
		}
		boolean editingLeft = (handMode == HandMode.LEFT);
		float curAxis = existing != null ? existing.axisFor(!editingLeft) : 0.0f;
		float curPalm = existing != null ? existing.palmFor(!editingLeft) : 0.0f;
		float curSide = existing != null ? existing.sideFor(!editingLeft) : 0.0f;

		int margin = 14;
		this.panelWidth = Math.min(210, Math.max(170, (int) (this.width * 0.40f)));
		this.panelLeft = this.width - this.panelWidth - margin;
		this.panelTop = 34;

		int ry = this.panelTop + 34;
		int btnH = 18;
		int rowGap = 22;

		this.addRenderableWidget(Button.builder(scopeLabel(held), btn -> {
			if (held.isEmpty()) {
				scope = Scope.GLOBAL;
			} else {
				scope = switch (scope) {
					case ITEM -> Scope.MOD;
					case MOD -> Scope.GLOBAL;
					case GLOBAL -> Scope.ITEM;
				};
			}
			handMode = HandMode.BOTH;
			rebuildWidgets();
		}).bounds(panelLeft, ry, panelWidth, btnH).build());
		ry += rowGap;

		this.addRenderableWidget(Button.builder(handModeLabel(), btn -> {
			VrmClientConfig.ItemGripOffset off = cfg.getOrCreateGripOffset(key);
			if (handMode == HandMode.BOTH) {
				if (!off.perHand) {
					off.perHand = true;
					off.leftAxis = off.axis;
					off.leftPalm = off.palm;
					off.leftSide = off.side;
				}
				handMode = HandMode.RIGHT;
			} else if (handMode == HandMode.RIGHT) {
				off.perHand = true;
				handMode = HandMode.LEFT;
			} else {
				off.perHand = false;
				if (off.isZero()) {
					cfg.clearGripOffset(key);
				}
				handMode = HandMode.BOTH;
			}
			cfg.save();
			rebuildWidgets();
		}).bounds(panelLeft, ry, panelWidth, btnH).build());
		ry += rowGap + 4;

		this.addRenderableWidget(new CmSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.grip_axis", -0.20f, 0.20f, curAxis, val -> {
			VrmClientConfig.ItemGripOffset off = cfg.getOrCreateGripOffset(key);
			if (handMode == HandMode.LEFT) {
				off.perHand = true;
				off.leftAxis = val;
			} else {
				off.axis = val;
			}
			if (off.isZero()) {
				cfg.clearGripOffset(key);
			}
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new CmSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.grip_palm", -0.20f, 0.20f, curPalm, val -> {
			VrmClientConfig.ItemGripOffset off = cfg.getOrCreateGripOffset(key);
			if (handMode == HandMode.LEFT) {
				off.perHand = true;
				off.leftPalm = val;
			} else {
				off.palm = val;
			}
			if (off.isZero()) {
				cfg.clearGripOffset(key);
			}
			cfg.save();
		}));
		ry += rowGap;

		this.addRenderableWidget(new CmSlider(panelLeft, ry, panelWidth, btnH, "gui.vrmcraft.grip_side", -0.20f, 0.20f, curSide, val -> {
			VrmClientConfig.ItemGripOffset off = cfg.getOrCreateGripOffset(key);
			if (handMode == HandMode.LEFT) {
				off.perHand = true;
				off.leftSide = val;
			} else {
				off.side = val;
			}
			if (off.isZero()) {
				cfg.clearGripOffset(key);
			}
			cfg.save();
		}));
		ry += rowGap + 6;

		int halfW = (panelWidth - 4) / 2;
		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.grip_reset"), btn -> {
			cfg.clearGripOffset(key);
			cfg.save();
			handMode = HandMode.BOTH;
			rebuildWidgets();
		}).bounds(panelLeft, ry, halfW, btnH).build());

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, btn -> this.onClose())
				.bounds(panelLeft + halfW + 4, ry, halfW, btnH).build());
	}

	@Override
	public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
		// Draw a semi-transparent panel only on the right side so the 3D player stays clearly visible on the left
		int boxTop = panelTop - 6;
		int boxBottom = panelTop + 200;
		guiGraphics.fill(panelLeft - 8, boxTop, panelLeft + panelWidth + 8, boxBottom, 0xAA101018);
		guiGraphics.renderOutline(panelLeft - 8, boxTop, panelWidth + 16, boxBottom - boxTop, 0xFF555566);

		super.render(guiGraphics, mouseX, mouseY, partialTick);

		guiGraphics.drawCenteredString(this.font, this.title, panelLeft + panelWidth / 2, panelTop - 20, 0xFFFFFF);

		ItemStack held = getHeldStack();
		if (!held.isEmpty()) {
			String id = VrmClientConfig.itemGripKey(held);
			guiGraphics.drawString(this.font, held.getHoverName(), panelLeft, panelTop, 0xFFE680);
			if (id != null) {
				guiGraphics.drawString(this.font, id, panelLeft, panelTop + 12, 0xAAAAAA);
			}
		} else {
			guiGraphics.drawString(this.font, Component.translatable("gui.vrmcraft.grip_no_item"), panelLeft, panelTop + 4, 0xFFAA88);
		}

		guiGraphics.drawString(this.font, Component.translatable("gui.vrmcraft.grip_hint"), 14, this.height - 18, 0xCCCCCC);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		VrmClientConfig.get().save();
		if (this.minecraft != null) {
			this.minecraft.setScreen(parent);
		}
	}

	@FunctionalInterface
	private interface FloatConsumer {
		void accept(float value);
	}

	private static final class CmSlider extends AbstractSliderButton {
		private final String key;
		private final float min;
		private final float max;
		private final FloatConsumer onChange;

		CmSlider(int x, int y, int width, int height, String key, float min, float max, float initial, FloatConsumer onChange) {
			super(x, y, width, height, Component.empty(), clamp01((initial - min) / (max - min)));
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
			float cm = currentValue() * 100.0f;
			this.setMessage(Component.translatable(key, String.format(Locale.ROOT, "%+.1fcm", cm)));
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
