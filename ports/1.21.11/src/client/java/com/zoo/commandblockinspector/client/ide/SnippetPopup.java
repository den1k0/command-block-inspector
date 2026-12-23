package com.zoo.commandblockinspector.client.ide;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.mojang.blaze3d.platform.InputConstants;
import com.zoo.commandblockinspector.client.CommandBlockTheme;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * Compact dark popup for inserting reusable command snippets into the focused IDE block, saving
 * the current block's command as a custom snippet, or deleting/resetting snippets.
 */
public final class SnippetPopup {
	private static final int WIDTH = 256;
	private static final int ROW_HEIGHT = 16;
	private static final int MAX_VISIBLE = 7;
	private static final int PAD = 8;

	private final Font font;
	private final Consumer<String> onInsert;
	private final Supplier<String> currentCommandSupplier;
	private final Consumer<String> onToast;

	private boolean open;
	private int x, y, height;
	private int scroll;

	private int saveBtnX, saveBtnY, saveBtnW;
	private int resetBtnX, resetBtnY, resetBtnW;
	private int listY, listH;

	public SnippetPopup(Font font, Consumer<String> onInsert, Supplier<String> currentCommandSupplier, Consumer<String> onToast) {
		this.font = font;
		this.onInsert = onInsert;
		this.currentCommandSupplier = currentCommandSupplier;
		this.onToast = onToast;
	}

	public boolean isOpen() {
		return open;
	}

	public void close() {
		open = false;
	}

	public void toggle(int anchorRightX, int anchorTopY, int screenW, int screenH) {
		open = !open;
		if (open) {
			scroll = 0;
			recalcBounds(anchorRightX, anchorTopY, screenW, screenH);
		}
	}

	private void recalcBounds(int anchorRightX, int anchorTopY, int screenW, int screenH) {
		int rows = Math.max(1, Math.min(MAX_VISIBLE, SnippetStore.get().size()));
		listH = rows * ROW_HEIGHT;
		height = 24 + listH + 26 + PAD;
		x = Math.clamp(anchorRightX - WIDTH, 8, Math.max(8, screenW - WIDTH - 8));
		y = Math.clamp(anchorTopY + 4, 8, Math.max(8, screenH - height - 8));
		listY = y + 22;

		int footerY = listY + listH + 6;
		int innerW = WIDTH - PAD * 2;
		String resetLabel = Component.translatable("command_block_inspector.ide.snippets.reset").getString();
		resetBtnW = font.width(resetLabel) + 12;
		resetBtnX = x + WIDTH - PAD - resetBtnW;
		resetBtnY = footerY;

		saveBtnX = x + PAD;
		saveBtnY = footerY;
		saveBtnW = innerW - resetBtnW - 4;
	}

