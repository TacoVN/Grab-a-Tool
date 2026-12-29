package com.grabatool.mixin;

import com.grabatool.EyeMeasurementController;
import com.grabatool.GrabAToolConfig;
import com.grabatool.ThinModeController;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.OptionalInt;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	private void debugFeedbackComponent(Component component) {
	}

	@Inject(method = "handleDebugKeys", at = @At("TAIL"), cancellable = true)
	private void grabatool$handleDebugKeys(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
		if (Boolean.TRUE.equals(cir.getReturnValue())) {
			if (this.minecraft.options.keyDebugClearChat.matches(event)) {
				EyeMeasurementController.clearResult();
			}
			return;
		}
		if (!GrabAToolConfig.get().f3F || event.key() != InputConstants.KEY_F) {
			return;
		}

		Options options = this.minecraft.options;
		OptionInstance<Integer> renderDistance = options.renderDistance();

		int min = 2;
		int max = 32;
		if (renderDistance.values() instanceof OptionInstance.IntRangeBase range) {
			min = range.minInclusive();
			max = range.maxInclusive();
		}

		int current = renderDistance.get();
		int next = Math.clamp(current + (event.hasShiftDown() ? -1 : 1), min, max);
		if (next != current) {
			renderDistance.set(next);
			options.save();
		}

		this.debugFeedbackComponent(
			Component.translatable("options.renderDistance").append(": " + renderDistance.get())
		);
		cir.setReturnValue(true);
	}

	@Redirect(
		method = "keyPress",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/platform/InputConstants$Key;getNumericKeyValue()Ljava/util/OptionalInt;"
		)
	)
	private OptionalInt grabatool$suppressPieNavigationForThinKey(InputConstants.Key key) {
		return GrabAToolConfig.get().thinModeKey().equals(key) ? OptionalInt.empty() : key.getNumericKeyValue();
	}

	@Inject(method = "keyPress", at = @At("TAIL"))
	private void grabatool$handleModeKey(long handle, int action, KeyEvent event, CallbackInfo info) {
		if (action == 1) {
			ThinModeController.handleThinModeKey(this.minecraft, InputConstants.getKey(event));
		}
	}
}
