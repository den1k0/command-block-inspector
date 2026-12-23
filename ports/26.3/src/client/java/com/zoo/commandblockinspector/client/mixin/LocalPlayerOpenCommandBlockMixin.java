package com.zoo.commandblockinspector.client.mixin;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.ide.CommandBlockIdeScreen;
import com.zoo.commandblockinspector.client.ide.StructureBlockIdeScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the vanilla command block screen with {@link CommandBlockIdeScreen} when the IDE is
 * enabled in config.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerOpenCommandBlockMixin {
	@Shadow
	@Final
	protected Minecraft minecraft;

	@Inject(method = "openCommandBlock", at = @At("HEAD"), cancellable = true)
	private void commandblockinspector$openIde(CommandBlockEntity commandBlock, CallbackInfo ci) {
		if (!Config.get().useIdeScreen) {
			return;
		}

		this.minecraft.gui.setScreen(new CommandBlockIdeScreen(commandBlock));
		ci.cancel();
	}

	@Inject(method = "openStructureBlock", at = @At("HEAD"), cancellable = true)
	private void commandblockinspector$openStructureIde(StructureBlockEntity structureBlock, CallbackInfo ci) {
		if (!Config.get().useIdeScreen) {
			return;
		}

		this.minecraft.gui.setScreen(new StructureBlockIdeScreen(structureBlock));
		ci.cancel();
	}
}
