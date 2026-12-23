package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.SliderRow;
import com.zoo.commandblockinspector.client.config.widget.ToggleRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings for the built-in multi-block Command Block IDE. */
public class IdeScreen extends CardScreen {
	public IdeScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.ide"),
				Component.translatable("command_block_inspector.config.subtitle.ide"));
	}

	@Override
	protected int rowCount() {
		return 10;
	}

	@Override
	protected void addRows() {
		Config config = Config.get();

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.use_ide_screen"), ACCENT_MAIN,
				() -> config.useIdeScreen, () -> config.useIdeScreen = !config.useIdeScreen));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_advanced_mode"), ACCENT_REPEAT,
				() -> config.ideAdvancedMode, () -> config.ideAdvancedMode = !config.ideAdvancedMode));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_opacity"), ACCENT_MAIN,
				Config.MIN_OPACITY, Config.MAX_OPACITY, config.ideOpacity,
				"command_block_inspector.config.value_percent", 100.0, 0,
				value -> config.ideOpacity = (float) value));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_max_chain"), ACCENT_CHAIN,
				Config.MIN_IDE_CHAIN_LENGTH, Config.MAX_IDE_CHAIN_LENGTH, config.ideMaxChainLength,
				"command_block_inspector.config.value_blocks", 1.0, 0,
				value -> config.ideMaxChainLength = (int) Math.round(value), "+"));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_autocomplete"), ACCENT_REPEAT,
				() -> config.ideAutocomplete, () -> config.ideAutocomplete = !config.ideAutocomplete));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_line_numbers"), ACCENT_REPEAT,
				() -> config.ideShowLineNumbers, () -> config.ideShowLineNumbers = !config.ideShowLineNumbers));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_auto_indent"), ACCENT_REPEAT,
				() -> config.ideAutoIndent, () -> config.ideAutoIndent = !config.ideAutoIndent));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_show_coordinates"), ACCENT_CHAIN,
				() -> config.ideShowCoordinates, () -> config.ideShowCoordinates = !config.ideShowCoordinates));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.ide_show_last_output"), ACCENT_CHAIN,
				() -> config.ideShowLastOutput, () -> config.ideShowLastOutput = !config.ideShowLastOutput));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}
}
