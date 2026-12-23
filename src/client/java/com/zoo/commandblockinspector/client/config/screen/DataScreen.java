package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.ToggleRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Chooses which data lines are shown in the panel. */
public class DataScreen extends CardScreen {
	public DataScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.data"),
				Component.translatable("command_block_inspector.config.subtitle.data"));
	}

	@Override
	protected int rowCount() {
		return 9;
	}

	@Override
	protected void addRows() {
		Config config = Config.get();

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_coordinates"), ACCENT_MAIN,
				() -> config.showCoordinates, () -> config.showCoordinates = !config.showCoordinates));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_facing"), ACCENT_MAIN,
				() -> config.showFacing, () -> config.showFacing = !config.showFacing));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_always_active"), ACCENT_MAIN,
				() -> config.showAlwaysActive, () -> config.showAlwaysActive = !config.showAlwaysActive));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_success_count"), ACCENT_CHAIN,
				() -> config.showSuccessCount, () -> config.showSuccessCount = !config.showSuccessCount));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_track_output"), ACCENT_CHAIN,
				() -> config.showTrackOutput, () -> config.showTrackOutput = !config.showTrackOutput));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_update_last_execution"), ACCENT_CHAIN,
				() -> config.showUpdateLastExecution, () -> config.showUpdateLastExecution = !config.showUpdateLastExecution));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_last_output"), ACCENT_REPEAT,
				() -> config.showLastOutput, () -> config.showLastOutput = !config.showLastOutput));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_chain_overview"), ACCENT_CHAIN,
				() -> config.showChainOverview, () -> config.showChainOverview = !config.showChainOverview));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}
}
