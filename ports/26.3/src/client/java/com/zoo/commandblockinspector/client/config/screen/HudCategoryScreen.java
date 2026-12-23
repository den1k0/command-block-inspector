package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.NavRow;
import com.zoo.commandblockinspector.client.config.widget.SliderRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Groups HUD appearance, animations, data lines, and command display settings. */
public class HudCategoryScreen extends CardScreen {
	public HudCategoryScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.hud"),
				Component.translatable("command_block_inspector.config.subtitle.hud"));
	}

	@Override
	protected int rowCount() {
		return 5;
	}

	@Override
	protected void addRows() {
		Config config = Config.get();

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.opacity"), ACCENT_MAIN,
				Config.MIN_OPACITY, Config.MAX_OPACITY, config.opacity,
				"command_block_inspector.config.value_percent", 100.0, 0,
				value -> config.opacity = (float) value));

		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.animations"), ACCENT_CHAIN,
				() -> this.minecraft.gui.setScreen(new AnimationsScreen(this))));

		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.data"), ACCENT_MAIN,
				() -> this.minecraft.gui.setScreen(new DataScreen(this))));

		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.display"), ACCENT_REPEAT,
				() -> this.minecraft.gui.setScreen(new DisplayScreen(this))));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}
}
