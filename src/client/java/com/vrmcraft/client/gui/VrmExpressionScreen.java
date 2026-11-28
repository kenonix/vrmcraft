package com.vrmcraft.client.gui;

import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.render.VrmPlayerManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Quick-select expression picker screen (opened with the expression hotkey or from VRM Manager).
 */
public class VrmExpressionScreen extends Screen {
	private final Screen parent;

	public VrmExpressionScreen(Screen parent) {
		super(Component.translatable("screen.vrmcraft.expressions.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		VrmClientConfig cfg = VrmClientConfig.get();
		Set<String> exprSet = new LinkedHashSet<>();
		exprSet.add("neutral");
		exprSet.add("happy");
		exprSet.add("angry");
		exprSet.add("sad");
		exprSet.add("relaxed");
		exprSet.add("surprised");
		exprSet.addAll(VrmPlayerManager.getAvailableExpressionNames());

		List<String> list = new ArrayList<>(exprSet);
		int cols = 3;
		int btnW = 100;
		int btnH = 22;
		int gap = 6;
		int startX = (this.width - (cols * btnW + (cols - 1) * gap)) / 2;
		int startY = 42;

		for (int i = 0; i < list.size(); i++) {
			String expr = list.get(i);
			int row = i / cols;
			int col = i % cols;
			int x = startX + col * (btnW + gap);
			int y = startY + row * (btnH + gap);
			if (y > this.height - 56) {
				break;
			}
			boolean active = expr.equalsIgnoreCase(cfg.activeExpression);
			String label = (active ? "* " : "") + expr;
			this.addRenderableWidget(Button.builder(Component.literal(label), btn -> {
				cfg.activeExpression = expr;
				cfg.save();
				VrmPlayerManager.syncLocalStateToServer();
				this.onClose();
			}).bounds(x, y, btnW, btnH).build());
		}

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, btn -> this.onClose())
				.bounds(this.width / 2 - 50, this.height - 30, 100, 20).build());
	}

	@Override
	public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
		this.renderBackground(guiGraphics, mouseX, mouseY, partialTick);
		super.render(guiGraphics, mouseX, mouseY, partialTick);
		guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, 16, 0xFFFFFF);
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}
}
