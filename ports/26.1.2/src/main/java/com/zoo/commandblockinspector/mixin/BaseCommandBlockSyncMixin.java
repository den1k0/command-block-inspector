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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Broadcasts a block-entity update whenever {@link BaseCommandBlock#performCommand} changes
 * {@code successCount} or {@code lastOutput}, and preserves {@code successCount} when
 * {@link BaseCommandBlock#setCommand} is called with the identical command string (such as when
 * toggling {@code auto} during the IDE's one-shot Run).
 */
@Mixin(BaseCommandBlock.class)
public abstract class BaseCommandBlockSyncMixin {
	@Shadow
	private String command;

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

	@Unique
	private boolean commandblockinspector$sameCommand;

	@Unique
	private int commandblockinspector$preservedSuccess;

	@Inject(method = "setCommand", at = @At("HEAD"))
	private void commandblockinspector$beforeSetCommand(String newCommand, CallbackInfo ci) {
		this.commandblockinspector$sameCommand = Objects.equals(this.command, newCommand);
		this.commandblockinspector$preservedSuccess = this.successCount;
	}

	@Inject(method = "setCommand", at = @At("TAIL"))
	private void commandblockinspector$afterSetCommand(String newCommand, CallbackInfo ci) {
		if (this.commandblockinspector$sameCommand) {
			this.successCount = this.commandblockinspector$preservedSuccess;
		}
	}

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
