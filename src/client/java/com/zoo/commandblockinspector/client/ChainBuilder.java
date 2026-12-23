package com.zoo.commandblockinspector.client;

import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Extends the command block chain the player is looking at.
 *
 * <p>A chain runs along the facing direction, and a command block only activates the block in front of
 * it when that block faces the same way. The end of the chain is therefore found by walking forward
 * while the next block is a command block with the same facing, so pressing the key somewhere in the
 * middle of a chain still appends at its end.
 *
 * <p>The block is created with {@code /setblock} rather than by placing the item: placing a block
 * derives its state from the player's look direction, which would give the wrong facing, and it would
 * also require a chain command block in hand. The command is sent through the normal command chat
 * path, so the server applies exactly the same permission and validation rules as if it had been
 * typed.
 */
public final class ChainBuilder {
	private static final float PLACE_PITCH = 1.2F;
	/** How far the search for the end of the chain may walk; chains are short in practice. */
	private static final int MAX_CHAIN_LENGTH = 16;

	private ChainBuilder() {
	}

	/** Adds an empty, always active chain command block at the end of the inspected chain. */
	public static void appendChain(Minecraft minecraft) {
		BlockPos pos = CommandBlockHudElement.clipboardTarget();
		ClientPacketListener connection = minecraft.getConnection();
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;

		if (pos == null || connection == null || player == null || level == null) {
			return;
		}

		// /setblock is gated on the command permission alone, so this works in spectator as well -
		// unlike the vanilla command block packet, which needs the creative mode abilities.
		if (!CommandClipboard.mayEdit(minecraft)) {
			return;
		}

		Direction facing = facingOf(level.getBlockState(pos));

		if (facing == null) {
			return;
		}

		BlockPos target = chainEnd(level, pos, facing).relative(facing);

		if (!level.getBlockState(target).canBeReplaced()) {
			uiFeedback(minecraft, "command_block_inspector.chain.no_room");
			return;
		}

		// The block state carries facing and conditional, while auto lives in the block entity tag.
		connection.sendCommand(String.format(
				Locale.ROOT,
				"setblock %d %d %d minecraft:chain_command_block[facing=%s,conditional=false]{auto:1b}",
				target.getX(), target.getY(), target.getZ(), facing.getSerializedName()));

		CommandClipboard.uiSound(minecraft, SoundEvents.STONE.placeSound().orElse(SoundEvents.UI_BUTTON_CLICK).value(), PLACE_PITCH);
		uiFeedback(minecraft, "command_block_inspector.chain.added");
	}

	/**
	 * Walks in front of the given block as long as the next block is a command block facing the same
	 * way, and returns the block that currently ends the chain.
	 */
	private static BlockPos chainEnd(ClientLevel level, BlockPos start, Direction facing) {
		BlockPos current = start;

		for (int walked = 0; walked < MAX_CHAIN_LENGTH; walked++) {
			BlockPos next = current.relative(facing);

			if (facing != facingOf(level.getBlockState(next))) {
				break;
			}

			current = next;
		}

		return current;
	}

	/** The direction a command block faces, or {@code null} for every other block. */
	private static Direction facingOf(BlockState state) {
		return state.hasProperty(CommandBlock.FACING) ? state.getValue(CommandBlock.FACING) : null;
	}

	private static void uiFeedback(Minecraft minecraft, String key) {
		if (minecraft.player != null) {
			minecraft.player.sendOverlayMessage(Component.translatable(key));
		}
	}
}
