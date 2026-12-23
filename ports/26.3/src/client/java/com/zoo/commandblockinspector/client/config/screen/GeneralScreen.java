package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.SliderRow;
import com.zoo.commandblockinspector.client.config.widget.ToggleRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class GeneralScreen extends CardScreen {
	public GeneralScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.general"),
				Component.translatable("command_block_inspector.config.subtitle.general"));
	}

	@Override
	protected int rowCount() {
		return 7;
	}

	@Override
	protected void addRows() {
		Config config = Config.get();

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.enabled"), ACCENT_MAIN,
				() -> config.enabled, () -> config.enabled = !config.enabled));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.see_through"), ACCENT_REPEAT,
				() -> config.seeThroughBlocks, () -> config.seeThroughBlocks = !config.seeThroughBlocks));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.inspect_range"), ACCENT_REPEAT,
				Config.MIN_INSPECT_RANGE, Config.MAX_INSPECT_RANGE, config.inspectRange,
				"command_block_inspector.config.value_blocks", 1.0, 1,
				value -> config.inspectRange = (float) value));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.gamemode.survival_adventure"), ACCENT_CHAIN,
				() -> config.survivalAdventureVisible, () -> config.survivalAdventureVisible = !config.survivalAdventureVisible));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.gamemode.creative"), ACCENT_CHAIN,
				() -> config.creativeVisible, () -> config.creativeVisible = !config.creativeVisible));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.gamemode.spectator"), ACCENT_CHAIN,
				() -> config.spectatorVisible, () -> config.spectatorVisible = !config.spectatorVisible));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}
}
