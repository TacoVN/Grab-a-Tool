package com.grabatool.mixin;

import com.grabatool.EyeMeasurementController;
import com.grabatool.ThinModeController;
import com.grabatool.gui.StripTransition;
import com.grabatool.gui.ThinModeHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.gui.components.SubtitleOverlay;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class HudMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	@Final
	private SubtitleOverlay subtitleOverlay;

	@Shadow
	private @Nullable Runnable deferredSubtitles;

	@Shadow
	private boolean isHidden;

	@Shadow
	private @Nullable Component overlayMessageString;

	@Unique
	private boolean grabatool$stripTransformed;

	@Inject(
		method = "extractRenderState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Hud;extractOverlayMessage(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			shift = At.Shift.AFTER
		)
	)
	private void grabatool$renderStrongholdActionBar(GuiGraphicsExtractor graphics, CallbackInfo info) {
		EyeMeasurementController.extractActionBar(this.minecraft, graphics);
	}

	@Inject(method = "extractSubtitleOverlay", at = @At("HEAD"), cancellable = true)
	private void grabatool$confineSubtitlesToStrip(
		GuiGraphicsExtractor graphics,
		boolean deferRendering,
		CallbackInfo info
	) {
		if (!StripTransition.isThinVisualActive(this.minecraft)) {
			return;
		}
		if (deferRendering) {
			this.deferredSubtitles = () -> this.grabatool$extractSubtitlesInStrip(graphics);
		} else {
			this.deferredSubtitles = null;
			this.grabatool$extractSubtitlesInStrip(graphics);
		}
		info.cancel();
	}

	@Unique
	private void grabatool$extractSubtitlesInStrip(GuiGraphicsExtractor graphics) {
		float scale = StripTransition.computeStripHudTextScale(this.minecraft);
		float liftY = StripTransition.computeStripReserveLiftY(this.minecraft, 35.0F * scale);
		StripTransition.withStripTransform(
			this.minecraft,
			graphics,
			1.0F,
			1.0F,
			scale,
			liftY,
			() -> this.subtitleOverlay.extractRenderState(graphics)
		);
	}

	@Inject(method = "extractChat", at = @At("HEAD"))
	private void grabatool$beginStripChat(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		float chatScale = StripTransition.computeStripChatScale(this.minecraft);
		this.grabatool$beginStrip(
			graphics,
			0.0F,
			1.0F,
			chatScale,
			StripTransition.computeStripChatLiftY(this.minecraft, chatScale)
		);
	}

	@Inject(method = {"extractEffects", "extractDemoOverlay"}, at = @At("HEAD"))
	private void grabatool$beginStripTopRight(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		this.grabatool$beginStrip(graphics, 1.0F, 0.0F, StripTransition.computeStripHudTextScale(this.minecraft), 0.0F);
	}

	@Inject(method = "extractScoreboardSidebar", at = @At("HEAD"))
	private void grabatool$beginStripScoreboard(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		this.grabatool$beginStrip(graphics, 1.0F, 0.5F, StripTransition.computeStripHudTextScale(this.minecraft), 0.0F);
	}

	@Inject(method = "extractOverlayMessage", at = @At("HEAD"))
	private void grabatool$beginStripOverlayMessage(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		int msgW = this.overlayMessageString != null ? this.minecraft.font.width(this.overlayMessageString) : 0;
		float scale = StripTransition.computeFittedStripTextScale(this.minecraft, msgW);
		this.grabatool$beginStrip(graphics, 0.5F, 1.0F, scale, StripTransition.computeStripReserveLiftY(this.minecraft, 68.0F * scale));
	}

	@Inject(method = "extractTitle", at = @At("HEAD"))
	private void grabatool$beginStripTitle(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		this.grabatool$beginStrip(graphics, 0.5F, 0.5F, StripTransition.computeStripHudTextScale(this.minecraft), 0.0F);
	}

	@Inject(method = "extractBossOverlay", at = @At("HEAD"))
	private void grabatool$beginStripBossOverlay(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		this.grabatool$beginStrip(graphics, 0.5F, 0.0F, StripTransition.computeStripHudTextScale(this.minecraft), 0.0F);
	}

	@Redirect(
		method = "extractRenderState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"
		)
	)
	private void grabatool$confineTabListToStrip(PlayerTabOverlay tabList, GuiGraphicsExtractor graphics) {
		if (!StripTransition.isTransitionVisible()) {
			tabList.extractRenderState(graphics);
			return;
		}
		StripTransition.withStripTransform(
			this.minecraft,
			graphics,
			0.5F,
			0.0F,
			StripTransition.computeStripHudTextScale(this.minecraft),
			0.0F,
			() -> tabList.extractRenderState(graphics)
		);
	}

	@Inject(method = "extractHotbarAndDecorations", at = @At("HEAD"))
	private void grabatool$beginStripHotbar(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		this.grabatool$beginStrip(graphics, 0.5F, 1.0F, StripTransition.computeStripHudTextScale(this.minecraft), 0.0F);
	}

	@Inject(method = "extractSavingIndicator", at = @At("HEAD"))
	private void grabatool$beginStripSavingIndicator(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo info) {
		if (!StripTransition.isTransitionVisible()) {
			return;
		}
		float scale = StripTransition.computeStripHudTextScale(this.minecraft);
		this.grabatool$beginStrip(graphics, 1.0F, 1.0F, scale, StripTransition.computeStripReserveLiftY(this.minecraft, 16.0F * scale));
	}

	@Unique
	private void grabatool$beginStrip(
		GuiGraphicsExtractor graphics,
		float anchorX,
		float anchorY,
		float scale,
		float liftY
	) {
		this.grabatool$stripTransformed = StripTransition.beginStripTransform(this.minecraft, graphics, anchorX, anchorY, scale, liftY);
	}

	@Unique
	private void grabatool$popStripTransform(GuiGraphicsExtractor graphics) {
		if (this.grabatool$stripTransformed) {
			this.grabatool$stripTransformed = false;
			StripTransition.endStripTransform(graphics);
		}
	}

	@Inject(method = "extractSavingIndicator", at = @At("RETURN"))
	private void grabatool$endStripSavingIndicator(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo info) {
		this.grabatool$popStripTransform(graphics);
	}

	@Inject(
		method = {
			"extractHotbarAndDecorations",
			"extractChat",
			"extractEffects",
			"extractScoreboardSidebar",
			"extractOverlayMessage",
			"extractTitle",
			"extractBossOverlay",
			"extractDemoOverlay"
		},
		at = @At("RETURN")
	)
	private void grabatool$endStripElement(GuiGraphicsExtractor graphics, CallbackInfo info) {
		this.grabatool$popStripTransform(graphics);
	}

	@Inject(
		method = "extractRenderState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/Hud;extractCrosshair(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"
		)
	)
	private void grabatool$renderModeOverlays(GuiGraphicsExtractor graphics, CallbackInfo info) {
		StripTransition.extractSidebars(this.minecraft, graphics);
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void grabatool$renderHud(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (this.isHidden) {
			StripTransition.snapOff();
			ThinModeController.syncThinCulling(this.minecraft);
		}
		ThinModeHud.extractCounters(this.minecraft, graphics);
	}
}
