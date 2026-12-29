package com.grabatool.gui;

import com.grabatool.ThinModeController;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import org.jspecify.annotations.Nullable;

public final class StripTransition {
	private static final double DURATION_MS = 300.0;
	private static final int SIDEBAR_COLOR = 0xFF000000;
	private static final float STRIP_HOTBAR_WIDTH = 244.0F;

	private static float progress;
	private static long lastFrameNanos;

	record StripMetrics(int physW, int physH, int physThinW, int guiScale, float stripLeftGui, float stripWGui) {
	}

	private StripTransition() {
	}

	static @Nullable StripMetrics computeStripMetrics(@Nullable Minecraft minecraft) {
		if (minecraft == null) {
			return null;
		}
		Window window = minecraft.getWindow();
		int physW = window.getWidth();
		int physH = window.getHeight();
		if (physW <= 0 || physH <= 0) {
			return null;
		}
		int physThinW = Math.round(physH * ThinModeHud.THIN_ASPECT);
		if (physThinW >= physW) {
			return null;
		}
		int guiScale = Math.max(1, window.getGuiScale());
		float stripLeftGui = ((physW - physThinW) * 0.5F) / (float) guiScale;
		float stripWGui = (float) physThinW / (float) guiScale;
		return new StripMetrics(physW, physH, physThinW, guiScale, stripLeftGui, stripWGui);
	}

	public static void snapOff() {
		progress = 0.0F;
		lastFrameNanos = 0L;
	}

	public static boolean isSettled() {
		return progress >= 0.999F;
	}

	public static boolean isTransitionVisible() {
		return easedProgress() > 0.0005F;
	}

	public static boolean isThinVisualActive(@Nullable Minecraft minecraft) {
		return ThinModeHud.shouldRenderThinLayout(minecraft) || isTransitionVisible();
	}

	public static void update(@Nullable Minecraft minecraft) {
		if (!ThinModeController.isThinEnvironmentValid(minecraft)) {
			snapOff();
			ThinModeController.syncThinCulling(minecraft);
			return;
		}

		boolean targetActive = ThinModeHud.shouldRenderThinLayout(minecraft);
		long now = System.nanoTime();
		if (lastFrameNanos == 0L) {
			lastFrameNanos = now;
		}
		double dtMs = Math.clamp((now - lastFrameNanos) / 1_000_000.0, 0.0, 50.0);
		lastFrameNanos = now;

		float step = (float) (dtMs / DURATION_MS);
		if (targetActive) {
			progress = Math.min(1.0F, progress + step);
		} else {
			progress = Math.max(0.0F, progress - step);
		}
		ThinModeController.syncThinCulling(minecraft);
	}

	public static float easedProgress() {
		float t = Math.clamp(progress, 0.0F, 1.0F);
		if (t < 0.5F) {
			return 4.0F * t * t * t;
		}
		float u = -2.0F * t + 2.0F;
		return 1.0F - (u * u * u) * 0.5F;
	}

	public static float horizontalSlideOffset(int boxX, int boxW, int screenW) {
		float inv = 1.0F - easedProgress();
		if (inv <= 0.0005F) {
			return 0.0F;
		}
		if (boxX + boxW * 0.5F < screenW * 0.5F) {
			return -(boxX + boxW + 8.0F) * inv;
		}
		return (screenW - boxX + 8.0F) * inv;
	}

	public static void extractSidebars(@Nullable Minecraft minecraft, GuiGraphicsExtractor graphics) {
		update(minecraft);
		float eased = easedProgress();
		StripMetrics metrics = eased > 0.0005F ? computeStripMetrics(minecraft) : null;
		if (metrics == null) {
			return;
		}

		float invScale = 1.0F / (float) metrics.guiScale();
		int fullLeftW = (metrics.physW() - metrics.physThinW()) / 2;
		int fullRightW = metrics.physW() - (fullLeftW + metrics.physThinW());
		int curLeftW = Math.round(fullLeftW * eased);
		int curRightX = metrics.physW() - Math.round(fullRightW * eased);

		graphics.pose().pushMatrix();
		try {
			if (metrics.guiScale() != 1) {
				graphics.pose().scale(invScale, invScale);
			}
			if (curLeftW > 0) {
				graphics.fill(0, 0, curLeftW, metrics.physH(), SIDEBAR_COLOR);
			}
			if (curRightX < metrics.physW()) {
				graphics.fill(curRightX, 0, metrics.physW(), metrics.physH(), SIDEBAR_COLOR);
			}
		} finally {
			graphics.pose().popMatrix();
		}
		graphics.nextStratum();
	}

	public static float stripWidthGui(@Nullable Minecraft minecraft) {
		StripMetrics metrics = computeStripMetrics(minecraft);
		return metrics != null ? metrics.stripWGui() : 0.0F;
	}

	public static float computeStripChatScale(@Nullable Minecraft minecraft) {
		if (minecraft == null) {
			return 1.0F;
		}
		float stripW = stripWidthGui(minecraft);
		float chatW = Math.max(160.0F, (float) ChatComponent.getWidth(minecraft.options.chatWidth().get()));
		return stripW > 0.0F ? Math.clamp(stripW / chatW, 0.35F, 1.0F) : 1.0F;
	}

