package com.zoo.commandblockinspector.client.config.widget;

import java.util.Locale;
import java.util.function.DoubleConsumer;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A row with a track that can be clicked or dragged to pick a value. */
public class SliderRow extends OptionRow {
	private final double min;
	private final double max;
	private final double displayScale;
	private final int decimals;
	private final String formatKey;
	private final DoubleConsumer setter;

	private double value;

	private final String maxSuffix;

	public SliderRow(int x, int y, int width, int height, Component label, int accent, double min, double max, double value,
			String formatKey, double displayScale, int decimals, DoubleConsumer setter) {
		this(x, y, width, height, label, accent, min, max, value, formatKey, displayScale, decimals, setter, "");
	}

	/**
	 * @param maxSuffix appended to the value when the slider sits at its maximum, so "16" can be shown
	 *                  as "16+" to say that the value is not a real limit.
	 */
	public SliderRow(int x, int y, int width, int height, Component label, int accent, double min, double max, double value,
			String formatKey, double displayScale, int decimals, DoubleConsumer setter, String maxSuffix) {
		super(x, y, width, height, label, accent);
		this.min = min;
		this.max = max;
		this.value = Math.clamp(value, min, max);
		this.formatKey = formatKey;
		this.displayScale = displayScale;
		this.decimals = decimals;
		this.setter = setter;
		this.maxSuffix = maxSuffix;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		updateFromMouse(event.x());
	}

	@Override
	protected void onDrag(MouseButtonEvent event, double dragX, double dragY) {
		updateFromMouse(event.x());
	}

	private void updateFromMouse(double mouseX) {
		double trackStart = getX() + 8.0;
		double trackWidth = Math.max(1.0, getWidth() - 16.0);
		double ratio = Math.clamp((mouseX - trackStart) / trackWidth, 0.0, 1.0);

		value = Math.clamp(min + ratio * (max - min), min, max);
		setter.accept(value);
	}

	@Override
	protected void extractDecoration(GuiGraphicsExtractor extractor, Font font) {
		int trackX = getX() + 8;
		int trackWidth = Math.max(1, getWidth() - 16);
		int trackY = getBottom() - 4;
		int filled = (int) Math.round(trackWidth * ((value - min) / (max - min)));

		extractor.fill(trackX, trackY, trackX + trackWidth, trackY + 2, 0x40FFFFFF);
		extractor.fill(trackX, trackY, trackX + filled, trackY + 2, accent);
		extractor.fill(trackX + filled - 1, trackY - 3, trackX + filled + 1, trackY + 5, 0xFFFFFFFF);
	}

	@Override
	protected String valueText() {
		double shown = value * displayScale;
		String text = decimals > 0
				? String.format(Locale.ROOT, "%." + decimals + "f", shown)
				: String.valueOf(Math.round(shown));

		if (!maxSuffix.isEmpty() && value >= max) {
			text += maxSuffix;
		}

		return Component.translatable(formatKey, text).getString();
	}

	@Override
	protected int valueColor() {
		return 0xFFFFFFFF;
	}
}
