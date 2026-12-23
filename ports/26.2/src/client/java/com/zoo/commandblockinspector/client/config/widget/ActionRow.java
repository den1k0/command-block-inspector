package com.zoo.commandblockinspector.client.config.widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A centred, full width call to action row. */
public class ActionRow extends AbstractWidget {
	private static final int COLOR_BACKGROUND = 0x33FFFFFF;
	private static final int COLOR_BACKGROUND_HOVER = 0x5CFFFFFF;
	private static final int COLOR_LABEL = 0xFFFFFFFF;

	public ActionRow(int x, int y, int width, int height, Component label, Runnable action) {
		super(x, y, width, height, label);
		this.action = action;
	}

	private final Runnable action;

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		// No playDownSound here: AbstractWidget#mouseClicked already plays the click sound.
		action.run();
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		Font font = Minecraft.getInstance().font;

		extractor.fill(getX(), getY(), getRight(), getBottom(), isHovered() ? COLOR_BACKGROUND_HOVER : COLOR_BACKGROUND);
		extractor.centeredText(font, getMessage(), getX() + getWidth() / 2, getY() + (getHeight() - font.lineHeight) / 2 + 1, COLOR_LABEL);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