	private static float hotbarScaleForWidth(float stripWGui) {
		return Math.clamp(stripWGui / STRIP_HOTBAR_WIDTH, 0.25F, 1.0F);
	}

	static float computeStripHotbarClearance(@Nullable Minecraft minecraft) {
		return 46.0F * computeStripHudTextScale(minecraft) + 4.0F;
	}

	public static float computeStripReserveLiftY(@Nullable Minecraft minecraft, float vanillaBottomGapGui) {
		return Math.min(0.0F, vanillaBottomGapGui - computeStripHotbarClearance(minecraft));
	}

	public static float computeStripChatLiftY(@Nullable Minecraft minecraft) {
		return computeStripChatLiftY(minecraft, computeStripChatScale(minecraft));
	}

	public static float computeStripChatLiftY(@Nullable Minecraft minecraft, float chatScale) {
		return computeStripReserveLiftY(minecraft, 40.0F * chatScale);
	}

	public static float computeStripHudTextScale(@Nullable Minecraft minecraft) {
		StripMetrics metrics = computeStripMetrics(minecraft);
		return metrics != null ? hotbarScaleForWidth(metrics.stripWGui()) : 1.0F;
	}

	public static float computeFittedStripTextScale(@Nullable Minecraft minecraft, int msgWidth) {
		StripMetrics metrics = computeStripMetrics(minecraft);
		if (metrics == null) {
			return 1.0F;
		}
		float stripW = metrics.stripWGui();
		float scale = hotbarScaleForWidth(stripW);
		if (stripW > 0.0F && msgWidth > 0) {
			scale = Math.min(scale, Math.clamp((stripW - 4.0F) / (float) msgWidth, 0.25F, 1.0F));
		}
		return scale;
	}

	public static double @Nullable [] unprojectStripChatPoint(
		@Nullable Minecraft minecraft,
		int guiHeight,
		double mouseX,
		double mouseY,
		float yOffsetGui
	) {
		float eased = easedProgress();
		StripMetrics metrics = eased > 0.0005F ? computeStripMetrics(minecraft) : null;
		if (metrics == null) {
			return null;
		}
		float curX = metrics.stripLeftGui() * eased;
		float curY = guiHeight + yOffsetGui * eased;
		float curScale = 1.0F + (computeStripChatScale(minecraft) - 1.0F) * eased;
		double logicalX = (mouseX - curX) / curScale;
		double logicalY = guiHeight + (mouseY - curY) / curScale;
		return new double[]{logicalX, logicalY};
	}

	static void applyAnchoredTransform(
		GuiGraphicsExtractor graphics,
		float stripLeft,
		float stripRight,
		float eased,
		int screenWidth,
		int scissorH,
		float origX,
		float origY,
		float targetX,
		float targetY,
		float targetScale
	) {
		int scissorL = Math.round(stripLeft * eased);
		int scissorR = Math.max(scissorL, Math.round(screenWidth - (screenWidth - stripRight) * eased));
		float curX = origX + (targetX - origX) * eased;
		float curY = origY + (targetY - origY) * eased;
		float curScale = 1.0F + (targetScale - 1.0F) * eased;
		graphics.enableScissor(scissorL, 0, scissorR, scissorH);
		graphics.pose().pushMatrix();
		graphics.pose().translate(curX, curY);
		if (curScale < 0.999F) {
			graphics.pose().scale(curScale, curScale);
		}
		if (origX != 0.0F || origY != 0.0F) {
			graphics.pose().translate(-origX, -origY);
		}
	}

	public static boolean beginStripTransform(
		@Nullable Minecraft minecraft,
		GuiGraphicsExtractor graphics,
		float anchorX,
		float anchorY,
		float targetScale,
		float yOffsetGui
	) {
		float eased = easedProgress();
		StripMetrics metrics = eased > 0.0005F ? computeStripMetrics(minecraft) : null;
		if (metrics == null) {
			return false;
		}

		int guiW = graphics.guiWidth();
		int guiH = graphics.guiHeight();
		float origX = guiW * anchorX;
		float origY = guiH * anchorY;
		applyAnchoredTransform(
			graphics,
			metrics.stripLeftGui(),
			metrics.stripLeftGui() + metrics.stripWGui(),
			eased,
			guiW,
			guiH,
			origX,
			origY,
			metrics.stripLeftGui() + metrics.stripWGui() * anchorX,
			origY + yOffsetGui,
			Math.clamp(targetScale, 0.25F, 1.0F)
		);
		return true;
	}

	public static void withStripTransform(
		@Nullable Minecraft minecraft,
		GuiGraphicsExtractor graphics,
		float anchorX,
		float anchorY,
		float targetScale,
		float yOffsetGui,
		Runnable action
	) {
		boolean pushed = beginStripTransform(minecraft, graphics, anchorX, anchorY, targetScale, yOffsetGui);
		try {
			action.run();
		} finally {
			if (pushed) {
				endStripTransform(graphics);
			}
		}
	}

	public static void endStripTransform(GuiGraphicsExtractor graphics) {
		graphics.pose().popMatrix();
		graphics.disableScissor();
	}
}
