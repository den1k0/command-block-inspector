package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.SliderRow;
import com.zoo.commandblockinspector.client.config.widget.ToggleRow;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings for 3D world previews and 3D chain status gizmos. */
public class VisualsScreen extends CardScreen {
	public VisualsScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.visuals"),
				Component.translatable("command_block_inspector.config.subtitle.visuals"));
	}

	@Override
	protected int rowCount() {
		return 4;
	}

	@Override
	protected void addRows() {
		Config config = Config.get();

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_target_preview"), ACCENT_MAIN,
				() -> config.showTargetPreview, () -> config.showTargetPreview = !config.showTargetPreview));

		addRow(new ToggleRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.show_chain_status_gizmos"), ACCENT_CHAIN,
				() -> config.showChainStatusGizmos, () -> config.showChainStatusGizmos = !config.showChainStatusGizmos));

		addRow(new SliderRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.chain_status_scan"), ACCENT_REPEAT,
				Config.MIN_CHAIN_STATUS_SCAN, Config.MAX_CHAIN_STATUS_SCAN, config.chainStatusScanLimit,
				"command_block_inspector.config.value_blocks", 1.0, 0,
				value -> config.chainStatusScanLimit = (int) Math.round(value)));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}
}
