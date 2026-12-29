package com.grabatool.mixin;

import com.grabatool.gui.StripTransition;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
	protected PauseScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void grabatool$hideGamePausedLabelInStripModes(
		GuiGraphicsExtractor graphics,
		CallbackInfo info
	) {
		if (!((PauseScreen) (Object) this).showsPauseMenu() && StripTransition.isThinVisualActive(this.minecraft)) {
			info.cancel();
		}
	}
}
