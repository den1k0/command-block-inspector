package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.SliderRow;
import com.zoo.commandblockinspector.client.config.widget.ToggleRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class DisplayScreen extends CardScreen {
	public DisplayScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.display"),
				Component.translatable("command_block_inspector.config.subtitle.display"));
	}

	@Override
	protected int rowCount() {
		return 5;
	}

	@Override
	protected void addRows() {
		Config config = Config.get();

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.marquee"), ACCENT_REPEAT,
				() -> config.marquee, () -> config.marquee = !config.marquee));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.marquee_speed"), ACCENT_REPEAT,
				Config.MIN_MARQUEE_SPEED, Config.MAX_MARQUEE_SPEED, config.marqueeSpeed,
				"command_block_inspector.config.value_pixels_per_second", 1.0, 0,
				value -> config.marqueeSpeed = (float) value));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.command_lines"), ACCENT_CHAIN,
				Config.MIN_COMMAND_LINES, Config.MAX_COMMAND_LINES, config.commandLines,
				"command_block_inspector.config.value_lines", 1.0, 0,
				value -> config.commandLines = (int) Math.round(value),
				"+"));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.icon_size"), ACCENT_REPEAT,
				Config.MIN_ICON_SIZE, Config.MAX_ICON_SIZE, config.iconSize,
				"command_block_inspector.config.value_pixels", 1.0, 0,
				value -> config.iconSize = (int) Math.round(value)));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}
}
