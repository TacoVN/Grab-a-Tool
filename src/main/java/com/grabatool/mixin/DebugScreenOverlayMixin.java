package com.grabatool.mixin;

import com.grabatool.GrabAToolConfig;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(DebugScreenOverlay.class)
public abstract class DebugScreenOverlayMixin {
	@Redirect(
		method = "extractRenderState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;isOverlayVisible()Z"
		)
	)
	private boolean grabatool$hideF3DebugChartHintInCleanF3(DebugScreenEntryList entries) {
		return !GrabAToolConfig.get().cleanF3 && entries.isOverlayVisible();
	}
}
