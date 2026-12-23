package com.zoo.commandblockinspector.client.ide;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import com.zoo.commandblockinspector.client.CommandBlockTheme;
import com.zoo.commandblockinspector.client.config.Config;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * Inline {@code .mcfunction} editor opened directly from a {@code function namespace:path} command
 * inside {@link CommandBlockIdeScreen}, supporting direct disk saves and one-click {@code /reload}.
 */
public final class McFunctionEditorScreen extends Screen {
	private static final int PADDING = 10;
	private static final int HEADER_HEIGHT = 38;
	private static final int FOOTER_HEIGHT = 28;

	private final Screen parent;
	private final DatapackFunctionHelper.ResolvedFunction resolved;
	private final List<ButtonRect> footerButtons = new ArrayList<>();

	private CodeEditWidget editor;
	private int panelX;
	private int panelY;
	private int panelWidth;
	private int panelHeight;
	private boolean dirty;
	private boolean loaded;
	private String statusToast;
	private long statusToastUntil;
	private ButtonRect openFnButton;

	public McFunctionEditorScreen(Screen parent, DatapackFunctionHelper.ResolvedFunction resolved) {
		super(Component.literal(resolved.id()));
		this.parent = parent;
		this.resolved = resolved;
	}

	@Override
	protected void init() {
		panelWidth = Math.min(this.width - 20, Math.max(680, Math.round(this.width * 0.84F)));
		panelHeight = Math.max(180, this.height - 16);
		panelX = (this.width - panelWidth) / 2;
		panelY = (this.height - panelHeight) / 2;

		int editorX = panelX + PADDING;
		int editorY = panelY + HEADER_HEIGHT + 4;
		int editorW = panelWidth - PADDING * 2;
		int editorH = Math.max(60, panelHeight - HEADER_HEIGHT - FOOTER_HEIGHT - 8);

		if (editor == null) {
			editor = new CodeEditWidget(this.font, newText -> dirty = true);
			editor.setFunctionMode(true);
			editor.setAccentColor(CommandBlockTheme.COLOR_SYNTAX_RESOURCE);
		}
		editor.setFixedHeight(editorH);
		editor.setBounds(editorX, editorY, editorW);

		if (!loaded) {
			loaded = true;
			try {
				String content = Files.readString(resolved.file(), StandardCharsets.UTF_8);
				editor.setValueSilently(content);
				dirty = false;
			} catch (IOException e) {
				editor.setValueSilently("# Could not read file: " + e.getMessage());
			}
		}

		editor.setFocused(true);
		layoutButtons();
		enableTextInput(true);
	}

	@Override
	public void added() {
		super.added();
		enableTextInput(true);
	}

	@Override
	public void removed() {
		enableTextInput(false);
		super.removed();
	}

	public boolean isInputCaptured() {
		return true;
	}

