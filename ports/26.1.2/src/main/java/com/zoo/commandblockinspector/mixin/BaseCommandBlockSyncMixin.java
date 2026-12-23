package com.zoo.commandblockinspector.mixin;

import java.util.Objects;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BaseCommandBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Broadcasts a block-entity update whenever {@link BaseCommandBlock#performCommand} changes
 * {@code successCount} or {@code lastOutput}, so the client HUD and 3D chain status indicators
 * always show the live {@code SuccessCount} instead of a stale value.
 */
@Mixin(BaseCommandBlock.class)
public abstract class BaseCommandBlockSyncMixin {
	@Shadow
	private int successCount;

	@Shadow
	private Component lastOutput;

	@Shadow
	public abstract void onUpdated(ServerLevel level);

	@Unique
	private int commandblockinspector$prevSuccessCount;

	@Unique
	private Component commandblockinspector$prevLastOutput;

	@Inject(method = "performCommand", at = @At("HEAD"))
	private void commandblockinspector$captureBefore(ServerLevel level, CallbackInfoReturnable<Boolean> cir) {
		this.commandblockinspector$prevSuccessCount = this.successCount;
		this.commandblockinspector$prevLastOutput = this.lastOutput;
	}

	@Inject(method = "performCommand", at = @At("RETURN"))
	private void commandblockinspector$syncIfChanged(ServerLevel level, CallbackInfoReturnable<Boolean> cir) {
		if (this.successCount != this.commandblockinspector$prevSuccessCount
				|| !Objects.equals(this.lastOutput, this.commandblockinspector$prevLastOutput)) {
			this.onUpdated(level);
		}
	}
}
