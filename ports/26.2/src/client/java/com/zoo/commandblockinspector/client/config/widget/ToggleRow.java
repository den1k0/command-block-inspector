package com.zoo.commandblockinspector.client.config.widget;

import java.util.function.BooleanSupplier;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * A row that flips a boolean setting when clicked.
 *
 * <p>The click sound deliberately is not played here: {@code AbstractWidget#mouseClicked} already
 * calls {@code playDownSound(...)} before invoking {@link #onClick}, so doing it again would play it
 * twice and twice as loud.
 */
public class ToggleRow extends OptionRow {
	private static final int COLOR_ON = 0xFF7FE08A;
	private static final int COLOR_OFF = 0xFFE08080;

	private final BooleanSupplier getter;
	private final Runnable toggle;

	public ToggleRow(int x, int y, int width, int height, Component label, int accent, BooleanSupplier getter, Runnable toggle) {
		super(x, y, width, height, label, accent);
		this.getter = getter;
		this.toggle = toggle;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		toggle.run();
	}

	@Override
	protected String valueText() {
		return Component.translatable(getter.getAsBoolean() ? "command_block_inspector.true" : "command_block_inspector.false").getString();
	}

	@Override
	protected int valueColor() {
		return getter.getAsBoolean() ? COLOR_ON : COLOR_OFF;
	}
}