	private void enableTextInput(boolean active) {
		if (this.minecraft != null) {
			this.minecraft.onTextInputFocusChange(this, active);
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		// Match IDE opacity behavior without vanilla's opaque veil
	}

	private void layoutButtons() {
		footerButtons.clear();
		int btnY = panelY + panelHeight - FOOTER_HEIGHT + 5;
		int btnH = 18;
		int right = panelX + panelWidth - PADDING;

		right = addRightButton(right, btnY, btnH,
				Component.translatable("command_block_inspector.config.back").getString(),
				CommandBlockTheme.COLOR_NEUTRAL,
				this::onClose);

		right = addRightButton(right, btnY, btnH,
				Component.translatable("command_block_inspector.ide.fn.save").getString(),
				CommandBlockTheme.COLOR_IMPULSE,
				() -> save(false));

		addRightButton(right, btnY, btnH,
				Component.translatable("command_block_inspector.ide.fn.save_reload").getString(),
				CommandBlockTheme.COLOR_CHAIN,
				() -> save(true));
	}

	private int addRightButton(int rightEdge, int y, int h, String label, int accent, Runnable action) {
		int w = this.font.width(label) + 12;
		int x = rightEdge - w;
		footerButtons.add(new ButtonRect(x, y, w, h, label, accent, action));
		return x - 4;
	}

	private void save(boolean reload) {
		try {
			Files.writeString(resolved.file(), editor.getValue(), StandardCharsets.UTF_8);
			dirty = false;
			if (reload && this.minecraft != null) {
				ClientPacketListener connection = this.minecraft.getConnection();
				if (connection != null) {
					connection.sendCommand("reload");
				}
				showToast(Component.translatable("command_block_inspector.ide.fn.saved_reloaded").getString());
			} else {
				showToast(Component.translatable("command_block_inspector.ide.fn.saved").getString());
			}
		} catch (IOException e) {
			showToast("Error: " + e.getMessage());
		}
	}

	private void showToast(String msg) {
		statusToast = msg;
		statusToastUntil = System.currentTimeMillis() + 2600L;
	}

	private void playClick(float pitch) {
		if (this.minecraft != null) {
			this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.25F));
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		float opacity = Math.clamp(Config.get().ideOpacity, Config.MIN_OPACITY, Config.MAX_OPACITY);
		int panelBgAlpha = Math.round(255.0F * opacity);

		extractor.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, (panelBgAlpha << 24) | 0x101014);
		extractor.fill(panelX, panelY, panelX + panelWidth, panelY + 2, CommandBlockTheme.COLOR_SYNTAX_RESOURCE);
		extractor.fill(panelX, panelY + panelHeight - 1, panelX + panelWidth, panelY + panelHeight, CommandBlockTheme.COLOR_BORDER);

		String title = (dirty ? "* " : "") + "function " + resolved.id();
		extractor.text(this.font, title, panelX + PADDING, panelY + 9, CommandBlockTheme.COLOR_TITLE);

		String subtitle = (statusToast != null && System.currentTimeMillis() < statusToastUntil)
				? statusToast
				: resolved.packName() + " - " + resolved.file().getFileName();
		int subColor = (statusToast != null && System.currentTimeMillis() < statusToastUntil)
				? CommandBlockTheme.COLOR_ON
				: CommandBlockTheme.COLOR_MUTED;
		extractor.text(this.font, subtitle, panelX + PADDING, panelY + 21, subColor);

		extractor.fill(panelX + PADDING, panelY + HEADER_HEIGHT - 2, panelX + panelWidth - PADDING, panelY + HEADER_HEIGHT - 1,
				CommandBlockTheme.COLOR_BORDER);

		if (editor != null) {
			editor.render(extractor);
		}

		int footerY = panelY + panelHeight - FOOTER_HEIGHT;
		extractor.fill(panelX + PADDING, footerY, panelX + panelWidth - PADDING, footerY + 1, CommandBlockTheme.COLOR_BORDER_SUBTLE);

		// Bottom-left contextual jump button if the caret line calls another function
		openFnButton = null;
		if (editor != null) {
			String caretLine = editor.currentLineText();
			String caretFn = (caretLine != null && !caretLine.stripLeading().startsWith("#"))
					? DatapackFunctionHelper.extractFunctionId(caretLine)
					: null;
			if (caretFn != null) {
				String label = "fn: " + caretFn;
				int maxW = Math.max(40, (footerButtons.isEmpty() ? panelX + panelWidth - PADDING : footerButtons.get(footerButtons.size() - 1).x) - (panelX + PADDING) - 8);
				String fitted = this.font.plainSubstrByWidth(label, maxW - 12);
				int w = this.font.width(fitted) + 12;
				openFnButton = new ButtonRect(panelX + PADDING, footerY + 5, w, 18, fitted,
						CommandBlockTheme.COLOR_SYNTAX_RESOURCE, () -> openNestedFunction(caretFn));
				renderButton(extractor, openFnButton, mouseX, mouseY);
			}
		}

		for (ButtonRect btn : footerButtons) {
			renderButton(extractor, btn, mouseX, mouseY);
		}

