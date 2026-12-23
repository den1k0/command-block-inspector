package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.CycleRow;
import com.zoo.commandblockinspector.client.config.widget.SliderRow;
import com.zoo.commandblockinspector.client.config.widget.ToggleRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class AnimationsScreen extends CardScreen {
	public AnimationsScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.animations"),
				Component.translatable("command_block_inspector.config.subtitle.animations"));
	}

	@Override
	protected int rowCount() {
		return 5;
	}

	@Override
	protected void addRows() {
		Config config = Config.get();

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.animations"), ACCENT_CHAIN,
				() -> config.animations, () -> config.animations = !config.animations));

		addRow(new CycleRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.easing"), ACCENT_CHAIN,
				() -> Component.translatable(config.easing.translationKey()).getString(),
				() -> config.easing = config.easing.next()));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.fade_speed"), ACCENT_CHAIN,
				Config.MIN_FADE_SPEED, Config.MAX_FADE_SPEED, config.fadeSpeed,
				"command_block_inspector.config.value_speed", 1.0, 2,
				value -> config.fadeSpeed = (float) value));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.slide_distance"), ACCENT_CHAIN,
				Config.MIN_SLIDE_DISTANCE, Config.MAX_SLIDE_DISTANCE, config.slideDistance,
				"command_block_inspector.config.value_pixels", 1.0, 0,
				value -> config.slideDistance = (float) value));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), ROW_HEIGHT,
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}
}
