package com.grabatool.mixin;

import com.grabatool.gui.StripTransition;
import com.grabatool.gui.ThinModeHud;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DebugColumn.class)
public abstract class DebugColumnMixin {
	@Shadow
	@Final
	private DebugColumn.Side side;

	@Unique
	private boolean grabatool$clippedThinGroup;

	@Inject(method = "add", at = @At("HEAD"))
	private void grabatool$beginThinDebugColumn(
		DebugGroupContents contents,
		GuiGraphicsExtractor graphics,
		Font font,
		int screenWidth,
		CallbackInfo info
	) {
		this.grabatool$clippedThinGroup = ThinModeHud.beginThinF3Transform(
			graphics,
			this.side == DebugColumn.Side.LEFT,
			screenWidth
		);
	}

	@Inject(method = "add", at = @At("RETURN"))
	private void grabatool$endThinDebugColumn(
		DebugGroupContents contents,
		GuiGraphicsExtractor graphics,
		Font font,
		int screenWidth,
		CallbackInfo info
	) {
		if (this.grabatool$clippedThinGroup) {
			this.grabatool$clippedThinGroup = false;
			StripTransition.endStripTransform(graphics);
		}
	}
}
