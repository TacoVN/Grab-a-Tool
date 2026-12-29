package com.grabatool.mixin;

import com.grabatool.AutoSettingsController;
import com.grabatool.EyeMeasurementController;
import com.grabatool.ThinModeController;
import com.grabatool.gui.StripTransition;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.util.profiling.ContinuousProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.util.profiling.SingleTickProfiler;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Shadow
	@Final
	private ContinuousProfiler fpsPieProfiler;

	@Inject(method = "tick", at = @At("TAIL"))
	private void grabatool$onClientTick(CallbackInfo info) {
		Minecraft self = (Minecraft) (Object) this;
		EyeMeasurementController.onClientTick(self);
		ThinModeController.onClientTick(self);
	}

	@Inject(
		method = "doWorldLoad",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/Minecraft;disconnectWithProgressScreen()V",
			shift = At.Shift.AFTER
		)
	)
	private void grabatool$applyAutoSettingsOnWorldLoad(
		LevelStorageSource.LevelStorageAccess levelSourceAccess,
		PackRepository packRepository,
		WorldStem worldStem,
		Optional<GameRules> gameRules,
		boolean newWorld,
		CallbackInfo info
	) {
		AutoSettingsController.onSingleplayerWorldLoad((Minecraft) (Object) this, levelSourceAccess.getLevelId(), newWorld);
	}

	@Inject(method = "setLevel", at = @At("TAIL"))
	private void grabatool$applyAutoSettingsOnLevelJoined(ClientLevel level, CallbackInfo info) {
		AutoSettingsController.tryApplyPendingJoinState((Minecraft) (Object) this);
	}

	@Redirect(
		method = "run",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/gui/components/DebugScreenOverlay;showProfilerChart()Z"
		)
	)
	private boolean grabatool$collectProfilerDuringThinMode(DebugScreenOverlay overlay) {
		Minecraft self = (Minecraft) (Object) this;
		return overlay.showProfilerChart() || ThinModeController.areThinCountersVisible(self);
	}

	@Inject(method = "constructProfiler", at = @At("HEAD"))
	private void grabatool$resetProfilerIfPending(
		boolean shouldCollectFrameProfile,
		@Nullable SingleTickProfiler tickProfiler,
		CallbackInfoReturnable<ProfilerFiller> cir
	) {
		if (ThinModeController.consumeReset() && shouldCollectFrameProfile && this.fpsPieProfiler.isEnabled()) {
			this.fpsPieProfiler.disable();
		}
	}

	@Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"))
	private void grabatool$resetStateOnDisconnect(Screen screen, boolean keepResourcePacks, boolean stopSound, CallbackInfo info) {
		this.grabatool$resetSessionState();
	}

	@Inject(method = "clearClientLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
	private void grabatool$resetStateOnClearLevel(Screen screen, CallbackInfo info) {
		this.grabatool$resetSessionState();
	}

	@Unique
	private void grabatool$resetSessionState() {
		Minecraft self = (Minecraft) (Object) this;
		EyeMeasurementController.clearResult();
		ThinModeController.resetTracking(self);
		AutoSettingsController.onDisconnect(self);
		StripTransition.snapOff();
	}
}
