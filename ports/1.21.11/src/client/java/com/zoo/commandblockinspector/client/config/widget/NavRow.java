package com.zoo.commandblockinspector.client.config.widget;

import java.util.function.Supplier;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * A row that opens another screen. The click sound comes from {@code AbstractWidget#mouseClicked},
 * so it is not played again here.
 */
public class NavRow extends OptionRow {
	private static final int COLOR_HINT = 0xFFBDBDBD;

	private final Runnable open;
	private final Supplier<String> value;

	public NavRow(int x, int y, int width, int height, Component label, int accent, Runnable open) {
		this(x, y, width, height, label, accent, open,
				() -> Component.translatable("command_block_inspector.config.open").getString());
	}

	/**
	 * The value on the right can be supplied instead of the plain "open" hint, which is how the main
	 * screen can list the keys a page configures without opening it.
	 */
	public NavRow(int x, int y, int width, int height, Component label, int accent, Runnable open, Supplier<String> value) {
		super(x, y, width, height, label, accent);
		this.open = open;
		this.value = value;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		open.run();
	}

	@Override
	protected String valueText() {
		return value.get();
	}

	@Override
	protected int valueColor() {
		return COLOR_HINT;
	}
}
