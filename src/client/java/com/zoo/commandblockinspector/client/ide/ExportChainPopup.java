package com.zoo.commandblockinspector.client.ide;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.mojang.blaze3d.platform.InputConstants;
import com.zoo.commandblockinspector.client.CommandBlockTheme;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Floating Export popup styled to match the IDE card: lets the player copy the whole chain as a
 * {@code .mcfunction} to clipboard, or save it straight into an unpacked datapack inside the active
 * singleplayer world (creating {@code pack.mcmeta} if needed and running {@code /reload}).
 */
public final class ExportChainPopup {
	private static final int WIDTH = 250;
	private static final int PADDING = 8;
	private static final int HEIGHT = 128;

	private final Font font;
	private final Supplier<String> contentSupplier;
	private final Consumer<String> onToast;
	private final Runnable onClickSound;

	private boolean open;
	private int x;
	private int y;

	private final List<String> datapacks = new ArrayList<>();
	private int packIndex;
	private String functionId = "exported:chain";
	private int cursor = functionId.length();
	private int selectionAnchor = functionId.length();
	private long lastBlinkReset = System.currentTimeMillis();

	private Rect copyBtn;
	private Rect packBtn;
	private Rect idFieldRect;
	private Rect saveBtn;
	private Rect saveReloadBtn;

	public ExportChainPopup(Font font, Supplier<String> contentSupplier, Consumer<String> onToast, Runnable onClickSound) {
		this.font = font;
		this.contentSupplier = contentSupplier;
		this.onToast = onToast;
		this.onClickSound = onClickSound;
	}

	public boolean isOpen() {
		return open;
	}

	public void toggle(int anchorRightX, int anchorY, int screenWidth, int screenHeight) {
		open = !open;
		if (open) {
			refreshDatapacks();
			cursor = functionId.length();
			selectionAnchor = cursor;
			lastBlinkReset = System.currentTimeMillis();
			this.x = Math.max(6, Math.min(anchorRightX - WIDTH, screenWidth - WIDTH - 6));
			this.y = Math.max(6, Math.min(anchorY + 4, screenHeight - HEIGHT - 6));
		}
	}

	public void close() {
		open = false;
	}

	public boolean contains(double mx, double my) {
		return open && mx >= x && mx < x + WIDTH && my >= y && my < y + HEIGHT;
	}

