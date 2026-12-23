package com.zoo.commandblockinspector.client.config.screen;

import com.zoo.commandblockinspector.client.config.Config;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Shared card layout for all config pages: a centred card with a header, a stack of option rows and
 * a footer hint. Sub classes only declare how many rows they need and which ones they are.
 *
 * <p>The row metrics are deliberately compact so that even a seven row page (the largest here) fits
 * on a small GUI height such as 240 pixels.
 */
public abstract class CardScreen extends Screen {
	protected static final int ROW_HEIGHT = 20;
	protected static final int ROW_GAP = 2;
	protected static final int PADDING = 12;
	protected static final int HEADER_HEIGHT = 44;
	protected static final int FOOTER_HEIGHT = 18;
	protected static final int CARD_WIDTH = 350;

	protected static final int ACCENT_MAIN = 0xFFE58A3A;
	protected static final int ACCENT_CHAIN = 0xFF54C46A;
	protected static final int ACCENT_REPEAT = 0xFFB07BE8;
	protected static final int ACCENT_NEUTRAL = 0xFF8A8A8A;

	private static final int COLOR_CARD = 0xC4101014;
	private static final int COLOR_BORDER = 0x4DFFFFFF;
	private static final int COLOR_TITLE = 0xFFFFFFFF;
	private static final int COLOR_SUBTITLE = 0xFF9E9E9E;
	private static final int COLOR_FOOTER = 0xFF7A7A7A;
	private static final Component FOOTER = Component.translatable("command_block_inspector.config.saved");

	private final Screen parent;
	private final Component subtitle;

	protected int cardX;
	protected int cardY;
	protected int cardWidth;
	protected int cardHeight;

	private int rowX;
	private int rowWidth;
	private int rowY;

	protected CardScreen(Screen parent, Component title, Component subtitle) {
		super(title);
		this.parent = parent;
		this.subtitle = subtitle;
	}

	/** Total number of rows on this page, including the navigation row at the bottom. */
	protected abstract int rowCount();

	/** Adds this page's rows; use {@link #rowX()}, {@link #rowWidth()} and {@link #nextRowY()}. */
	protected abstract void addRows();

	/**
	 * Height this page prefers for its rows. Pages whose rows carry a second line of text raise this;
	 * screens that are too short still shrink the rows, see {@link #rowHeightFor(int, int)}.
	 */
	protected int preferredRowHeight() {
		return ROW_HEIGHT;
	}

	@Override
	protected void init() {
		int rows = Math.max(1, rowCount());
		int rowHeight = rowHeightFor(rows, preferredRowHeight());

		cardWidth = Math.min(CARD_WIDTH, this.width - 16);
		cardHeight = HEADER_HEIGHT + rows * rowHeight + (rows - 1) * ROW_GAP + FOOTER_HEIGHT + PADDING;
		cardX = (this.width - cardWidth) / 2;
		cardY = Math.max(4, (this.height - cardHeight) / 2);

		rowX = cardX + PADDING;
		rowWidth = cardWidth - PADDING * 2;
		rowY = cardY + HEADER_HEIGHT;
		this.rowHeight = rowHeight;

		addRows();
	}

	/** Shrinks the rows when a page would not fit on screen, so nothing is ever cut off. */
	private int rowHeightFor(int rows, int preferred) {
		int available = Math.max(80, this.height - 8);
		int overhead = HEADER_HEIGHT + (rows - 1) * ROW_GAP + FOOTER_HEIGHT + PADDING;
		int maxRowHeight = (available - overhead) / rows;

		return Math.max(14, Math.min(preferred, maxRowHeight));
	}

	private int rowHeight;

	protected void addRow(AbstractWidget row) {
		addRenderableWidget(row);
	}

	/** Height to use for the rows on this page. */
	protected int rowHeight() {
		return rowHeight;
	}

	/** Y position for the next row, advancing the cursor. */
	protected int nextRowY() {
		int y = rowY;
		rowY += rowHeight + ROW_GAP;
		return y;
	}

	protected int rowX() {
		return rowX;
	}

	protected int rowWidth() {
		return rowWidth;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		// Runs before the widget list, so the rows end up on top of the card.
		super.extractBackground(extractor, mouseX, mouseY, partialTick);

		extractor.fill(cardX, cardY, cardX + cardWidth, cardY + cardHeight, COLOR_CARD);
		extractor.fill(cardX, cardY, cardX + cardWidth, cardY + 2, ACCENT_MAIN);
		extractor.fill(cardX, cardY + cardHeight - 1, cardX + cardWidth, cardY + cardHeight, COLOR_BORDER);

		extractor.text(this.font, getTitle(), cardX + PADDING, cardY + 13, COLOR_TITLE);
		extractor.text(this.font, subtitle, cardX + PADDING, cardY + 25, COLOR_SUBTITLE);
		extractor.fill(cardX + PADDING, cardY + 38, cardX + cardWidth - PADDING, cardY + 39, COLOR_BORDER);
		extractor.text(this.font, FOOTER, cardX + PADDING, cardY + cardHeight - FOOTER_HEIGHT + 5, COLOR_FOOTER);
	}

	@Override
	public void onClose() {
		Config.save();
		this.minecraft.gui.setScreen(parent);
	}
}
