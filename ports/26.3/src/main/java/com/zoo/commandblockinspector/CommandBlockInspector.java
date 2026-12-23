package com.zoo.commandblockinspector;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common entrypoint.
 *
 * <p>The interesting part of this mod lives in {@code BlockEntitySyncMixin}: vanilla Minecraft never
 * sends the text of a command block to clients (see the README), it only sends it to a player that
 * opens the command block GUI. Without that mixin a client-side mod has nothing to display, so the
 * command is attached to the normal block entity update data.
 */
public final class CommandBlockInspector implements ModInitializer {
	public static final String MOD_ID = "command_block_inspector";
	public static final Logger LOGGER = LoggerFactory.getLogger("Command Block Inspector");

	@Override
	public void onInitialize() {
		LOGGER.info("Command Block Inspector loaded - command block data will be synced to clients");
	}
}
