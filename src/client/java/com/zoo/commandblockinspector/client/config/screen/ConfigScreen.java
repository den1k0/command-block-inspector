package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.NavRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Root page: picks a category. */
public class ConfigScreen extends CardScreen {
	public ConfigScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.title"),
				Component.translatable("command_block_inspector.config.subtitle.root"));
	}

	@Override
	protected int rowCount() {
		return 6;
	}

	@Override
	protected void addRows() {
		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.general"), ACCENT_MAIN,
				() -> this.minecraft.gui.setScreen(new GeneralScreen(this))));

		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.hud"), ACCENT_CHAIN,
				() -> this.minecraft.gui.setScreen(new HudCategoryScreen(this))));

		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.visuals"), ACCENT_REPEAT,
				() -> this.minecraft.gui.setScreen(new VisualsScreen(this))));

		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.ide"), ACCENT_MAIN,
				() -> this.minecraft.gui.setScreen(new IdeScreen(this))));

		// The keys themselves are shown right here, so the bindings are visible without opening the
		// page.
		addRow(new NavRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.category.keybinds"), ACCENT_CHAIN,
				() -> this.minecraft.gui.setScreen(new KeybindScreen(this)), KeybindScreen::summary));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.done"), this::onClose));
	}
}