		// Hover tooltip when hovering a line that calls another function
		if (editor != null) {
			String hoveredLine = editor.lineTextAtPoint(mouseX, mouseY);
			if (hoveredLine != null && !hoveredLine.stripLeading().startsWith("#")) {
				String hoveredFn = DatapackFunctionHelper.extractFunctionId(hoveredLine);
				if (hoveredFn != null) {
					renderHoverPill(extractor,
							Component.translatable("command_block_inspector.ide.fn.ctrl_click", hoveredFn).getString(),
							mouseX, mouseY);
				}
			}
		}
	}

	private void renderButton(GuiGraphicsExtractor extractor, ButtonRect btn, int mouseX, int mouseY) {
		boolean hovered = btn.contains(mouseX, mouseY);
		extractor.fill(btn.x, btn.y, btn.x + btn.w, btn.y + btn.h,
				hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
		extractor.fill(btn.x, btn.y, btn.x + 2, btn.y + btn.h, btn.accent);
		int textY = btn.y + (btn.h - this.font.lineHeight) / 2 + 1;
		extractor.text(this.font, btn.label, btn.x + 7, textY, CommandBlockTheme.COLOR_LABEL);
	}

	private void renderHoverPill(GuiGraphicsExtractor extractor, String text, int mouseX, int mouseY) {
		extractor.nextStratum();
		int w = this.font.width(text) + 12;
		int h = 15;
		int x = Math.max(6, Math.min(mouseX + 8, this.width - w - 6));
		int y = mouseY - h - 6;
		if (y < 6) {
			y = mouseY + 12;
		}
		extractor.fill(x, y, x + w, y + h, 0xEE101014);
		extractor.fill(x, y, x + 2, y + h, CommandBlockTheme.COLOR_SYNTAX_RESOURCE);
		extractor.fill(x, y, x + w, y + 1, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x, y + h - 1, x + w, y + h, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x + w - 1, y, x + w, y + h, CommandBlockTheme.COLOR_BORDER);
		extractor.text(this.font, text, x + 6, y + 4, CommandBlockTheme.COLOR_LABEL);
	}

	private void openNestedFunction(String fnId) {
		if (this.minecraft == null || fnId == null) {
			return;
		}
		DatapackFunctionHelper.ResolvedFunction next = DatapackFunctionHelper.resolve(this.minecraft, fnId);
		if (next == null) {
			showToast(Component.translatable("command_block_inspector.ide.fn.not_found", fnId).getString());
			return;
		}
		this.minecraft.gui.setScreen(new McFunctionEditorScreen(this, next));
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			if (openFnButton != null && openFnButton.contains(event.x(), event.y())) {
				playClick(1.05F);
				openFnButton.action.run();
				return true;
			}
			for (ButtonRect btn : footerButtons) {
				if (btn.contains(event.x(), event.y())) {
					playClick(1.0F);
					btn.action.run();
					return true;
				}
			}
			// Ctrl+Click directly on a line calling another function traverses into it
			if (event.hasControlDownWithQuirk() && editor != null) {
				String line = editor.lineTextAtPoint(event.x(), event.y());
				if (line != null && !line.stripLeading().startsWith("#")) {
					String nested = DatapackFunctionHelper.extractFunctionId(line);
					if (nested != null) {
						playClick(1.1F);
						openNestedFunction(nested);
						return true;
					}
				}
			}
		}
		if (editor != null && editor.mouseClicked(event, doubleClick)) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (editor != null && editor.mouseDragged(event)) {
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (editor != null) {
			editor.mouseReleased();
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (editor != null) {
			boolean shift = InputConstants.isKeyDown(this.minecraft.getWindow(), InputConstants.KEY_LSHIFT)
					|| InputConstants.isKeyDown(this.minecraft.getWindow(), InputConstants.KEY_RSHIFT);
			if (editor.mouseScrolledHorizontal(mouseX, mouseY, scrollX, scrollY, shift)) {
				return true;
			}
			if (editor.mouseScrolledVertical(mouseX, mouseY, scrollY)) {
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.hasControlDownWithQuirk() && event.key() == InputConstants.KEY_S) {
			playClick(1.15F);
			save(event.hasShiftDown());
			return true;
		}
		if (event.key() == InputConstants.KEY_ESCAPE) {
			onClose();
			return true;
		}
		if (editor != null && editor.keyPressed(event)) {
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (editor != null && editor.charTyped(event)) {
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public void onClose() {
		if (this.minecraft != null) {
			this.minecraft.gui.setScreen(parent);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}

	private record ButtonRect(int x, int y, int w, int h, String label, int accent, Runnable action) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}
}
