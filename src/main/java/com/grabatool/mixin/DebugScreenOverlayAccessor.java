package com.grabatool.mixin;

import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DebugScreenOverlay.class)
public interface DebugScreenOverlayAccessor {
	@Accessor("renderProfilerChart")
	boolean grabatool$isRenderProfilerChart();

	@Accessor("renderProfilerChart")
	void grabatool$setRenderProfilerChart(boolean value);
}
