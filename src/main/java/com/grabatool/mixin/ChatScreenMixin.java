package com.grabatool.mixin;

import com.grabatool.gui.StripTransition;
import com.grabatool.gui.ThinModeHud;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {
	@Shadow
	protected EditBox input;

	@Unique
	private boolean grabatool$scaledInputAndSuggestions;

	@Unique
	private boolean grabatool$remappingClick;

	@Unique
	private double grabatool$rawClickX;

	@Unique
	private double grabatool$rawClickY;

	protected ChatScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void grabatool$onChatMouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
		if (this.grabatool$remappingClick) {
			return;
		}
		if (ThinModeHud.onChatMouseClicked(event.x(), event.y(), event.button())) {
			cir.setReturnValue(true);
			return;
		}
		double[] unprojected = StripTransition.unprojectStripChatPoint(this.minecraft, this.height, event.x(), event.y(), 0.0F);
		if (unprojected != null) {
			this.grabatool$remappingClick = true;
			this.grabatool$rawClickX = event.x();
			this.grabatool$rawClickY = event.y();
			try {
				cir.setReturnValue(
					this.mouseClicked(new MouseButtonEvent(unprojected[0], unprojected[1], event.buttonInfo()), doubleClick)
				);
			} finally {
				this.grabatool$remappingClick = false;
			}
		}
	}

	@Redirect(
		method = "mouseClicked",
		at = @At(
			value = "NEW",
			target = "(Lnet/minecraft/client/gui/Font;II)Lnet/minecraft/client/gui/ActiveTextCollector$ClickableStyleFinder;"
		)
	)
	private ActiveTextCollector.ClickableStyleFinder grabatool$unprojectLiftedChatClick(Font font, int mouseX, int mouseY) {
		if (this.grabatool$remappingClick) {
			double[] lifted = StripTransition.unprojectStripChatPoint(
				this.minecraft,
				this.height,
				this.grabatool$rawClickX,
				this.grabatool$rawClickY,
				StripTransition.computeStripChatLiftY(this.minecraft)
			);
			if (lifted != null) {
				return new ActiveTextCollector.ClickableStyleFinder(
					font,
					(int) Math.round(lifted[0]),
					(int) Math.round(lifted[1])
				);
			}
		}
		return new ActiveTextCollector.ClickableStyleFinder(font, mouseX, mouseY);
	}

	@Unique
	private int grabatool$logicalStripChatWidth(float chatScale) {
		float stripW = StripTransition.stripWidthGui(this.minecraft);
		return stripW > 0.0F ? Math.max(20, Math.round(stripW / chatScale)) : this.width;
	}

	@Inject(method = "extractRenderState", at = @At("HEAD"))
	private void grabatool$fitChatInputToStrip(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (this.input == null) {
			return;
		}
		if (StripTransition.isTransitionVisible()) {
			float chatScale = StripTransition.computeStripChatScale(this.minecraft);
			this.input.setWidth(Math.max(20, this.grabatool$logicalStripChatWidth(chatScale) - 8));
		} else {
			this.input.setWidth(Math.max(20, this.width - 4));
		}
	}

	@Redirect(
		method = "extractRenderState",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V")
	)
	private void grabatool$fitChatBarBackgroundToStrip(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
		if (StripTransition.isTransitionVisible()) {
			float chatScale = StripTransition.computeStripChatScale(this.minecraft);
			int logicalBarW = this.grabatool$logicalStripChatWidth(chatScale);
			StripTransition.withStripTransform(
				this.minecraft,
				graphics,
				0.0F,
				1.0F,
				chatScale,
				0.0F,
				() -> graphics.fill(2, y0, logicalBarW - 2, y1, color)
			);
			return;
		}
		graphics.fill(x0, y0, x1, y1, color);
	}

	@Redirect(
		method = "extractRenderState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/ChatComponent;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;ILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V"
		)
	)
	private void grabatool$confineFocusedChatToStrip(
		ChatComponent chat,
		GuiGraphicsExtractor graphics,
		Font font,
		int ticks,
		ChatComponent.DisplayMode displayMode,
		boolean changeCursorOnInsertions
	) {
		if (StripTransition.isTransitionVisible()) {
			float chatScale = StripTransition.computeStripChatScale(this.minecraft);
			StripTransition.withStripTransform(
				this.minecraft,
				graphics,
				0.0F,
				1.0F,
				chatScale,
				StripTransition.computeStripChatLiftY(this.minecraft, chatScale),
				() -> chat.extractRenderState(graphics, font, ticks, displayMode, changeCursorOnInsertions)
			);
			return;
		}
		chat.extractRenderState(graphics, font, ticks, displayMode, changeCursorOnInsertions);
	}

	@Inject(
		method = "extractRenderState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"
		)
	)
	private void grabatool$beginScaledChatInput(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (StripTransition.isTransitionVisible()) {
			float chatScale = StripTransition.computeStripChatScale(this.minecraft);
			this.grabatool$scaledInputAndSuggestions = StripTransition.beginStripTransform(
				this.minecraft,
				graphics,
				0.0F,
				1.0F,
				chatScale,
				0.0F
			);
		} else {
			this.grabatool$scaledInputAndSuggestions = false;
		}
	}

	@Inject(
		method = "extractRenderState",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/CommandSuggestions;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
			shift = At.Shift.AFTER
		)
	)
	private void grabatool$endScaledChatInput(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (this.grabatool$scaledInputAndSuggestions) {
			this.grabatool$scaledInputAndSuggestions = false;
			StripTransition.endStripTransform(graphics);
		}
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void grabatool$onChatRender(GuiGraphicsExtractor graphics, CallbackInfo info) {
		ThinModeHud.onChatRender(graphics, graphics.mouseX(), graphics.mouseY());
	}

	@Inject(method = "removed", at = @At("HEAD"))
	private void grabatool$onChatClosed(CallbackInfo info) {
		ThinModeHud.endDrag();
	}
}
