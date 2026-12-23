package com.zoo.commandblockinspector.client.config.widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * Shared look for the option rows: a subtle rounded-ish bar with an accent stripe, the label on the
 * left and the current value on the right.
 */
public abstract class OptionRow extends AbstractWidget {
	/** Shared with the sub classes that paint their own row, such as the key binding row. */
	protected static final int COLOR_LABEL = 0xFFE6E6E6;
	protected static final int COLOR_BACKGROUND = 0x1AFFFFFF;
	protected static final int COLOR_BACKGROUND_HOVER = 0x3DFFFFFF;

	protected final int accent;

	protected OptionRow(int x, int y, int width, int height, Component label, int accent) {
		super(x, y, width, height, label);
		this.accent = accent;
	}

	/** Text shown on the right hand side of the row. */
	protected abstract String valueText();

	protected int valueColor() {
		return accent;
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		Font font = Minecraft.getInstance().font;
		int x = getX();
		int y = getY();

		extractor.fill(x, y, getRight(), getBottom(), isHovered() ? COLOR_BACKGROUND_HOVER : COLOR_BACKGROUND);
		extractor.fill(x, y, x + 2, getBottom(), accent);

		int textY = y + (getHeight() - font.lineHeight) / 2 + 1;
		extractor.text(font, getMessage().getString(), x + 9, textY, COLOR_LABEL);

		String value = valueText();
		extractor.text(font, value, getRight() - 9 - font.width(value), textY, valueColor());

		extractDecoration(extractor, font);
	}

	/** Extra visuals drawn after the label and value, e.g. a slider track. */
	protected void extractDecoration(GuiGraphicsExtractor extractor, Font font) {
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
