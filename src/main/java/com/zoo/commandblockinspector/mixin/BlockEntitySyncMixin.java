package com.zoo.commandblockinspector.mixin;

import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes command blocks actually send their contents to clients.
 *
 * <p>{@link BlockEntity#getUpdateTag} returns an empty tag and {@link BlockEntity#getUpdatePacket}
 * returns {@code null} unless a block entity overrides them - {@code CommandBlockEntity} does not,
 * which is why the command text normally never leaves the server. Those two methods are the exact
 * hooks the game uses to build the block entity data of a chunk packet
 * ({@code ClientboundLevelChunkPacketData.BlockEntityInfo}) and of a block entity update packet, so
 * filling them in for command blocks is enough to make the command available on the client.
 *
 * <p>Side note: this also means the command is sent to every player that loads the chunk, not only
 * to operators. Only run this on worlds/servers where that is acceptable.
 */
@Mixin(BlockEntity.class)
public abstract class BlockEntitySyncMixin {
	@Inject(method = "getUpdateTag", at = @At("RETURN"), cancellable = true)
	private void commandblockinspector$syncCommand(HolderGetter.Provider registries, CallbackInfoReturnable<CompoundTag> cir) {
		if (!((Object) this instanceof CommandBlockEntity)) {
			return;
		}

		// saveWithoutMetadata() serialises the full block entity data, including the command text,
		// the last output, the mode flags and the custom name.
		cir.setReturnValue(((BlockEntity) (Object) this).saveWithoutMetadata(registries));
	}

	@Inject(method = "getUpdatePacket", at = @At("RETURN"), cancellable = true)
	private void commandblockinspector$sendUpdates(CallbackInfoReturnable<Packet<ClientGamePacketListener>> cir) {
		if (!((Object) this instanceof CommandBlockEntity)) {
			return;
		}

		// Broadcasting on change needs a packet to broadcast; the tag is built by the injection above.
		cir.setReturnValue(ClientboundBlockEntityDataPacket.create((BlockEntity) (Object) this));
	}
}
