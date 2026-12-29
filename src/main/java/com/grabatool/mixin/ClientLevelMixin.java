package com.grabatool.mixin;

import com.grabatool.EyeMeasurementController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = "addEntity", at = @At("TAIL"))
	private void grabatool$onClientEntityAdded(Entity entity, CallbackInfo info) {
		EyeMeasurementController.onEntityAdded(Minecraft.getInstance(), entity);
	}
}