	public void render(GuiGraphics extractor, int mouseX, int mouseY) {
		if (!open) {
			return;
		}
		extractor.nextStratum();

		List<SnippetStore.Snippet> list = SnippetStore.get();
		int maxScroll = Math.max(0, list.size() - MAX_VISIBLE);
		scroll = Math.clamp(scroll, 0, maxScroll);

		// Card backdrop & top accent
		extractor.fill(x, y, x + WIDTH, y + height, 0xF4101014);
		extractor.fill(x, y, x + WIDTH, y + 2, CommandBlockTheme.COLOR_SYNTAX_RESOURCE);
		extractor.fill(x, y + height - 1, x + WIDTH, y + height, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x, y, x + 1, y + height, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x + WIDTH - 1, y, x + WIDTH, y + height, CommandBlockTheme.COLOR_BORDER);

		extractor.drawString(font, Component.translatable("command_block_inspector.ide.snippets.title").getString(),
				x + PAD, y + 8, CommandBlockTheme.COLOR_TITLE);

		if (list.isEmpty()) {
			extractor.drawString(font, Component.translatable("command_block_inspector.ide.snippets.empty").getString(),
					x + PAD, listY + 7, CommandBlockTheme.COLOR_MUTED);
		} else {
			int visible = Math.min(MAX_VISIBLE, list.size());
			int rowX = x + PAD;
			int rowW = WIDTH - PAD * 2;
			for (int i = 0; i < visible; i++) {
				int idx = scroll + i;
				SnippetStore.Snippet snip = list.get(idx);
				int ry = listY + i * ROW_HEIGHT;
				int delX = rowX + rowW - 14;
				boolean rowHover = mouseX >= rowX && mouseX < rowX + rowW && mouseY >= ry && mouseY < ry + ROW_HEIGHT - 2;
				boolean delHover = mouseX >= delX && mouseX < rowX + rowW && mouseY >= ry && mouseY < ry + ROW_HEIGHT - 2;

				extractor.fill(rowX, ry, rowX + rowW, ry + ROW_HEIGHT - 2,
						rowHover ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
				extractor.fill(rowX, ry, rowX + 2, ry + ROW_HEIGHT - 2,
						rowHover ? CommandBlockTheme.COLOR_GOLD : CommandBlockTheme.COLOR_SYNTAX_RESOURCE);

				int textW = rowW - 22;
				String fittedCmd = snip.command;
				if (font.width(fittedCmd) > textW) {
					int dotsW = font.width("...");
					fittedCmd = font.plainSubstrByWidth(fittedCmd, Math.max(0, textW - dotsW)) + "...";
				}
				extractor.drawString(font, fittedCmd, rowX + 6, ry + 4,
						rowHover ? CommandBlockTheme.COLOR_LABEL : CommandBlockTheme.COLOR_DETAIL);

				extractor.drawString(font, "x", delX + 4, ry + 4, delHover ? CommandBlockTheme.COLOR_OFF : CommandBlockTheme.COLOR_MUTED);
			}
		}

		// Footer buttons: Save Current + Reset
		boolean saveHover = mouseX >= saveBtnX && mouseX < saveBtnX + saveBtnW && mouseY >= saveBtnY && mouseY < saveBtnY + 18;
		extractor.fill(saveBtnX, saveBtnY, saveBtnX + saveBtnW, saveBtnY + 18,
				saveHover ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
		extractor.fill(saveBtnX, saveBtnY, saveBtnX + 2, saveBtnY + 18, CommandBlockTheme.COLOR_CHAIN);
		extractor.drawString(font, Component.translatable("command_block_inspector.ide.snippets.save_current").getString(),
				saveBtnX + 7, saveBtnY + 5, CommandBlockTheme.COLOR_LABEL);

		boolean resetHover = mouseX >= resetBtnX && mouseX < resetBtnX + resetBtnW && mouseY >= resetBtnY && mouseY < resetBtnY + 18;
		extractor.fill(resetBtnX, resetBtnY, resetBtnX + resetBtnW, resetBtnY + 18,
				resetHover ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
		extractor.fill(resetBtnX, resetBtnY, resetBtnX + 2, resetBtnY + 18, CommandBlockTheme.COLOR_NEUTRAL);
		extractor.drawString(font, Component.translatable("command_block_inspector.ide.snippets.reset").getString(),
				resetBtnX + 6, resetBtnY + 5, CommandBlockTheme.COLOR_LABEL);
	}

	public boolean mouseClicked(MouseButtonEvent event) {
		if (!open) {
			return false;
		}
		double mx = event.x();
		double my = event.y();
		if (mx < x || mx >= x + WIDTH || my < y || my >= y + height) {
			close();
			return false;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			return true;
		}

		// Save current command as snippet
		if (mx >= saveBtnX && mx < saveBtnX + saveBtnW && my >= saveBtnY && my < saveBtnY + 18) {
			String cmd = currentCommandSupplier.get();
			if (cmd == null || cmd.isBlank()) {
				onToast.accept(Component.translatable("command_block_inspector.ide.snippets.nothing_to_save").getString());
			} else {
				SnippetStore.add(null, cmd);
				scroll = 0;
				playClick(1.15F);
				onToast.accept(Component.translatable("command_block_inspector.ide.snippets.saved").getString());
			}
			return true;
		}

		// Reset defaults
		if (mx >= resetBtnX && mx < resetBtnX + resetBtnW && my >= resetBtnY && my < resetBtnY + 18) {
			SnippetStore.resetDefaults();
			scroll = 0;
			playClick(1.0F);
			onToast.accept(Component.translatable("command_block_inspector.ide.snippets.reset_done").getString());
			return true;
		}

		// Click a snippet row (insert) or its 'x' (delete)
		List<SnippetStore.Snippet> list = SnippetStore.get();
		int rowX = x + PAD;
		int rowW = WIDTH - PAD * 2;
		if (mx >= rowX && mx < rowX + rowW && my >= listY && my < listY + listH) {
			int row = (int) ((my - listY) / ROW_HEIGHT);
			int idx = scroll + row;
			if (idx >= 0 && idx < list.size()) {
				int delX = rowX + rowW - 14;
				if (mx >= delX) {
					SnippetStore.remove(idx);
					playClick(0.9F);
				} else {
					String cmd = list.get(idx).command;
					playClick(1.1F);
					close();
					onInsert.accept(cmd);
				}
			}
		}
		return true;
	}

	public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
		if (!open || mouseX < x || mouseX >= x + WIDTH || mouseY < y || mouseY >= y + height) {
			return false;
		}
		int maxScroll = Math.max(0, SnippetStore.get().size() - MAX_VISIBLE);
		scroll = Math.clamp(scroll - (int) Math.signum(scrollY), 0, maxScroll);
		return true;
	}

	public boolean keyPressed(KeyEvent event) {
		if (!open) {
			return false;
		}
		if (event.key() == InputConstants.KEY_ESCAPE) {
			close();
			return true;
		}
		return true;
	}

	private static void playClick(float pitch) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null) {
			mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.25F));
		}
	}
}
