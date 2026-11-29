package com.vrmcraft.client.gui;

import com.mojang.blaze3d.platform.Lighting;
import com.vrmcraft.animation.VrmSkeletonInstance;
import com.vrmcraft.client.config.VrmClientConfig;
import com.vrmcraft.client.render.VrmPlayerManager;
import com.vrmcraft.client.render.VrmRenderer;
import com.vrmcraft.vrm.VrmModelData;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * In-game VRM avatar selection, 3D preview, transform tuning, and feature configuration screen for Forge 1.20.1.
 */
public class VrmManagerScreen extends Screen {
	private final Screen parent;
	private List<String> availableFiles = new ArrayList<>();
	private int fileScrollOffset = 0;
	private int filesPerPage = 4;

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

	private VrmSkeletonInstance previewSkeleton;
	private String previewSha = "";

	public VrmManagerScreen(Screen parent) {
		super(Component.translatable("screen.vrmcraft.manager.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		this.availableFiles = VrmPlayerManager.listAvailableVrmFiles();
		rebuildWidgets();
	}

	private void computeLayout() {
		int margin = 12;
		int leftW = Math.min(142, Math.max(105, this.width / 4));
		int rightW = Math.min(196, Math.max(152, (int) (this.width * 0.36f)));
		this.previewLeft = margin + leftW + 8;
		this.previewRight = this.width - rightW - margin - 8;
		this.previewTop = 28;
		this.previewBottom = this.height - 32;
		int availH = Math.max(80, this.previewBottom - this.previewTop);
		this.filesPerPage = Math.max(2, (availH - 74) / 20);
	}

	@Override
	protected void rebuildWidgets() {
		this.clearWidgets();
		computeLayout();
		VrmClientConfig cfg = VrmClientConfig.get();

		int margin = 12;
		int leftW = this.previewLeft - margin - 8;
		int rightX = this.previewRight + 8;
		int rightW = this.width - rightX - margin;

		int listTop = 36;
		int rowStep = 20;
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
			Util.getPlatform().openFile(VrmPlayerManager.getVrmDirectory().toFile());
		}).bounds(margin, footerBase + 19, leftW, 18).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.reload"), btn -> {
			this.availableFiles = VrmPlayerManager.listAvailableVrmFiles();
			fileScrollOffset = 0;
			VrmPlayerManager.loadLocalSelectedModel();
			rebuildWidgets();
		}).bounds(margin, footerBase + 39, leftW, 18).build());

		int ry = this.previewTop;
		int btnH = 15;
		int rowGap = 16;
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
				btn -> this.minecraft.setScreen(new VrmExpressionScreen(this))
		).bounds(rightX, ry, colW, btnH).build());

		this.addRenderableWidget(Button.builder(
				toggleLabel("gui.vrmcraft.preview_elytra", cfg.previewElytra),
				btn -> {
					cfg.previewElytra = !cfg.previewElytra;
					cfg.save();
					btn.setMessage(toggleLabel("gui.vrmcraft.preview_elytra", cfg.previewElytra));
				}
		).bounds(rightX + colW + colGap, ry, colW, btnH).build());
		ry += rowGap;

		this.addRenderableWidget(Button.builder(
				toggleLabel("gui.vrmcraft.mc_lighting", cfg.useMinecraftLighting),
				btn -> {
					cfg.useMinecraftLighting = !cfg.useMinecraftLighting;
					cfg.save();
					btn.setMessage(toggleLabel("gui.vrmcraft.mc_lighting", cfg.useMinecraftLighting));
				}
		).bounds(rightX, ry, rightW, btnH).build());

		int bottomY = this.height - 25;
		int bW = 70;
		int bGap = 4;
		int bStartX = (this.width - (bW * 5 + bGap * 4)) / 2;
		this.addRenderableWidget(Button.builder(toggleLabel("gui.vrmcraft.mod_anim", cfg.useModAnimations), btn -> {
			cfg.useModAnimations = !cfg.useModAnimations;
			cfg.save();
			btn.setMessage(toggleLabel("gui.vrmcraft.mod_anim", cfg.useModAnimations));
		}).bounds(bStartX, bottomY, bW, 18).build());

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
		}).bounds(bStartX + bW + bGap, bottomY, bW, 18).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.fp_config"), btn ->
				this.minecraft.setScreen(new VrmFirstPersonScreen(this))
		).bounds(bStartX + (bW + bGap) * 2, bottomY, bW, 18).build());

		this.addRenderableWidget(Button.builder(Component.translatable("gui.vrmcraft.item_grip_config"), btn ->
				this.minecraft.setScreen(new VrmItemOffsetScreen(this))
		).bounds(bStartX + (bW + bGap) * 3, bottomY, bW, 18).build());

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, btn -> this.onClose())
				.bounds(bStartX + (bW + bGap) * 4, bottomY, bW, 18).build());
	}

	@Override
	public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
		this.renderBackground(guiGraphics);
		super.render(guiGraphics, mouseX, mouseY, partialTick);

		guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFFFFF);
		guiGraphics.drawString(this.font, Component.translatable("gui.vrmcraft.models_header"), 12, 24, 0xCCCCCC);

		if (previewRight - previewLeft > 50 && previewBottom - previewTop > 60) {
			guiGraphics.fill(previewLeft, previewTop, previewRight, previewBottom, 0x66000000);
			guiGraphics.renderOutline(previewLeft, previewTop, previewRight - previewLeft, previewBottom - previewTop, 0xFF555555);

			VrmModelData model = VrmPlayerManager.getLocalModel();
			if (model != null) {
				if (previewSkeleton == null || !model.sha256.equals(previewSha)) {
					previewSkeleton = new VrmSkeletonInstance(model);
					previewSha = model.sha256;
				}
				previewSkeleton.manualExpression = VrmClientConfig.get().activeExpression;
				previewSkeleton.autoBlinkEnabled = VrmClientConfig.get().autoBlinkEnabled;

				int cx = (previewLeft + previewRight) / 2;
				int bottomY = previewBottom - 26;
				float previewPixelsPerMeter = Math.min(previewBottom - previewTop - 42, previewRight - previewLeft - 20) * 0.45f * previewZoom;

				guiGraphics.enableScissor(previewLeft + 1, previewTop + 1, previewRight - 1, previewBottom - 1);
				guiGraphics.pose().pushPose();
				guiGraphics.pose().translate(cx + previewPanX, bottomY + previewPanY, 150.0f);
				guiGraphics.pose().scale(previewPixelsPerMeter, previewPixelsPerMeter, -previewPixelsPerMeter);
				guiGraphics.pose().mulPose(new Quaternionf().rotateZ((float) Math.PI));
				guiGraphics.flush();
				Lighting.setupForEntityInInventory();
				VrmRenderer.renderPreview(
						previewSkeleton,
						VrmClientConfig.get().scale,
						previewYaw,
						previewPitch,
						guiGraphics.pose(),
						guiGraphics.bufferSource()
				);
				guiGraphics.flush();
				Lighting.setupFor3DItems();
				guiGraphics.pose().popPose();
				guiGraphics.disableScissor();

				String info = model.title + " (" + model.version + ")";
				guiGraphics.drawCenteredString(this.font, info, cx, previewBottom - 22, 0xAADDFF);
				guiGraphics.drawCenteredString(this.font, Component.translatable("gui.vrmcraft.preview_hint"), cx, previewBottom - 11, 0x888888);
			} else if (availableFiles.isEmpty()) {
				int cx = (previewLeft + previewRight) / 2;
				int cy = (previewTop + previewBottom) / 2;
				guiGraphics.drawCenteredString(this.font, Component.translatable("gui.vrmcraft.no_models"), cx, cy - 8, 0xFFAA66);
				guiGraphics.drawCenteredString(this.font, Component.literal("vrm_models/"), cx, cy + 6, 0xAAAAAA);
			}
		}

		String err = VrmPlayerManager.getLastLoadError();
		if (err != null && !err.isEmpty()) {
			guiGraphics.drawCenteredString(this.font, err, this.width / 2, this.previewBottom - 12, 0xFF6666);
		}
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (mouseX >= previewLeft && mouseX <= previewRight && mouseY >= previewTop && mouseY <= previewBottom) {
			if (button == 0) {
				draggingPreview = true;
				return true;
			}
			if (button == 1 || button == 2) {
				panningPreview = true;
				return true;
			}
		}
		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
		if (draggingPreview && button == 0) {
			previewYaw += (float) dragX * 1.4f;
			previewPitch = Math.max(-75f, Math.min(75f, previewPitch - (float) dragY * 0.8f));
			return true;
		}
		if (panningPreview && (button == 1 || button == 2)) {
			previewPanX = Math.max(-160f, Math.min(160f, previewPanX + (float) dragX));
			previewPanY = Math.max(-160f, Math.min(160f, previewPanY + (float) dragY));
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
		if (mouseX >= previewLeft && mouseX <= previewRight && mouseY >= previewTop && mouseY <= previewBottom) {
			previewYaw = (previewYaw + (float) delta * 18.0f) % 360.0f;
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, delta);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		if (button == 0) {
			draggingPreview = false;
		}
		if (button == 1 || button == 2) {
			panningPreview = false;
		}
		return super.mouseReleased(mouseX, mouseY, button);
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}

	private static Component toggleLabel(String key, boolean val) {
		return Component.translatable(key, val ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
	}

	private static String trimName(String s, int maxLen) {
		if (s.length() <= maxLen) {
			return s;
		}
		return s.substring(0, Math.max(4, maxLen - 3)) + "...";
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
