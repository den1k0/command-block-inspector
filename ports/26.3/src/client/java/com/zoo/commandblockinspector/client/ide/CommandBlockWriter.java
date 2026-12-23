package com.zoo.commandblockinspector.client.ide;

import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSetCommandBlockPacket;
import net.minecraft.world.level.block.entity.CommandBlockEntity;

/**
 * Sends command block edits to the server in both Creative mode (via the vanilla
 * {@link ServerboundSetCommandBlockPacket}) and Spectator / non-Creative operator modes (via
 * {@code /data merge block} and {@code /setblock} when block type or conditional state changes).
 */
public final class CommandBlockWriter {
	private CommandBlockWriter() {
	}

	public static boolean write(Minecraft minecraft, BlockPos pos, String command,
			CommandBlockEntity.Mode mode, boolean trackOutput, boolean conditional, boolean automatic,
			CommandBlockEntity.Mode originalMode, boolean originalConditional,
			Direction facing, Direction originalFacing) {
		ClientPacketListener connection = minecraft.getConnection();

		if (connection == null || minecraft.player == null) {
			return false;
		}

		boolean facingChanged = facing != null && facing != originalFacing;

		// Vanilla's ServerboundSetCommandBlockPacket cannot change block facing, so use /setblock
		// whenever the block was rotated (or in non-creative mode when mode/conditional changed).
		if (!facingChanged && minecraft.player.canUseGameMasterBlocks()) {
			connection.send(new ServerboundSetCommandBlockPacket(
					pos, command, mode, trackOutput, conditional, automatic));
			return true;
		}

		if (facingChanged || mode != originalMode || conditional != originalConditional) {
			String blockId = switch (mode) {
				case REDSTONE -> "minecraft:command_block";
				case SEQUENCE -> "minecraft:chain_command_block";
				case AUTO -> "minecraft:repeating_command_block";
			};
			String facingName = facing != null ? facing.getSerializedName() : "north";
			connection.sendCommand(String.format(
					Locale.ROOT,
					"setblock %d %d %d %s[facing=%s,conditional=%s]{Command:\"%s\",auto:%db,TrackOutput:%db} replace",
					pos.getX(), pos.getY(), pos.getZ(),
					blockId, facingName, conditional,
					escape(command), automatic ? 1 : 0, trackOutput ? 1 : 0));
		} else {
			connection.sendCommand(String.format(
					Locale.ROOT,
					"data merge block %d %d %d {Command:\"%s\",auto:%db,TrackOutput:%db}",
					pos.getX(), pos.getY(), pos.getZ(),
					escape(command), automatic ? 1 : 0, trackOutput ? 1 : 0));
		}

		return true;
	}

	private static String escape(String command) {
		return command.replace("\\", "\\\\").replace("\"", "\\\"");
	}
}
