package com.grabatool.mixin;

import com.grabatool.GrabAToolConfig;
import com.grabatool.gui.StripTransition;
import com.grabatool.gui.ThinModeHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debugchart.ProfilerPieChart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ProfilerPieChart.class)
public abstract class ProfilerPieChartMixin {
	@Unique
	private boolean grabatool$pushedThinPie;

	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void grabatool$prepareThinPieRender(GuiGraphicsExtractor graphics, int width, int height, CallbackInfo info) {
		this.grabatool$pushedThinPie = false;
		if (!Minecraft.getInstance().getDebugOverlay().showProfilerChart()) {
			info.cancel();
		}
	}

	@Redirect(
		method = "extractRenderState",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V")
	)
	private void grabatool$repositionAndScalePie(
		GuiGraphicsExtractor graphics,
		int x0,
		int y0,
		int x1,
		int y1,
		int color
	) {
		this.grabatool$pushedThinPie = ThinModeHud.beginThinPieTransform(graphics, x0, y0, x1 - x0, y1 - y0);
		if (!GrabAToolConfig.get().cleanF3) {
			graphics.fill(x0, y0, x1, y1, color);
		}
	}

	@Inject(method = "extractRenderState", at = @At("RETURN"))
	private void grabatool$finishThinPieRender(GuiGraphicsExtractor graphics, int width, int height, CallbackInfo info) {
		if (this.grabatool$pushedThinPie) {
			this.grabatool$pushedThinPie = false;
			StripTransition.endStripTransform(graphics);
		}
	}
}