	private void refreshDatapacks() {
		datapacks.clear();
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = mc.getSingleplayerServer();
		if (server != null) {
			Path dir = server.getWorldPath(LevelResource.DATAPACK_DIR);
			if (Files.isDirectory(dir)) {
				try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
					for (Path p : stream) {
						if (Files.isDirectory(p)) {
							datapacks.add(p.getFileName().toString());
						}
					}
				} catch (IOException ignored) {
				}
			}
		}
		if (datapacks.isEmpty()) {
			datapacks.add("exported");
		}
		packIndex = Math.clamp(packIndex, 0, datapacks.size() - 1);
	}

	public void render(GuiGraphicsExtractor extractor, int mouseX, int mouseY) {
		if (!open) {
			return;
		}

		extractor.nextStratum();

		extractor.fill(x, y, x + WIDTH, y + HEIGHT, 0xF4101014);
		extractor.fill(x, y, x + WIDTH, y + 2, CommandBlockTheme.COLOR_SYNTAX_RESOURCE);
		extractor.fill(x, y + HEIGHT - 1, x + WIDTH, y + HEIGHT, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x, y + 2, x + 1, y + HEIGHT - 1, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x + WIDTH - 1, y + 2, x + WIDTH, y + HEIGHT - 1, CommandBlockTheme.COLOR_BORDER);

		int ix = x + PADDING;
		int iw = WIDTH - PADDING * 2;
		int cy = y + PADDING;

		extractor.text(font, Component.translatable("command_block_inspector.ide.export.title").getString(),
				ix, cy + 2, CommandBlockTheme.COLOR_TITLE);
		cy += 16;

		// Button 1: Copy as .mcfunction to clipboard
		copyBtn = drawAction(extractor, ix, cy, iw, 18,
				Component.translatable("command_block_inspector.ide.export.copy").getString(),
				CommandBlockTheme.COLOR_GOLD, mouseX, mouseY);
		cy += 23;

		// Divider
		extractor.fill(ix, cy, ix + iw, cy + 1, CommandBlockTheme.COLOR_BORDER_SUBTLE);
		cy += 5;

		// Datapack selector row (singleplayer)
		boolean singleplayer = Minecraft.getInstance().getSingleplayerServer() != null;
		String packName = datapacks.isEmpty() ? "exported" : datapacks.get(packIndex);
		String packLabel = Component.translatable("command_block_inspector.ide.export.pack", packName).getString();
		packBtn = drawAction(extractor, ix, cy, iw, 18, packLabel,
				singleplayer ? CommandBlockTheme.COLOR_SYNTAX_RESOURCE : CommandBlockTheme.COLOR_NEUTRAL, mouseX, mouseY);
		cy += 22;

		// Function ID input field (namespace:path) with full cursor & selection support
		idFieldRect = new Rect(ix, cy, iw, 18);
		extractor.fill(ix, cy, ix + iw, cy + 18, 0xE60A0A0E);
		int border = CommandBlockTheme.COLOR_SYNTAX_RESOURCE;
		extractor.fill(ix, cy, ix + iw, cy + 1, border);
		extractor.fill(ix, cy + 17, ix + iw, cy + 18, border);
		extractor.fill(ix, cy, ix + 1, cy + 18, border);
		extractor.fill(ix + iw - 1, cy, ix + iw, cy + 18, border);

		int selStart = Math.min(cursor, selectionAnchor);
		int selEnd = Math.max(cursor, selectionAnchor);
		if (selStart < selEnd && !functionId.isEmpty()) {
			int sx1 = ix + 5 + font.width(functionId.substring(0, selStart));
			int sx2 = Math.min(ix + iw - 4, ix + 5 + font.width(functionId.substring(0, selEnd)));
			extractor.fill(sx1, cy + 3, sx2, cy + 15, 0x558FE0D0);
		}

		String shown = functionId.isEmpty() ? "namespace:path" : functionId;
		String fitted = font.plainSubstrByWidth(shown, iw - 10);
		extractor.text(font, fitted, ix + 5, cy + 5,
				functionId.isEmpty() ? CommandBlockTheme.COLOR_MUTED : CommandBlockTheme.COLOR_TITLE);
		if (((System.currentTimeMillis() - lastBlinkReset) / 500L) % 2L == 0L) {
			int safeCursor = Math.clamp(cursor, 0, functionId.length());
			int caretX = Math.min(ix + iw - 4, ix + 5 + font.width(functionId.substring(0, safeCursor)));
			extractor.fill(caretX, cy + 3, caretX + 1, cy + 15, 0xFFFFFFFF);
		}
		cy += 22;

		// Save / Save & Reload buttons
		int halfW = (iw - 4) / 2;
		saveBtn = drawAction(extractor, ix, cy, halfW, 18,
				Component.translatable("command_block_inspector.ide.fn.save").getString(),
				singleplayer ? CommandBlockTheme.COLOR_IMPULSE : CommandBlockTheme.COLOR_NEUTRAL, mouseX, mouseY);
		saveReloadBtn = drawAction(extractor, ix + halfW + 4, cy, iw - halfW - 4, 18,
				Component.translatable("command_block_inspector.ide.fn.save_reload").getString(),
				singleplayer ? CommandBlockTheme.COLOR_CHAIN : CommandBlockTheme.COLOR_NEUTRAL, mouseX, mouseY);
	}

	private Rect drawAction(GuiGraphicsExtractor extractor, int bx, int by, int bw, int bh, String label, int accent,
			int mouseX, int mouseY) {
		boolean hovered = mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh;
		extractor.fill(bx, by, bx + bw, by + bh,
				hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
		extractor.fill(bx, by, bx + 2, by + bh, accent);
		String fitted = font.plainSubstrByWidth(label, bw - 10);
		extractor.text(font, fitted, bx + 6, by + (bh - font.lineHeight) / 2 + 1, CommandBlockTheme.COLOR_LABEL);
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

		if (copyBtn != null && copyBtn.contains(mx, my)) {
			String text = contentSupplier.get();
			Minecraft.getInstance().keyboardHandler.setClipboard(text);
			playClick();
			onToast.accept(Component.translatable("command_block_inspector.ide.export.copied").getString());
			close();
			return true;
		}

		if (packBtn != null && packBtn.contains(mx, my)) {
			if (!datapacks.isEmpty()) {
				packIndex = (packIndex + 1) % datapacks.size();
			}
			playClick();
			return true;
		}

		if (idFieldRect != null && idFieldRect.contains(mx, my)) {
			int relX = (int) Math.round(mx - (idFieldRect.x + 5));
			int pos = 0;
			if (relX > 0 && !functionId.isEmpty()) {
				String prefix = font.plainSubstrByWidth(functionId, relX);
				pos = prefix.length();
				if (pos < functionId.length()) {
					int wBefore = font.width(prefix);
					int wChar = font.width(functionId.substring(pos, pos + 1));
					if (relX - wBefore > wChar / 2) {
						pos++;
					}
				}
			}
			cursor = Math.clamp(pos, 0, functionId.length());
			if (!event.hasShiftDown()) {
				selectionAnchor = cursor;
			}
			lastBlinkReset = System.currentTimeMillis();
			return true;
		}

		if (saveBtn != null && saveBtn.contains(mx, my)) {
			saveToDatapack(false);
			return true;
		}

		if (saveReloadBtn != null && saveReloadBtn.contains(mx, my)) {
			saveToDatapack(true);
			return true;
		}

		return true;
	}

	public boolean keyPressed(KeyEvent event) {
		if (!open) {
			return false;
		}
		int key = event.key();
		boolean shift = event.hasShiftDown();

		if (key == InputConstants.KEY_ESCAPE) {
			close();
			return true;
		}
		if (event.isSelectAll()) {
			selectionAnchor = 0;
			cursor = functionId.length();
			lastBlinkReset = System.currentTimeMillis();
			return true;
		}
		if (event.isCopy()) {
			int s = Math.min(cursor, selectionAnchor);
			int e = Math.max(cursor, selectionAnchor);
			if (s < e) {
				Minecraft.getInstance().keyboardHandler.setClipboard(functionId.substring(s, e));
			}
			return true;
		}
		if (event.isCut()) {
			int s = Math.min(cursor, selectionAnchor);
			int e = Math.max(cursor, selectionAnchor);
			if (s < e) {
				Minecraft.getInstance().keyboardHandler.setClipboard(functionId.substring(s, e));
				deleteSelection();
			}
			return true;
		}
		if (key == InputConstants.KEY_LEFT) {
			if (!shift && cursor != selectionAnchor) {
				cursor = Math.min(cursor, selectionAnchor);
			} else {
				cursor = Math.max(0, cursor - 1);
			}
			if (!shift) {
				selectionAnchor = cursor;
			}
			lastBlinkReset = System.currentTimeMillis();
			return true;
		}
		if (key == InputConstants.KEY_RIGHT) {
			if (!shift && cursor != selectionAnchor) {
				cursor = Math.max(cursor, selectionAnchor);
			} else {
				cursor = Math.min(functionId.length(), cursor + 1);
			}
			if (!shift) {
				selectionAnchor = cursor;
			}
			lastBlinkReset = System.currentTimeMillis();
			return true;
		}
		if (key == InputConstants.KEY_HOME) {
			cursor = 0;
			if (!shift) {
				selectionAnchor = cursor;
			}
			lastBlinkReset = System.currentTimeMillis();
			return true;
		}
		if (key == InputConstants.KEY_END) {
			cursor = functionId.length();
			if (!shift) {
				selectionAnchor = cursor;
			}
			lastBlinkReset = System.currentTimeMillis();
			return true;
		}
		if (key == InputConstants.KEY_BACKSPACE) {
			if (cursor != selectionAnchor) {
				deleteSelection();
			} else if (cursor > 0) {
				functionId = functionId.substring(0, cursor - 1) + functionId.substring(cursor);
				cursor--;
				selectionAnchor = cursor;
				lastBlinkReset = System.currentTimeMillis();
			}
			return true;
		}
		if (key == InputConstants.KEY_DELETE) {
			if (cursor != selectionAnchor) {
				deleteSelection();
			} else if (cursor < functionId.length()) {
				functionId = functionId.substring(0, cursor) + functionId.substring(cursor + 1);
				selectionAnchor = cursor;
				lastBlinkReset = System.currentTimeMillis();
			}
			return true;
		}
		if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
			saveToDatapack(true);
			return true;
		}
		if (event.isPaste()) {
			String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
			if (clip != null) {
				for (int i = 0; i < clip.length(); i++) {
					insertValidIdChar(clip.charAt(i));
				}
			}
			return true;
		}
		return true;
	}

	public boolean charTyped(CharacterEvent event) {
		if (!open) {
			return false;
		}
		String s = event.codepointAsString();
		if (s.length() == 1) {
			insertValidIdChar(s.charAt(0));
		}
		return true;
	}

	private void deleteSelection() {
		int s = Math.min(cursor, selectionAnchor);
		int e = Math.max(cursor, selectionAnchor);
		if (s < e) {
			functionId = functionId.substring(0, s) + functionId.substring(e);
			cursor = s;
			selectionAnchor = s;
			lastBlinkReset = System.currentTimeMillis();
		}
	}

	private void insertValidIdChar(char raw) {
		char c = Character.toLowerCase(raw);
		if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.' || c == '/' || c == ':') {
			deleteSelection();
			if (functionId.length() < 64) {
				functionId = functionId.substring(0, cursor) + c + functionId.substring(cursor);
				cursor++;
				selectionAnchor = cursor;
				lastBlinkReset = System.currentTimeMillis();
			}
		}
	}

	private void saveToDatapack(boolean reload) {
		playClick();
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = mc.getSingleplayerServer();
		if (server == null) {
			onToast.accept(Component.translatable("command_block_inspector.ide.export.sp_only").getString());
			return;
		}

		String cleaned = functionId.trim().toLowerCase(Locale.ROOT);
		int colon = cleaned.indexOf(':');
		String ns = colon > 0 ? cleaned.substring(0, colon) : "exported";
		String path = colon > 0 ? cleaned.substring(colon + 1) : cleaned;
		if (ns.isEmpty() || path.isEmpty() || path.contains("..")) {
			onToast.accept(Component.translatable("command_block_inspector.ide.export.invalid_id").getString());
			return;
		}

		String packName = datapacks.isEmpty() ? "exported" : datapacks.get(packIndex);
		Path packDir = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(packName);
		Path mcmeta = packDir.resolve("pack.mcmeta");
		Path outFile = packDir.resolve("data").resolve(ns).resolve("function").resolve(path + ".mcfunction");

		try {
			Files.createDirectories(outFile.getParent());
			if (!Files.exists(mcmeta)) {
				String meta = "{\n  \"pack\": {\n    \"description\": \"Exported from Command Block IDE\",\n    \"min_format\": 61,\n    \"max_format\": 999\n  }\n}\n";
				Files.writeString(mcmeta, meta, StandardCharsets.UTF_8);
			}
			Files.writeString(outFile, contentSupplier.get(), StandardCharsets.UTF_8);
			if (reload) {
				ClientPacketListener conn = mc.getConnection();
				if (conn != null) {
					conn.sendCommand("reload");
				}
				onToast.accept(Component.translatable("command_block_inspector.ide.export.saved_reloaded", ns + ":" + path).getString());
			} else {
				onToast.accept(Component.translatable("command_block_inspector.ide.export.saved", ns + ":" + path).getString());
			}
			close();
		} catch (IOException e) {
			onToast.accept("Error: " + e.getMessage());
		}
	}

	private void playClick() {
		if (onClickSound != null) {
			onClickSound.run();
		}
	}

	private record Rect(int x, int y, int w, int h) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}
}
