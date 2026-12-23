package com.zoo.commandblockinspector.client;

import java.util.Locale;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCommandBlockPacket;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.entity.CommandBlockEntity;

/**
 * Cut, copy and paste for the command block the panel is currently showing.
 *
 * <p>Vanilla gates the two ways of editing differently, so both are used here. The command block
 * packet is what the vanilla command block screen sends, but the server only accepts it from players
 * whose {@code canUseGameMasterBlocks} is true, and that also requires the creative mode abilities -
 * an operator in spectator is refused. While those abilities are present the packet is used, and
 * otherwise the edit goes out as {@code /data merge block}, which depends on the command permission
 * alone and therefore works in every game mode.
 *
 * <p>Nothing is sent at all unless the player holds the gamemaster permission, see {@link #mayEdit}.
 */
public final class CommandClipboard {
	private static final float COPY_PITCH = 1.35F;
	private static final float CUT_PITCH = 0.95F;
	private static final float PASTE_PITCH = 1.1F;
	private static final float DENIED_PITCH = 0.55F;

	private CommandClipboard() {
	}

	/** Copies the command to the system clipboard; when {@code clear} the block is emptied as well. */
	public static void copy(Minecraft minecraft, boolean clear) {
		CommandBlockEntity block = target(minecraft);

		if (block == null) {
			return;
		}

		String command = commandOf(block);

		if (command.isEmpty() || (clear && !mayEdit(minecraft))) {
			return;
		}

		minecraft.keyboardHandler.setClipboard(command);
		uiSound(minecraft, SoundEvents.UI_BUTTON_CLICK.value(), clear ? CUT_PITCH : COPY_PITCH);
		feedback(minecraft, clear ? "cut" : "copied", command);

		if (clear) {
			write(minecraft, block, "");
		}
	}

	/** Writes the clipboard into the inspected block, but only while that block is still empty. */
	public static void paste(Minecraft minecraft) {
		CommandBlockEntity block = target(minecraft);

		if (block == null || !mayEdit(minecraft)) {
			return;
		}

		if (!commandOf(block).isEmpty()) {
			// Pasting is only allowed while the command block is still empty.
			uiSound(minecraft, SoundEvents.UI_BUTTON_CLICK.value(), DENIED_PITCH);
			feedback(minecraft, "empty", "");
			return;
		}

		KeyboardHandler keyboard = minecraft.keyboardHandler;
		String clipboard = keyboard == null ? null : keyboard.getClipboard();

		if (clipboard == null || clipboard.isBlank()) {
			return;
		}

		String command = clipboard.trim();
		write(minecraft, block, command);
		uiSound(minecraft, SoundEvents.ITEM_PICKUP, PASTE_PITCH);
		feedback(minecraft, "pasted", command);
	}

	/** The block the shortcuts apply to: whatever the panel shows, if anything. */
	private static CommandBlockEntity target(Minecraft minecraft) {
		BlockPos pos = CommandBlockHudElement.clipboardTarget();

		if (pos == null || minecraft.level == null) {
			return null;
		}

		return minecraft.level.getBlockEntity(pos) instanceof CommandBlockEntity block ? block : null;
	}

	private static String commandOf(CommandBlockEntity block) {
		String command = block.getCommandBlock().getCommand();
		return command == null ? "" : command.trim();
	}

	/**
	 * Whether the player may edit a command block at all. Command blocks are operator information, so
	 * the gamemaster permission is what counts - unlike {@code canUseGameMasterBlocks}, it does not
	 * disappear in spectator or survival mode.
	 */
	static boolean mayEdit(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;

		if (player == null) {
			return false;
		}

		PermissionSet permissions = player.permissions();

		return (permissions != null && permissions.hasPermission(Permissions.COMMANDS_GAMEMASTER))
				|| player.canUseGameMasterBlocks();
	}

	/**
	 * Whether the vanilla command block packet may be used, which additionally requires the creative
	 * mode abilities. In spectator that is false, so the edit has to travel as a command.
	 */
	private static boolean mayUsePacket(Minecraft minecraft) {
		return minecraft.player != null && minecraft.player.canUseGameMasterBlocks();
	}

	/** Sends the edit, keeping the mode and every other flag of the block untouched. */
	private static void write(Minecraft minecraft, CommandBlockEntity block, String command) {
		ClientPacketListener connection = minecraft.getConnection();

		if (connection == null) {
			return;
		}

		if (mayUsePacket(minecraft)) {
			connection.send(new ServerboundSetCommandBlockPacket(
					block.getBlockPos(),
					command,
					block.getMode(),
					block.getCommandBlock().isTrackOutput(),
					block.isConditional(),
					block.isAutomatic()));
			return;
		}

		// Merging only touches the command, so the mode and the remaining flags stay as they are.
		BlockPos pos = block.getBlockPos();

		connection.sendCommand(String.format(
				Locale.ROOT,
				"data merge block %d %d %d {Command:\"%s\"}",
				pos.getX(), pos.getY(), pos.getZ(), escape(command)));
	}

	/** Escapes a command for the quoted SNBT string it is embedded in. */
	private static String escape(String command) {
		return command.replace("\\", "\\\\").replace("\"", "\\\"");
	}

	static void uiSound(Minecraft minecraft, SoundEvent sound, float pitch) {
		minecraft.getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(sound), pitch, 0.25F));
	}

	private static void feedback(Minecraft minecraft, String key, String command) {
		LocalPlayer player = minecraft.player;

		if (player != null) {
			player.sendOverlayMessage(Component.translatable("command_block_inspector.clipboard." + key, command.length()));
		}
	}
}
