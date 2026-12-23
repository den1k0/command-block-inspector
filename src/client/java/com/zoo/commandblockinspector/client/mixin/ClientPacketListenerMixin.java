package com.zoo.commandblockinspector.client.mixin;

import com.zoo.commandblockinspector.client.ide.ChainStatusOverlay;
import com.zoo.commandblockinspector.client.ide.CommandBlockIdeScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Refreshes the open {@link CommandBlockIdeScreen} whenever the server sends updated block entity
 * data, and suppresses the synthetic {@code Command set:} chat echoes from the IDE's one-shot Run.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "handleBlockEntityData", at = @At("TAIL"))
	private void commandblockinspector$refreshIde(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
		Minecraft minecraft = Minecraft.getInstance();
		ChainStatusOverlay.onBlockEntityUpdated(minecraft, packet.getPos());
		if (minecraft.gui.screen() instanceof CommandBlockIdeScreen ideScreen) {
			ideScreen.onBlockEntityUpdated(packet.getPos());
		}
	}

	@Inject(method = "handleSystemChat", at = @At("HEAD"), cancellable = true)
	private void commandblockinspector$suppressRunEcho(ClientboundSystemChatPacket packet, CallbackInfo ci) {
		if (!packet.overlay()
				&& packet.content().getContents() instanceof TranslatableContents tc
				&& "advMode.setCommand.success".equals(tc.getKey())
				&& CommandBlockIdeScreen.consumeRunEchoSuppression()) {
			ci.cancel();
		}
	}
}
