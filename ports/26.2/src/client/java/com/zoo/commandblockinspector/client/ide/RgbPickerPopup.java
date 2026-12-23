package com.zoo.commandblockinspector.client.ide;

import java.util.Locale;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.zoo.commandblockinspector.client.CommandBlockTheme;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Floating RGB (0-255) colour picker styled to match Command Block Inspector's dark card UI,
 * exposing both hexadecimal ({@code #RRGGBB}) and decimal ({@code 0..16777215}) values with
 * one-click Copy and Insert actions.
 */
public final class RgbPickerPopup {
	private static final int WIDTH = 228;
	private static final int PADDING = 8;
	private static final int HEADER_H = 22;
	private static final int SLIDER_H = 20;
	private static final int SLIDER_GAP = 3;
	private static final int OUTPUT_H = 18;
	private static final int OUTPUT_GAP = 3;
	private static final int HEIGHT = PADDING + HEADER_H + 4 + (SLIDER_H + SLIDER_GAP) * 3 + 4 + (OUTPUT_H + OUTPUT_GAP) * 2 + PADDING - OUTPUT_GAP;

	private final Font font;
	private final Consumer<String> onInsert;
	private final Consumer<String> onCopy;
	private final Runnable onClickSound;

	private boolean open;
	private int r = 229;
	private int g = 138;
	private int b = 58;

	private int x;
	private int y;
	private int draggingChannel = -1; // 0 = R, 1 = G, 2 = B

	private Rect hexCopyBtn;
	private Rect hexInsertBtn;
	private Rect decCopyBtn;
	private Rect decInsertBtn;

	public RgbPickerPopup(Font font, Consumer<String> onInsert, Consumer<String> onCopy, Runnable onClickSound) {
		this.font = font;
		this.onInsert = onInsert;
		this.onCopy = onCopy;
		this.onClickSound = onClickSound;
	}

	public boolean isOpen() {
		return open;
	}

	public void toggle() {
		open = !open;
		draggingChannel = -1;
	}

	public void close() {
		open = false;
		draggingChannel = -1;
	}

	public int packedRgb() {
		return (r << 16) | (g << 8) | b;
	}

	public int argb() {
		return 0xFF000000 | packedRgb();
	}

	public String hexString() {
		return String.format(Locale.ROOT, "#%06X", packedRgb());
	}

	public String decimalString() {
		return Integer.toString(packedRgb());
	}

	public void positionAbove(int anchorX, int anchorY, int screenWidth, int screenHeight) {
		this.x = Math.max(6, Math.min(anchorX, screenWidth - WIDTH - 6));
		this.y = Math.max(6, Math.min(anchorY - HEIGHT - 4, screenHeight - HEIGHT - 6));
	}

	public boolean contains(double mx, double my) {
		return open && mx >= x && mx < x + WIDTH && my >= y && my < y + HEIGHT;
	}

	public void render(GuiGraphicsExtractor extractor, int mouseX, int mouseY) {
		if (!open) {
			return;
		}

		extractor.nextStratum();

		int currentColor = argb();

		// Card surface + 2 px live RGB top stripe + border
		extractor.fill(x, y, x + WIDTH, y + HEIGHT, 0xF2101014);
		extractor.fill(x, y, x + WIDTH, y + 2, currentColor);
		extractor.fill(x, y + HEIGHT - 1, x + WIDTH, y + HEIGHT, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x, y + 2, x + 1, y + HEIGHT - 1, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x + WIDTH - 1, y + 2, x + WIDTH, y + HEIGHT - 1, CommandBlockTheme.COLOR_BORDER);

		// Header: title + live colour preview swatch
		int innerX = x + PADDING;
		int innerW = WIDTH - PADDING * 2;
		int cursorY = y + PADDING;

		extractor.text(font, Component.translatable("command_block_inspector.ide.rgb.title").getString(),
				innerX, cursorY + 4, CommandBlockTheme.COLOR_TITLE);

		int swatchW = 54;
		int swatchH = 14;
		int swatchX = x + WIDTH - PADDING - swatchW;
		int swatchY = cursorY + 2;
		extractor.fill(swatchX - 1, swatchY - 1, swatchX + swatchW + 1, swatchY + swatchH + 1, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(swatchX, swatchY, swatchX + swatchW, swatchY + swatchH, currentColor);

		cursorY += HEADER_H + 4;

		// R, G, B sliders (0 - 255)
		renderSlider(extractor, innerX, cursorY, innerW, "R", r, CommandBlockTheme.COLOR_AXIS_X, mouseX, mouseY);
		cursorY += SLIDER_H + SLIDER_GAP;
		renderSlider(extractor, innerX, cursorY, innerW, "G", g, CommandBlockTheme.COLOR_AXIS_Y, mouseX, mouseY);
		cursorY += SLIDER_H + SLIDER_GAP;
		renderSlider(extractor, innerX, cursorY, innerW, "B", b, CommandBlockTheme.COLOR_AXIS_Z, mouseX, mouseY);
		cursorY += SLIDER_H + SLIDER_GAP + 4;

		// Hex output row
		String hex = hexString();
		Rect[] hexBtns = renderOutputRow(extractor, innerX, cursorY, innerW,
				Component.translatable("command_block_inspector.ide.rgb.hex").getString(),
				hex, currentColor, mouseX, mouseY);
		hexCopyBtn = hexBtns[0];
		hexInsertBtn = hexBtns[1];
		cursorY += OUTPUT_H + OUTPUT_GAP;

		// Decimal output row
		String dec = decimalString();
		Rect[] decBtns = renderOutputRow(extractor, innerX, cursorY, innerW,
				Component.translatable("command_block_inspector.ide.rgb.dec").getString(),
				dec, currentColor, mouseX, mouseY);
		decCopyBtn = decBtns[0];
		decInsertBtn = decBtns[1];
	}

	private void renderSlider(GuiGraphicsExtractor extractor, int sx, int sy, int sw, String label, int value, int accent,
			int mouseX, int mouseY) {
		boolean hovered = mouseX >= sx && mouseX < sx + sw && mouseY >= sy && mouseY < sy + SLIDER_H;
		extractor.fill(sx, sy, sx + sw, sy + SLIDER_H,
				hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
		extractor.fill(sx, sy, sx + 2, sy + SLIDER_H, accent);

		extractor.text(font, label, sx + 7, sy + 3, accent);
		String valStr = Integer.toString(value);
		extractor.text(font, valStr, sx + sw - 7 - font.width(valStr), sy + 3, CommandBlockTheme.COLOR_TITLE);

		int trackX = sx + 7;
		int trackW = Math.max(10, sw - 14);
		int trackY = sy + SLIDER_H - 5;
		int filled = (int) Math.round(trackW * (value / 255.0));

		extractor.fill(trackX, trackY, trackX + trackW, trackY + 2, 0x40FFFFFF);
		extractor.fill(trackX, trackY, trackX + filled, trackY + 2, accent);
		extractor.fill(trackX + filled - 1, trackY - 2, trackX + filled + 1, trackY + 4, 0xFFFFFFFF);
	}

	private Rect[] renderOutputRow(GuiGraphicsExtractor extractor, int rx, int ry, int rw, String label, String value, int accent,
			int mouseX, int mouseY) {
		extractor.fill(rx, ry, rx + rw, ry + OUTPUT_H, CommandBlockTheme.COLOR_ROW_BG);
		extractor.fill(rx, ry, rx + 2, ry + OUTPUT_H, accent);

		int textY = ry + (OUTPUT_H - font.lineHeight) / 2 + 1;
		extractor.text(font, label, rx + 6, textY, CommandBlockTheme.COLOR_MUTED);
		int valX = rx + 6 + font.width(label) + 5;
		extractor.text(font, value, valX, textY, CommandBlockTheme.COLOR_TITLE);

		String insertLabel = Component.translatable("command_block_inspector.ide.rgb.insert").getString();
		String copyLabel = Component.translatable("command_block_inspector.ide.rgb.copy").getString();
		int btnH = OUTPUT_H - 4;
		int btnY = ry + 2;

		int insertW = font.width(insertLabel) + 8;
		int insertX = rx + rw - 3 - insertW;
		Rect insertRect = drawMiniButton(extractor, insertX, btnY, insertW, btnH, insertLabel, CommandBlockTheme.COLOR_ON, mouseX, mouseY);

		int copyW = font.width(copyLabel) + 8;
		int copyX = insertX - 3 - copyW;
		Rect copyRect = drawMiniButton(extractor, copyX, btnY, copyW, btnH, copyLabel, CommandBlockTheme.COLOR_GOLD, mouseX, mouseY);

		return new Rect[] { copyRect, insertRect };
	}

	private Rect drawMiniButton(GuiGraphicsExtractor extractor, int bx, int by, int bw, int bh, String text, int textColor,
			int mouseX, int mouseY) {
		boolean hovered = mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh;
		extractor.fill(bx, by, bx + bw, by + bh, hovered ? 0x50FFFFFF : 0x26FFFFFF);
		int tx = bx + (bw - font.width(text)) / 2;
		int ty = by + (bh - font.lineHeight) / 2 + 1;
		extractor.text(font, text, tx, ty, textColor);
		return new Rect(bx, by, bw, bh);
	}

	public boolean mouseClicked(MouseButtonEvent event) {
		if (!open) {
			return false;
		}
		double mx = event.x();
		double my = event.y();
		if (!contains(mx, my)) {
			close();
			return false;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			return true;
		}

		// Check slider rows
		int channel = sliderIndexAt(mx, my);
		if (channel >= 0) {
			draggingChannel = channel;
			updateChannelFromMouse(channel, mx);
			return true;
		}

		if (hexCopyBtn != null && hexCopyBtn.contains(mx, my)) {
			copyValue(hexString());
			return true;
		}
		if (hexInsertBtn != null && hexInsertBtn.contains(mx, my)) {
			insertValue(hexString());
			return true;
		}
		if (decCopyBtn != null && decCopyBtn.contains(mx, my)) {
			copyValue(decimalString());
			return true;
		}
		if (decInsertBtn != null && decInsertBtn.contains(mx, my)) {
			insertValue(decimalString());
			return true;
		}

		return true;
	}

	public boolean mouseDragged(MouseButtonEvent event) {
		if (!open || draggingChannel < 0) {
			return false;
		}
		updateChannelFromMouse(draggingChannel, event.x());
		return true;
	}

	public void mouseReleased() {
		draggingChannel = -1;
	}

	public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
		if (!contains(mouseX, mouseY)) {
			return false;
		}
		int channel = sliderIndexAt(mouseX, mouseY);
		if (channel >= 0) {
			boolean shift = InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), InputConstants.KEY_LSHIFT)
					|| InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), InputConstants.KEY_RSHIFT);
			int step = (shift ? 10 : 1) * (scrollY > 0 ? 1 : -1);
			setChannel(channel, getChannel(channel) + step);
			return true;
		}
		return true;
	}

	private int sliderIndexAt(double mx, double my) {
		int innerX = x + PADDING;
		int innerW = WIDTH - PADDING * 2;
		if (mx < innerX || mx >= innerX + innerW) {
			return -1;
		}
		int startY = y + PADDING + HEADER_H + 4;
		for (int i = 0; i < 3; i++) {
			int sy = startY + i * (SLIDER_H + SLIDER_GAP);
			if (my >= sy && my < sy + SLIDER_H) {
				return i;
			}
		}
		return -1;
	}

	private void updateChannelFromMouse(int channel, double mouseX) {
		double trackX = x + PADDING + 7.0;
		double trackW = Math.max(10.0, WIDTH - PADDING * 2 - 14.0);
		double ratio = Math.clamp((mouseX - trackX) / trackW, 0.0, 1.0);
		setChannel(channel, (int) Math.round(ratio * 255.0));
	}

	private int getChannel(int channel) {
		return switch (channel) {
			case 0 -> r;
			case 1 -> g;
			default -> b;
		};
	}

	private void setChannel(int channel, int value) {
		int clamped = Math.clamp(value, 0, 255);
		switch (channel) {
			case 0 -> r = clamped;
			case 1 -> g = clamped;
			default -> b = clamped;
		}
	}

	private void copyValue(String value) {
		Minecraft.getInstance().keyboardHandler.setClipboard(value);
		if (onClickSound != null) {
			onClickSound.run();
		}
		if (onCopy != null) {
			onCopy.accept(value);
		}
	}

	private void insertValue(String value) {
		if (onClickSound != null) {
			onClickSound.run();
		}
		if (onInsert != null) {
			onInsert.accept(value);
		}
	}

	private record Rect(int x, int y, int w, int h) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}
}
