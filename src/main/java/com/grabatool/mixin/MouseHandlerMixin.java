package com.grabatool.mixin;

import com.grabatool.ThinModeController;
import com.grabatool.gui.ThinModeHud;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(
		method = "onButton",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/platform/FramerateLimitTracker;onInputReceived()V"
		)
	)
	private void grabatool$endThinDrag(long handle, MouseButtonInfo rawButtonInfo, int action, CallbackInfo info) {
		if (action == 0 && rawButtonInfo.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			ThinModeHud.endDrag();
		}
	}

	@Inject(method = "onButton", at = @At("TAIL"))
	private void grabatool$handleModeMouse(long handle, MouseButtonInfo rawButtonInfo, int action, CallbackInfo info) {
		if (action == 1) {
			ThinModeController.handleThinModeKey(
				this.minecraft,
				InputConstants.Type.MOUSE.getOrCreate(rawButtonInfo.button())
			);
		}
	}
}
