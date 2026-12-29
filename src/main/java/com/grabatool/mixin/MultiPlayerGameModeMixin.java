package com.grabatool.mixin;

import com.grabatool.EyeMeasurementController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	private GameType localPlayerMode;

	@Inject(method = "useItem", at = @At("HEAD"))
	private void grabatool$recordLocalEnderEyeThrow(
		Player player,
		InteractionHand hand,
		CallbackInfoReturnable<InteractionResult> cir
	) {
		if (this.localPlayerMode == GameType.SPECTATOR || player != this.minecraft.player) {
			return;
		}
		ItemStack stack = player.getItemInHand(hand);
		if (stack.is(Items.ENDER_EYE) && !player.getCooldowns().isOnCooldown(stack)) {
			EyeMeasurementController.onLocalUseEnderEye(this.minecraft, player);
		}
	}
}
