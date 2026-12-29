package com.grabatool;

import com.grabatool.gui.StripTransition;
import com.grabatool.gui.ThinModeHud;
import com.grabatool.mixin.SectionOcclusionGraphAccessor;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;

public final class ThinModeController {
	private static boolean pendingReset;
	private static boolean thinModeActive;
	private static boolean lastThinCullingActive;
	private static boolean openedDebugOverlayForThin;

	private ThinModeController() {
	}

	public static boolean isThinModeActive() {
		return thinModeActive;
	}

	public static boolean areThinCountersVisible(@Nullable Minecraft minecraft) {
		return minecraft != null
			&& StripTransition.isThinVisualActive(minecraft)
			&& minecraft.debugEntries.isOverlayVisible();
	}

	public static boolean isThinCullingActive(@Nullable Minecraft minecraft) {
		return ThinModeHud.shouldRenderThinLayout(minecraft) && StripTransition.isSettled();
	}

	public static void syncThinCulling(@Nullable Minecraft minecraft) {
		boolean thinCullingNow = isThinCullingActive(minecraft);
		if (thinCullingNow != lastThinCullingActive) {
			lastThinCullingActive = thinCullingNow;
			refreshFrustum(minecraft);
			if (thinCullingNow && minecraft != null && minecraft.debugEntries.isOverlayVisible()) {
				pendingReset = true;
			}
		}
	}

	private static void refreshFrustum(@Nullable Minecraft minecraft) {
		if (minecraft != null) {
			((SectionOcclusionGraphAccessor) minecraft.levelRenderer.sectionOcclusionGraph())
				.grabatool$getNeedsFrustumUpdate()
				.set(true);
		}
	}

	public static void handleThinModeKey(Minecraft minecraft, InputConstants.Key pressedKey) {
		if (!isThinEnvironmentValid(minecraft)
			|| minecraft.gui.overlay() != null
			|| minecraft.gui.screen() instanceof ChatScreen
			|| minecraft.options.keyDebugModifier.isDown()) {
			return;
		}

		InputConstants.Key thinKey = GrabAToolConfig.get().thinModeKey();
		if (thinKey.equals(InputConstants.UNKNOWN) || !thinKey.equals(pressedKey)) {
			return;
		}

		if (thinModeActive) {
			deactivateThinMode(minecraft);
		} else {
			thinModeActive = true;
			openedDebugOverlayForThin = false;
			if (!minecraft.debugEntries.isOverlayVisible()) {
				minecraft.debugEntries.setOverlayVisible(true);
				openedDebugOverlayForThin = true;
			}
			syncThinCulling(minecraft);
		}
	}

	private static boolean isThinAllowedScreen(@Nullable Screen screen) {
		return screen == null
			|| screen instanceof ChatScreen
			|| (screen instanceof PauseScreen pause && !pause.showsPauseMenu());
	}

	public static boolean isThinEnvironmentValid(@Nullable Minecraft minecraft) {
		return minecraft != null
			&& minecraft.level != null
			&& minecraft.player != null
			&& !minecraft.gui.hud.isHidden()
			&& isThinAllowedScreen(minecraft.gui.screen());
	}

	public static void onScreenChanged(@Nullable Minecraft minecraft, @Nullable Screen screen) {
		if (!isThinAllowedScreen(screen)) {
			if (thinModeActive) {
				deactivateThinMode(minecraft);
			}
			StripTransition.snapOff();
		}
	}

	public static void deactivateThinMode(@Nullable Minecraft minecraft) {
		thinModeActive = false;
		if (openedDebugOverlayForThin) {
			openedDebugOverlayForThin = false;
			if (minecraft != null) {
				minecraft.debugEntries.setOverlayVisible(false);
			}
		}
		ThinModeHud.resetState();
		syncThinCulling(minecraft);
	}

	public static void onClientTick(@Nullable Minecraft minecraft) {
		if (!isThinEnvironmentValid(minecraft)) {
			if (thinModeActive) {
				deactivateThinMode(minecraft);
			}
			StripTransition.snapOff();
		}
		syncThinCulling(minecraft);
	}

	public static boolean consumeReset() {
		if (pendingReset) {
			pendingReset = false;
			return true;
		}
		return false;
	}

	public static void requestProfilerReset() {
		pendingReset = true;
	}

	public static void resetTracking(@Nullable Minecraft minecraft) {
		if (thinModeActive) {
			deactivateThinMode(minecraft);
		} else {
			ThinModeHud.resetState();
		}
		pendingReset = true;
	}
}
