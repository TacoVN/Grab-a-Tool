package com.grabatool.mixin;

import com.grabatool.gui.StripTransition;
import com.grabatool.gui.ThinModeHud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debugchart.AbstractDebugChart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractDebugChart.class)
public abstract class AbstractDebugChartMixin {
	@Unique
	private boolean grabatool$clippedThinChart;

	@Inject(method = "extractRenderState", at = @At("HEAD"))
	private void grabatool$beginThinDebugChart(
		GuiGraphicsExtractor graphics,
		int left,
		int width,
		int bottom,
		CallbackInfo info
	) {
		this.grabatool$clippedThinChart = ThinModeHud.beginThinDebugChartTransform(graphics, left, width, bottom);
	}

	@Inject(method = "extractRenderState", at = @At("RETURN"))
	private void grabatool$endThinDebugChart(
		GuiGraphicsExtractor graphics,
		int left,
		int width,
		int bottom,
		CallbackInfo info
	) {
		if (this.grabatool$clippedThinChart) {
			this.grabatool$clippedThinChart = false;
			StripTransition.endStripTransform(graphics);
		}
	}
}
