package com.zoo.commandblockinspector.client.config.widget;

import java.util.function.Supplier;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * A row that cycles through a list of choices when clicked. The click sound comes from
 * {@code AbstractWidget#mouseClicked}, so it is not played again here.
 */
public class CycleRow extends OptionRow {
	private final Supplier<String> value;
	private final Runnable cycle;

	public CycleRow(int x, int y, int width, int height, Component label, int accent, Supplier<String> value, Runnable cycle) {
		super(x, y, width, height, label, accent);
		this.value = value;
		this.cycle = cycle;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		cycle.run();
	}

	@Override
	protected String valueText() {
		return value.get();
	}
}
