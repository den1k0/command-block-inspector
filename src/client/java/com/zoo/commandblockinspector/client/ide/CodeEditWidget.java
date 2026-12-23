package com.zoo.commandblockinspector.client.ide;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.zoo.commandblockinspector.client.CommandBlockTheme;
import com.zoo.commandblockinspector.client.config.Config;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.chat.Component;

/**
 * Multiline command editor styled to match Command Block Inspector, featuring live syntax
 * highlighting, line numbers, undo/redo, selection, and Brigadier command autocomplete.
 */
public final class CodeEditWidget {
	public static final int MAX_LENGTH = 32500;
	public static final int LINE_HEIGHT = 11;
	public static final int PADDING_X = 5;
	public static final int PADDING_Y = 3;
	private static final int H_SCROLLBAR_HEIGHT = 4;
	private static final int GUTTER_PADDING = 5;
	private static final int MAX_UNDO = 64;
	private static final int MAX_VISIBLE_SUGGESTIONS = 8;
	private static final int SUGGESTION_ROW_HEIGHT = 12;

	private final Font font;
	private final Consumer<String> onChange;

	private String text = "";
	private int cursor;
	private int selectionAnchor;
	private boolean focused;
	private int accentColor = CommandBlockTheme.COLOR_IMPULSE;

	private int x;
	private int y;
	private int width;
	private int height;
	private int fixedHeight = -1;
	private int scrollX;
	private int scrollY;
	private boolean functionMode;
	private long lastBlinkReset = System.currentTimeMillis();
	private boolean dragging;
	private boolean draggingHScroll;
	private double hScrollDragStartMouseX;
	private int hScrollDragStartScrollX;
	private boolean forceShowSuggestions;

	private final Deque<UndoSnapshot> undoStack = new ArrayDeque<>();
	private final Deque<UndoSnapshot> redoStack = new ArrayDeque<>();

	// Brigadier autocomplete & diagnostics state
	private List<Suggestion> suggestions = List.of();
	private int suggestionIndex;
	private int suggestionScroll;
	private boolean suggestionsOpen;
	private String parseError;
	private String usageHint;
	private StringRange collapsedReplaceRange;
	private int[] collapsedToEditorMap = new int[0];
	private CompletableFuture<Suggestions> pendingSuggestions;
	private int lastSuggestionBoxX;
	private int lastSuggestionBoxY;
	private int lastSuggestionBoxW;
	private int lastSuggestionBoxH;

	public CodeEditWidget(Font font, Consumer<String> onChange) {
		this.font = font;
		this.onChange = onChange;
	}

	public void setAccentColor(int accentColor) {
		this.accentColor = accentColor;
	}

	public void setFunctionMode(boolean functionMode) {
		this.functionMode = functionMode;
	}

	public void setFixedHeight(int fixedHeight) {
		this.fixedHeight = fixedHeight;
		if (fixedHeight > 0) {
			this.height = fixedHeight;
		}
	}

	public boolean hasSyntaxError() {
		return !functionMode && parseError != null && !parseError.isEmpty() && !text.isBlank();
	}

	public String getSyntaxError() {
		return hasSyntaxError() ? parseError : null;
	}

	/** Parses the current command with Brigadier solely to update {@link #parseError}. */
	public void checkSyntaxOnly() {
		parseError = null;
		if (functionMode || text.isBlank()) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		ClientPacketListener connection = minecraft.getConnection();
		if (connection == null) {
			return;
		}
		SuggestionBox suggestionBox = connection.commandSuggestions();
		SuggestionContext provider = connection.getSuggestionsProvider();
		if (suggestionBox == null || provider == null) {
			return;
		}
		CollapsedMapping mapping = buildCollapsedMapping(text, cursor);
		StringReader reader = new StringReader(mapping.collapsed);
		if (reader.canRead() && reader.peek() == '/') {
			reader.skip();
		}
		SuggestionBox.Result result = suggestionBox.parse(reader, provider);
		ParseResults<SuggestionContext> parse = result.parseResults();
		if (!parse.getExceptions().isEmpty()) {
			parseError = parse.getExceptions().values().iterator().next().getMessage();
		}
	}

	public void setBounds(int x, int y, int width) {
		this.x = x;
		this.y = y;
		this.width = Math.max(40, width);
		this.height = fixedHeight > 0 ? fixedHeight : computePreferredHeight();
	}

	public int getX() {
		return x;
	}

	public int getY() {
		return y;
	}

	public int getWidth() {
		return width;
	}

	public int getHeight() {
		return height;
	}

	public int computePreferredHeight() {
		int lineCount = Math.max(1, splitLines().size());
		int base = lineCount * LINE_HEIGHT + PADDING_Y * 2;
		return needsHorizontalScrollbar() ? base + H_SCROLLBAR_HEIGHT + 1 : base;
	}

	public boolean needsHorizontalScrollbar() {
		return focused && maxHorizontalScroll() > 0;
	}

	private int visibleTextWidth() {
		List<LineSpan> lines = splitLines();
		boolean showGutter = Config.get().ideShowLineNumbers && lines.size() > 1;
		int gutterWidth = showGutter ? gutterWidth(lines.size()) : 0;
		return Math.max(20, width - gutterWidth - PADDING_X * 2);
	}

	private int maxLineWidth() {
		int maxW = 0;
		for (LineSpan span : splitLines()) {
			maxW = Math.max(maxW, font.width(span.text));
		}
		return maxW;
	}

	private int maxHorizontalScroll() {
		return Math.max(0, maxLineWidth() - visibleTextWidth() + 8);
	}

	public String getValue() {
		return text;
	}

	public void setValueSilently(String newText) {
		String normalized = normalize(newText);
		if (normalized.length() > MAX_LENGTH) {
			normalized = normalized.substring(0, MAX_LENGTH);
		}
		if (normalized.equals(this.text)) {
			return;
		}
		this.text = normalized;
		this.cursor = this.text.length();
		this.selectionAnchor = this.cursor;
		this.height = fixedHeight > 0 ? fixedHeight : computePreferredHeight();
		this.scrollX = 0;
		this.scrollY = 0;
		this.undoStack.clear();
		this.redoStack.clear();
		closeSuggestions();
		checkSyntaxOnly();
	}

	public void insertAtCursor(String snippet) {
		if (snippet == null || snippet.isEmpty()) {
			return;
		}
		insertText(normalize(snippet));
	}

	/** Moves the caret to {@code end}, selects {@code [start, end)}, and scrolls it into view. */
	public void selectRange(int start, int end) {
		int s = Math.clamp(start, 0, text.length());
		int e = Math.clamp(end, 0, text.length());
		this.selectionAnchor = s;
		this.cursor = e;
		resetBlink();
		ensureCursorVisible();
	}

	/** Returns the full text of the line under {@code (mouseX, mouseY)}, or {@code null} if outside. */
	public String lineTextAtPoint(double mouseX, double mouseY) {
		if (!isMouseOver(mouseX, mouseY)) {
			return null;
		}
		List<LineSpan> lines = splitLines();
		int lineIdx = (int) Math.floor((mouseY - (y + PADDING_Y - scrollY)) / LINE_HEIGHT);
		if (lineIdx < 0 || lineIdx >= lines.size()) {
			return null;
		}
		return lines.get(lineIdx).text;
	}

	/** Returns the full text of the line currently containing the caret. */
	public String currentLineText() {
		for (LineSpan span : splitLines()) {
			if (cursor >= span.start && cursor <= span.end) {
				return span.text;
			}
		}
		return "";
	}

	public void setValueWithUndo(String newText) {
		pushUndo();
		String normalized = normalize(newText);
		this.text = normalized.length() > MAX_LENGTH ? normalized.substring(0, MAX_LENGTH) : normalized;
		this.cursor = this.text.length();
		this.selectionAnchor = this.cursor;
		this.height = fixedHeight > 0 ? fixedHeight : computePreferredHeight();
		this.scrollX = 0;
		onTextChanged();
	}

	public boolean isFocused() {
		return focused;
	}

	public void setFocused(boolean focused) {
		if (this.focused == focused) {
			return;
		}
		this.focused = focused;
		this.dragging = false;
		this.draggingHScroll = false;
		this.height = fixedHeight > 0 ? fixedHeight : computePreferredHeight();
		resetBlink();
		if (focused) {
			refreshCommandInfo(false);
		} else {
			closeSuggestions();
			checkSyntaxOnly();
		}
	}

	public void triggerSuggestions() {
		if (!focused) {
			return;
		}
		if (isSuggestionsOpen()) {
			closeSuggestions();
			return;
		}
		forceShowSuggestions = true;
		refreshCommandInfo(true);
		if (!suggestions.isEmpty()) {
			suggestionsOpen = true;
		}
	}

	public boolean isSuggestionsOpen() {
		return focused && Config.get().ideAutocomplete && suggestionsOpen && !suggestions.isEmpty();
	}

	public void closeSuggestions() {
		suggestionsOpen = false;
		suggestions = List.of();
		suggestionIndex = 0;
		suggestionScroll = 0;
	}

	public boolean isMouseOver(double mouseX, double mouseY) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	public boolean isMouseOverSuggestions(double mouseX, double mouseY) {
		if (!isSuggestionsOpen()) {
			return false;
		}
		return mouseX >= lastSuggestionBoxX && mouseX < lastSuggestionBoxX + lastSuggestionBoxW
				&& mouseY >= lastSuggestionBoxY && mouseY < lastSuggestionBoxY + lastSuggestionBoxH;
	}

	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();

		if (isMouseOverSuggestions(mouseX, mouseY) && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			int clickedRow = (int) ((mouseY - (lastSuggestionBoxY + 2)) / SUGGESTION_ROW_HEIGHT);
			int idx = suggestionScroll + clickedRow;
			if (idx >= 0 && idx < suggestions.size()) {
				suggestionIndex = idx;
				applySelectedSuggestion();
				return true;
			}
		}

		if (!isMouseOver(mouseX, mouseY) || event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			return false;
		}

		setFocused(true);

		// Horizontal scrollbar click/drag along the bottom of the focused editor
		if (needsHorizontalScrollbar()) {
			int barY = y + height - H_SCROLLBAR_HEIGHT - 1;
			if (mouseY >= barY - 1 && mouseY <= y + height) {
				int maxScroll = maxHorizontalScroll();
				int trackX = x + 2;
				int trackW = Math.max(10, width - 4);
				int contentW = maxLineWidth() + 8;
				int thumbW = Math.max(16, (int) ((float) visibleTextWidth() / Math.max(1, contentW) * trackW));
				int thumbX = trackX + (int) ((float) scrollX / Math.max(1, maxScroll) * (trackW - thumbW));

				if (mouseX < thumbX || mouseX > thumbX + thumbW) {
					double ratio = Math.clamp((mouseX - trackX - thumbW / 2.0) / Math.max(1.0, trackW - thumbW), 0.0, 1.0);
					scrollX = (int) Math.round(ratio * maxScroll);
				}
				draggingHScroll = true;
				hScrollDragStartMouseX = mouseX;
				hScrollDragStartScrollX = scrollX;
				dragging = false;
				return true;
			}
		}

		int pos = indexAtPoint(mouseX, mouseY);

		if (doubleClick) {
			selectWordAt(pos);
			dragging = false;
		} else {
			cursor = pos;
			if (!event.hasShiftDown()) {
				selectionAnchor = pos;
			}
			dragging = true;
		}

		resetBlink();
		ensureCursorVisible();
		refreshCommandInfo(false);
		return true;
	}

	public boolean mouseDragged(MouseButtonEvent event) {
		if (draggingHScroll && focused) {
			int maxScroll = maxHorizontalScroll();
			int trackW = Math.max(10, width - 4);
			int contentW = maxLineWidth() + 8;
			int thumbW = Math.max(16, (int) ((float) visibleTextWidth() / Math.max(1, contentW) * trackW));
			double dx = event.x() - hScrollDragStartMouseX;
			int delta = (int) Math.round(dx / Math.max(1.0, trackW - thumbW) * maxScroll);
			scrollX = Math.clamp(hScrollDragStartScrollX + delta, 0, maxScroll);
			return true;
		}
		if (!dragging || !focused) {
			return false;
		}
		cursor = indexAtPoint(event.x(), event.y());
		resetBlink();
		ensureCursorVisible();
		return true;
	}

	public void mouseReleased() {
		dragging = false;
		draggingHScroll = false;
	}

	public boolean mouseScrolledVertical(double mouseX, double mouseY, double scrollDeltaY) {
		if (fixedHeight <= 0 || !isMouseOver(mouseX, mouseY)) {
			return false;
		}
		int maxV = maxVerticalScroll();
		if (maxV <= 0) {
			return false;
		}
		scrollY = Math.clamp(scrollY - (int) Math.round(scrollDeltaY * LINE_HEIGHT * 2.5), 0, maxV);
		return true;
	}

	private int maxVerticalScroll() {
		if (fixedHeight <= 0) {
			return 0;
		}
		int contentH = splitLines().size() * LINE_HEIGHT + PADDING_Y * 2 + (needsHorizontalScrollbar() ? H_SCROLLBAR_HEIGHT + 2 : 0);
		return Math.max(0, contentH - height);
	}

	public boolean mouseScrolledHorizontal(double mouseX, double mouseY, double scrollDeltaX, double scrollDeltaY, boolean shiftDown) {
		if (!focused || !isMouseOver(mouseX, mouseY) || !needsHorizontalScrollbar()) {
			return false;
		}
		double delta = Math.abs(scrollDeltaX) > 0.01 ? scrollDeltaX : (shiftDown ? scrollDeltaY : 0.0);
		if (Math.abs(delta) <= 0.01) {
			return false;
		}
		scrollX = Math.clamp(scrollX - (int) Math.round(delta * 28.0), 0, maxHorizontalScroll());
		return true;
	}

	public boolean mouseScrolledSuggestions(double mouseX, double mouseY, double scrollY) {
		if (!isMouseOverSuggestions(mouseX, mouseY)) {
			return false;
		}
		int maxScroll = Math.max(0, suggestions.size() - MAX_VISIBLE_SUGGESTIONS);
		suggestionScroll = Math.max(0, Math.min(maxScroll, suggestionScroll - (int) Math.signum(scrollY)));
		return true;
	}

	public boolean keyPressed(KeyEvent event) {
		if (!focused) {
			return false;
		}

		int key = event.key();
		boolean ctrl = event.hasControlDownWithQuirk();
		boolean shift = event.hasShiftDown();

		// Let Ctrl+S and Ctrl+Enter bubble up to the IDE screen
		if (ctrl && (key == InputConstants.KEY_S || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
			return false;
		}

		// Autocomplete popup navigation
		if (isSuggestionsOpen()) {
			if (key == InputConstants.KEY_DOWN) {
				moveSuggestionSelection(1);
				return true;
			}
			if (key == InputConstants.KEY_UP) {
				moveSuggestionSelection(-1);
				return true;
			}
			if (key == InputConstants.KEY_TAB) {
				applySelectedSuggestion();
				return true;
			}
			if (key == InputConstants.KEY_ESCAPE) {
				closeSuggestions();
				return true;
			}
		}

		if (key == InputConstants.KEY_TAB) {
			if (!suggestions.isEmpty()) {
				suggestionsOpen = true;
				if (suggestions.size() == 1) {
					applySelectedSuggestion();
				}
				return true;
			}
			refreshCommandInfo(true);
			if (isSuggestionsOpen()) {
				return true;
			}
			// Fallback: insert two spaces for indentation
			insertText("  ");
			return true;
		}

		if (event.isSelectAll()) {
			selectionAnchor = 0;
			cursor = text.length();
			resetBlink();
			return true;
		}

		if (event.isCopy()) {
			String selected = getSelectedText();
			if (!selected.isEmpty()) {
				Minecraft.getInstance().keyboardHandler.setClipboard(selected);
			}
			return true;
		}

		if (event.isCut()) {
			String selected = getSelectedText();
			if (!selected.isEmpty()) {
				Minecraft.getInstance().keyboardHandler.setClipboard(selected);
				deleteSelection();
			}
			return true;
		}

		if (event.isPaste()) {
			String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
			if (clip != null && !clip.isEmpty()) {
				insertText(normalize(clip));
			}
			return true;
		}

		if (ctrl && key == InputConstants.KEY_Z) {
			if (shift) {
				redo();
			} else {
				undo();
			}
			return true;
		}

		if (ctrl && key == InputConstants.KEY_Y) {
			redo();
			return true;
		}

		if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
			if (isSuggestionsOpen() && !shift) {
				applySelectedSuggestion();
				return true;
			}
			// Newline with optional auto-indent matching current line
			String indent = Config.get().ideAutoIndent ? currentLineIndent() : "";
			insertText("\n" + indent);
			return true;
		}

		if (key == InputConstants.KEY_BACKSPACE) {
			if (hasSelection()) {
				deleteSelection();
			} else if (cursor > 0) {
				pushUndo();
				int target = ctrl ? wordBoundaryLeft(cursor) : cursor - 1;
				text = text.substring(0, target) + text.substring(cursor);
				cursor = target;
				selectionAnchor = cursor;
				onTextChanged();
			}
			return true;
		}

		if (key == InputConstants.KEY_DELETE) {
			if (hasSelection()) {
				deleteSelection();
			} else if (cursor < text.length()) {
				pushUndo();
				int target = ctrl ? wordBoundaryRight(cursor) : cursor + 1;
				text = text.substring(0, cursor) + text.substring(target);
				selectionAnchor = cursor;
				onTextChanged();
			}
			return true;
		}

		if (key == InputConstants.KEY_LEFT) {
			if (!shift && hasSelection() && !ctrl) {
				cursor = Math.min(cursor, selectionAnchor);
				selectionAnchor = cursor;
			} else {
				cursor = ctrl ? wordBoundaryLeft(cursor) : Math.max(0, cursor - 1);
				if (!shift) {
					selectionAnchor = cursor;
				}
			}
			resetBlink();
			ensureCursorVisible();
			refreshCommandInfo(false);
			return true;
		}

		if (key == InputConstants.KEY_RIGHT) {
			if (!shift && hasSelection() && !ctrl) {
				cursor = Math.max(cursor, selectionAnchor);
				selectionAnchor = cursor;
			} else {
				cursor = ctrl ? wordBoundaryRight(cursor) : Math.min(text.length(), cursor + 1);
				if (!shift) {
					selectionAnchor = cursor;
				}
			}
			resetBlink();
			ensureCursorVisible();
			refreshCommandInfo(false);
			return true;
		}

		if (key == InputConstants.KEY_UP) {
			moveCursorVertical(-1, shift);
			return true;
		}

		if (key == InputConstants.KEY_DOWN) {
			moveCursorVertical(1, shift);
			return true;
		}

		if (key == InputConstants.KEY_HOME) {
			if (ctrl) {
				cursor = 0;
			} else {
				int lineStart = text.lastIndexOf('\n', Math.max(0, cursor - 1)) + 1;
				cursor = lineStart;
			}
			if (!shift) {
				selectionAnchor = cursor;
			}
			resetBlink();
			ensureCursorVisible();
			return true;
		}

		if (key == InputConstants.KEY_END) {
			if (ctrl) {
				cursor = text.length();
			} else {
				int nextNl = text.indexOf('\n', cursor);
				cursor = nextNl < 0 ? text.length() : nextNl;
			}
			if (!shift) {
				selectionAnchor = cursor;
			}
			resetBlink();
			ensureCursorVisible();
			return true;
		}

		return false;
	}

	public boolean charTyped(CharacterEvent event) {
		if (!focused || !event.isAllowedChatCharacter()) {
			return false;
		}

		insertText(event.codepointAsString());
		return true;
	}

	public void render(GuiGraphicsExtractor extractor) {
		List<LineSpan> lines = splitLines();
		boolean showGutter = Config.get().ideShowLineNumbers && lines.size() > 1;
		int gutterWidth = showGutter ? gutterWidth(lines.size()) : 0;
		int textAreaX = x + gutterWidth + PADDING_X;
		int textAreaWidth = Math.max(10, width - gutterWidth - PADDING_X * 2);

		// Background & border (scaled with configured IDE opacity)
		int editorBgAlpha = Math.round(255.0F * Math.clamp(Config.get().ideOpacity * 0.92F, 0.04F, 1.0F));
		extractor.fill(x, y, x + width, y + height, (editorBgAlpha << 24) | 0x0A0A0E);
		int borderColor = focused ? accentColor : CommandBlockTheme.COLOR_BORDER_SUBTLE;
		extractor.fill(x, y, x + width, y + 1, borderColor);
		extractor.fill(x, y + height - 1, x + width, y + height, borderColor);
		extractor.fill(x, y, x + 1, y + height, borderColor);
		extractor.fill(x + width - 1, y, x + width, y + height, borderColor);

		boolean showHBar = needsHorizontalScrollbar();
		int textBottomY = showHBar ? y + height - H_SCROLLBAR_HEIGHT - 2 : y + height - 1;

		if (showGutter) {
			extractor.fill(x + 1, y + 1, x + gutterWidth, textBottomY, 0x22FFFFFF);
			extractor.fill(x + gutterWidth, y + 1, x + gutterWidth + 1, textBottomY, CommandBlockTheme.COLOR_BORDER_SUBTLE);
		}

		int selStart = Math.min(cursor, selectionAnchor);
		int selEnd = Math.max(cursor, selectionAnchor);
		int selColor = (0x55 << 24) | (accentColor & 0x00FFFFFF);

		// Placeholder when empty
		if (text.isEmpty()) {
			String placeholder = Component.translatable("command_block_inspector.ide.placeholder").getString();
			extractor.text(font, placeholder, textAreaX, y + PADDING_Y + 1, CommandBlockTheme.COLOR_MUTED);
		}

		boolean foundCommandLine = false;
		int drawY = y + PADDING_Y - scrollY;

		extractor.enableScissor(textAreaX - 1, y + 1, x + width - 1, textBottomY);

		for (int i = 0; i < lines.size(); i++) {
			LineSpan span = lines.get(i);
			if (drawY + LINE_HEIGHT < y || drawY > textBottomY) {
				drawY += LINE_HEIGHT;
				continue;
			}
			String lineText = span.text;

			// Selection background on this line
			if (focused && selStart < selEnd) {
				int lineSelStart = Math.max(selStart, span.start);
				int lineSelEnd = Math.min(selEnd, span.end);

				if (lineSelStart < lineSelEnd || (selStart <= span.end && selEnd > span.end && lineSelStart <= span.end)) {
					int x1 = textAreaX - scrollX + font.width(lineText.substring(0, Math.max(0, lineSelStart - span.start)));
					int x2 = textAreaX - scrollX + font.width(lineText.substring(0, Math.max(0, Math.min(lineText.length(), lineSelEnd - span.start))));
					if (selEnd > span.end) {
						x2 += 4;
					}
					extractor.fill(x1, drawY, x2, drawY + LINE_HEIGHT, selColor);
				}
			}

			// Syntax highlighted text
			boolean isCommandLine = functionMode
					? !lineText.isBlank()
					: (!foundCommandLine && !lineText.isBlank());
			if (isCommandLine) {
				foundCommandLine = true;
			}

			int runX = textAreaX - scrollX;
			for (CommandBlockTheme.StyledRun run : CommandBlockTheme.highlightLine(lineText, isCommandLine)) {
				extractor.text(font, run.text(), runX, drawY + 1, run.color());
				runX += font.width(run.text());
			}

			// Blinking caret
			if (focused && cursor >= span.start && cursor <= span.end) {
				long elapsed = System.currentTimeMillis() - lastBlinkReset;
				if ((elapsed / 500L) % 2L == 0L) {
					int caretX = textAreaX - scrollX + font.width(lineText.substring(0, cursor - span.start));
					extractor.fill(caretX, drawY, caretX + 1, drawY + LINE_HEIGHT - 1, 0xFFFFFFFF);
				}
			}

			drawY += LINE_HEIGHT;
		}

		extractor.disableScissor();

		// Draw line numbers outside text scissor (clipped vertically)
		if (showGutter) {
			extractor.enableScissor(x + 1, y + 1, x + gutterWidth, textBottomY);
			int numY = y + PADDING_Y - scrollY;
			for (int i = 0; i < lines.size(); i++) {
				if (numY + LINE_HEIGHT >= y && numY <= textBottomY) {
					String num = Integer.toString(i + 1);
					int numX = x + gutterWidth - GUTTER_PADDING - font.width(num);
					extractor.text(font, num, numX, numY + 1, CommandBlockTheme.COLOR_FOOTER);
				}
				numY += LINE_HEIGHT;
			}
			extractor.disableScissor();
		}

		// Horizontal scrollbar for long commands on the currently focused block
		if (showHBar) {
			int maxScroll = maxHorizontalScroll();
			scrollX = Math.clamp(scrollX, 0, maxScroll);
			int barY = y + height - H_SCROLLBAR_HEIGHT - 1;
			int trackX = x + 2;
			int trackW = Math.max(10, width - 4);
			int contentW = maxLineWidth() + 8;
			int thumbW = Math.max(16, (int) ((float) textAreaWidth / Math.max(1, contentW) * trackW));
			int thumbX = trackX + (int) ((float) scrollX / Math.max(1, maxScroll) * (trackW - thumbW));
			extractor.fill(trackX, barY, trackX + trackW, barY + H_SCROLLBAR_HEIGHT, 0x28FFFFFF);
			extractor.fill(thumbX, barY, thumbX + thumbW, barY + H_SCROLLBAR_HEIGHT, accentColor);
		}

		// Subtle red underline bar at bottom right if Brigadier reports a syntax error while focused
		if (focused && parseError != null && !parseError.isEmpty() && !text.isBlank()) {
			extractor.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, CommandBlockTheme.COLOR_WARNING);
		}
	}

	/**
	 * Renders autocomplete suggestions or usage/error bar on top of everything else in the screen.
	 */
	public void renderSuggestionsOverlay(GuiGraphicsExtractor extractor, int screenWidth, int screenHeight, int mouseX, int mouseY) {
		if (!focused || !Config.get().ideAutocomplete) {
			return;
		}

		extractor.nextStratum();

		// Poll async suggestions if ready
		if (pendingSuggestions != null && pendingSuggestions.isDone()) {
			Suggestions resolved = pendingSuggestions.getNow(null);
			pendingSuggestions = null;
			if (resolved != null) {
				suggestions = resolved.getList();
				collapsedReplaceRange = resolved.getRange();
				suggestionIndex = 0;
				suggestionScroll = 0;
				if (!suggestions.isEmpty() && (forceShowSuggestions || !text.isBlank())) {
					suggestionsOpen = true;
				} else {
					suggestionsOpen = false;
				}
				forceShowSuggestions = false;
			}
		}

		int[] caretPos = caretScreenPos();

		if (isSuggestionsOpen()) {
			int visibleCount = Math.min(MAX_VISIBLE_SUGGESTIONS, suggestions.size());
			int maxW = 80;
			for (int i = 0; i < visibleCount; i++) {
				Suggestion s = suggestions.get(suggestionScroll + i);
				maxW = Math.max(maxW, font.width(s.getText()) + 14);
			}
			int boxW = Math.min(maxW, Math.max(100, screenWidth - 20));
			int boxH = visibleCount * SUGGESTION_ROW_HEIGHT + 4;
			int boxX = Math.max(6, Math.min(caretPos[0], screenWidth - boxW - 6));
			int boxY = caretPos[1] + LINE_HEIGHT + 2;
			if (boxY + boxH > screenHeight - 6) {
				boxY = Math.max(6, caretPos[1] - boxH - 2);
			}

			lastSuggestionBoxX = boxX;
			lastSuggestionBoxY = boxY;
			lastSuggestionBoxW = boxW;
			lastSuggestionBoxH = boxH;

			extractor.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0xEE101014);
			extractor.fill(boxX, boxY, boxX + 2, boxY + boxH, accentColor);
			extractor.fill(boxX, boxY, boxX + boxW, boxY + 1, CommandBlockTheme.COLOR_BORDER);
			extractor.fill(boxX, boxY + boxH - 1, boxX + boxW, boxY + boxH, CommandBlockTheme.COLOR_BORDER);
			extractor.fill(boxX + boxW - 1, boxY, boxX + boxW, boxY + boxH, CommandBlockTheme.COLOR_BORDER);

			for (int i = 0; i < visibleCount; i++) {
				int idx = suggestionScroll + i;
				Suggestion s = suggestions.get(idx);
				int rowY = boxY + 2 + i * SUGGESTION_ROW_HEIGHT;
				boolean selected = idx == suggestionIndex;
				boolean hovered = mouseX >= boxX + 2 && mouseX < boxX + boxW - 1
						&& mouseY >= rowY && mouseY < rowY + SUGGESTION_ROW_HEIGHT;

				if (selected) {
					extractor.fill(boxX + 2, rowY, boxX + boxW - 1, rowY + SUGGESTION_ROW_HEIGHT, 0x3DFFFFFF);
				} else if (hovered) {
					extractor.fill(boxX + 2, rowY, boxX + boxW - 1, rowY + SUGGESTION_ROW_HEIGHT, 0x22FFFFFF);
				}

				String label = font.plainSubstrByWidth(s.getText(), boxW - 12);
				int textColor = selected ? CommandBlockTheme.COLOR_GOLD : CommandBlockTheme.COLOR_LABEL;
				extractor.text(font, label, boxX + 7, rowY + 2, textColor);
			}
			return;
		}

		// Show compact syntax error or usage hint beneath the editor
		String message = (parseError != null && !parseError.isEmpty()) ? parseError : usageHint;
		if (message != null && !message.isEmpty() && !text.isBlank()) {
			int color = (parseError != null && !parseError.isEmpty())
					? CommandBlockTheme.COLOR_WARNING
					: CommandBlockTheme.COLOR_DETAIL;
			int maxW = Math.max(120, Math.min(width, screenWidth - 20));
			String fitted = font.plainSubstrByWidth(message, maxW - 14);
			int boxW = font.width(fitted) + 12;
			int boxH = 14;
			int boxX = Math.max(6, Math.min(x, screenWidth - boxW - 6));
			int boxY = y + height + 2;
			if (boxY + boxH > screenHeight - 6) {
				boxY = Math.max(6, y - boxH - 2);
			}

			extractor.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0xE6101014);
			extractor.fill(boxX, boxY, boxX + 2, boxY + boxH, color);
			extractor.text(font, fitted, boxX + 6, boxY + 3, color);
		}
	}

	private void moveSuggestionSelection(int delta) {
		if (suggestions.isEmpty()) {
			return;
		}
		suggestionIndex = Math.floorMod(suggestionIndex + delta, suggestions.size());
		if (suggestionIndex < suggestionScroll) {
			suggestionScroll = suggestionIndex;
		} else if (suggestionIndex >= suggestionScroll + MAX_VISIBLE_SUGGESTIONS) {
			suggestionScroll = suggestionIndex - MAX_VISIBLE_SUGGESTIONS + 1;
		}
	}

	private void applySelectedSuggestion() {
		if (suggestions.isEmpty() || collapsedReplaceRange == null) {
			closeSuggestions();
			return;
		}

		Suggestion chosen = suggestions.get(Math.max(0, Math.min(suggestionIndex, suggestions.size() - 1)));
		int mapLen = collapsedToEditorMap.length;
		if (mapLen == 0) {
			closeSuggestions();
			return;
		}

		int startIdx = Math.max(0, Math.min(collapsedReplaceRange.getStart(), mapLen - 1));
		int endIdx = Math.max(startIdx, Math.min(collapsedReplaceRange.getEnd(), mapLen - 1));
		int editorStart = collapsedToEditorMap[startIdx];
		int editorEnd = collapsedToEditorMap[endIdx];

		editorStart = Math.max(0, Math.min(editorStart, text.length()));
		editorEnd = Math.max(editorStart, Math.min(editorEnd, text.length()));

		pushUndo();
		text = text.substring(0, editorStart) + chosen.getText() + text.substring(editorEnd);
		cursor = editorStart + chosen.getText().length();
		selectionAnchor = cursor;
		closeSuggestions();
		onTextChanged();
	}

	private void refreshCommandInfo(boolean forceOpen) {
		parseError = null;
		usageHint = null;

		if (functionMode || !Config.get().ideAutocomplete) {
			closeSuggestions();
			return;
		}

		Minecraft minecraft = Minecraft.getInstance();
		ClientPacketListener connection = minecraft.getConnection();

		if (connection == null || (!forceOpen && text.isBlank())) {
			closeSuggestions();
			return;
		}

		if (forceOpen) {
			forceShowSuggestions = true;
		}

		SuggestionBox suggestionBox = connection.commandSuggestions();
		SuggestionContext provider = connection.getSuggestionsProvider();
		if (suggestionBox == null || provider == null) {
			closeSuggestions();
			return;
		}

		// Build collapsed command and index map from collapsed offset -> editor offset
		CollapsedMapping mapping = buildCollapsedMapping(text, cursor);
		collapsedToEditorMap = mapping.collapsedToEditor;

		StringReader reader = new StringReader(mapping.collapsed);
		if (reader.canRead() && reader.peek() == '/') {
			reader.skip();
		}

		SuggestionBox.Result result = suggestionBox.parse(reader, provider);
		ParseResults<SuggestionContext> parse = result.parseResults();
		int queryCursor = Math.max(reader.getCursor(), Math.min(mapping.collapsedCursor, mapping.collapsed.length()));

		pendingSuggestions = result.computeSuggestions(queryCursor);
		if (pendingSuggestions.isDone()) {
			Suggestions resolved = pendingSuggestions.getNow(null);
			pendingSuggestions = null;
			if (resolved != null) {
				suggestions = resolved.getList();
				collapsedReplaceRange = resolved.getRange();
				suggestionIndex = 0;
				suggestionScroll = 0;
				suggestionsOpen = !suggestions.isEmpty() && (forceOpen || cursor > 0);
				forceShowSuggestions = false;
			}
		}

		// Extract usage or error hint (only show usage when the caret is at the end of the command,
		// so focusing the start of an existing command never overlays the next row with end-of-line hints)
		if (!parse.getExceptions().isEmpty()) {
			CommandSyntaxException ex = parse.getExceptions().values().iterator().next();
			parseError = ex.getMessage();
		} else if (cursor >= text.stripTrailing().length()) {
			CommandContextBuilder<SuggestionContext> lastContext = parse.getContext().getLastChild();
			if (!lastContext.getNodes().isEmpty()) {
				CommandNode<SuggestionContext> lastNode = lastContext.getNodes().getLast().getNode();
				Map<CommandNode<SuggestionContext>, String> usage = suggestionBox.getSmartUsage(lastNode, provider);
				if (!usage.isEmpty()) {
					StringBuilder sb = new StringBuilder();
					for (String u : usage.values()) {
						if (!sb.isEmpty()) {
							sb.append(" | ");
						}
						sb.append(u);
					}
					usageHint = sb.toString();
				}
			}
		}
	}

	/**
	 * Collapses multiline text into a single-line command while recording the exact mapping back to
	 * editor character positions so applying a Brigadier suggestion preserves existing newlines!
	 */
	private static CollapsedMapping buildCollapsedMapping(String src, int editorCursor) {
		StringBuilder sb = new StringBuilder(src.length());
		int[] map = new int[src.length() + 1];
		int mappedCursor = 0;
		boolean cursorCaptured = false;

		int i = 0;
		int len = src.length();
		boolean inLeadingSpace = true;

		while (i < len) {
			if (i == editorCursor) {
				mappedCursor = sb.length();
				cursorCaptured = true;
			}

			char c = src.charAt(i);
			if (c == '\n') {
				// Collapse newline + surrounding indentation into a single space if we already have content
				int nlStart = i;
				i++;
				while (i < len && (src.charAt(i) == ' ' || src.charAt(i) == '\t')) {
					if (i == editorCursor) {
						mappedCursor = sb.length() + (inLeadingSpace ? 0 : 1);
						cursorCaptured = true;
					}
					i++;
				}
				if (!inLeadingSpace && i < len && src.charAt(i) != '\n') {
					map[sb.length()] = nlStart;
					sb.append(' ');
				}
				continue;
			}

			if (inLeadingSpace && (c == ' ' || c == '\t')) {
				i++;
				continue;
			}

			inLeadingSpace = false;
			map[sb.length()] = i;
			sb.append(c);
			i++;
		}

		map[sb.length()] = len;
		if (!cursorCaptured) {
			mappedCursor = sb.length();
		}

		int[] trimmedMap = new int[sb.length() + 1];
		System.arraycopy(map, 0, trimmedMap, 0, trimmedMap.length);
		return new CollapsedMapping(sb.toString(), mappedCursor, trimmedMap);
	}

	private void insertText(String insert) {
		pushUndo();
		int start = Math.min(cursor, selectionAnchor);
		int end = Math.max(cursor, selectionAnchor);
		String next = text.substring(0, start) + insert + text.substring(end);
		if (next.length() > MAX_LENGTH) {
			int allowed = MAX_LENGTH - (text.length() - (end - start));
			if (allowed <= 0) {
				return;
			}
			insert = insert.substring(0, Math.min(insert.length(), allowed));
			next = text.substring(0, start) + insert + text.substring(end);
		}
		text = next;
		cursor = start + insert.length();
		selectionAnchor = cursor;
		onTextChanged();
	}

	private void deleteSelection() {
		if (!hasSelection()) {
			return;
		}
		pushUndo();
		int start = Math.min(cursor, selectionAnchor);
		int end = Math.max(cursor, selectionAnchor);
		text = text.substring(0, start) + text.substring(end);
		cursor = start;
		selectionAnchor = start;
		onTextChanged();
	}

	private void onTextChanged() {
		this.height = fixedHeight > 0 ? fixedHeight : computePreferredHeight();
		resetBlink();
		ensureCursorVisible();
		if (onChange != null) {
			onChange.accept(text);
		}
		refreshCommandInfo(false);
	}

	private void pushUndo() {
		undoStack.push(new UndoSnapshot(text, cursor, selectionAnchor));
		while (undoStack.size() > MAX_UNDO) {
			undoStack.removeLast();
		}
		redoStack.clear();
	}

	private void undo() {
		if (undoStack.isEmpty()) {
			return;
		}
		redoStack.push(new UndoSnapshot(text, cursor, selectionAnchor));
		UndoSnapshot prev = undoStack.pop();
		text = prev.text;
		cursor = Math.min(prev.cursor, text.length());
		selectionAnchor = Math.min(prev.anchor, text.length());
		onTextChanged();
	}

	private void redo() {
		if (redoStack.isEmpty()) {
			return;
		}
		undoStack.push(new UndoSnapshot(text, cursor, selectionAnchor));
		UndoSnapshot next = redoStack.pop();
		text = next.text;
		cursor = Math.min(next.cursor, text.length());
		selectionAnchor = Math.min(next.anchor, text.length());
		onTextChanged();
	}

	private boolean hasSelection() {
		return cursor != selectionAnchor;
	}

	private String getSelectedText() {
		int start = Math.min(cursor, selectionAnchor);
		int end = Math.max(cursor, selectionAnchor);
		return text.substring(start, end);
	}

	private void selectWordAt(int index) {
		if (text.isEmpty()) {
			return;
		}
		int i = Math.max(0, Math.min(index, text.length() - 1));
		int start = i;
		int end = i;
		while (start > 0 && isWordChar(text.charAt(start - 1))) {
			start--;
		}
		while (end < text.length() && isWordChar(text.charAt(end))) {
			end++;
		}
		selectionAnchor = start;
		cursor = end;
	}

	private int wordBoundaryLeft(int pos) {
		int i = pos;
		while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) {
			i--;
		}
		while (i > 0 && !Character.isWhitespace(text.charAt(i - 1))) {
			i--;
		}
		return i;
	}

	private int wordBoundaryRight(int pos) {
		int i = pos;
		int len = text.length();
		while (i < len && !Character.isWhitespace(text.charAt(i))) {
			i++;
		}
		while (i < len && Character.isWhitespace(text.charAt(i))) {
			i++;
		}
		return i;
	}

	private static boolean isWordChar(char c) {
		return !Character.isWhitespace(c);
	}

	private String currentLineIndent() {
		int lineStart = text.lastIndexOf('\n', Math.max(0, cursor - 1)) + 1;
		int i = lineStart;
		while (i < cursor && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
			i++;
		}
		return text.substring(lineStart, i);
	}

	private void moveCursorVertical(int deltaLine, boolean shift) {
		List<LineSpan> lines = splitLines();
		int currentLine = 0;
		int col = 0;

		for (int i = 0; i < lines.size(); i++) {
			LineSpan span = lines.get(i);
			if (cursor >= span.start && cursor <= span.end) {
				currentLine = i;
				col = cursor - span.start;
				break;
			}
		}

		int targetLine = Math.max(0, Math.min(lines.size() - 1, currentLine + deltaLine));
		LineSpan target = lines.get(targetLine);
		cursor = target.start + Math.min(col, target.text.length());
		if (!shift) {
			selectionAnchor = cursor;
		}
		resetBlink();
		ensureCursorVisible();
		refreshCommandInfo(false);
	}

	private int indexAtPoint(double mouseX, double mouseY) {
		List<LineSpan> lines = splitLines();
		boolean showGutter = Config.get().ideShowLineNumbers && lines.size() > 1;
		int gutterWidth = showGutter ? gutterWidth(lines.size()) : 0;
		int textAreaX = x + gutterWidth + PADDING_X;

		int lineIdx = (int) Math.floor((mouseY - (y + PADDING_Y - scrollY)) / LINE_HEIGHT);
		lineIdx = Math.max(0, Math.min(lines.size() - 1, lineIdx));

		LineSpan span = lines.get(lineIdx);
		int relX = (int) Math.round(mouseX - textAreaX + scrollX);
		if (relX <= 0) {
			return span.start;
		}

		String prefix = font.plainSubstrByWidth(span.text, relX);
		int col = prefix.length();
		if (col < span.text.length()) {
			int wBefore = font.width(prefix);
			int wChar = font.width(span.text.substring(col, col + 1));
			if (relX - wBefore > wChar / 2) {
				col++;
			}
		}
		return span.start + col;
	}

	private int[] caretScreenPos() {
		List<LineSpan> lines = splitLines();
		boolean showGutter = Config.get().ideShowLineNumbers && lines.size() > 1;
		int gutterWidth = showGutter ? gutterWidth(lines.size()) : 0;
		int textAreaX = x + gutterWidth + PADDING_X;

		for (int i = 0; i < lines.size(); i++) {
			LineSpan span = lines.get(i);
			if (cursor >= span.start && cursor <= span.end) {
				int cx = textAreaX - scrollX + font.width(span.text.substring(0, cursor - span.start));
				int cy = y + PADDING_Y - scrollY + i * LINE_HEIGHT;
				return new int[] { cx, cy };
			}
		}
		return new int[] { textAreaX, y + PADDING_Y };
	}

	private void ensureCursorVisible() {
		List<LineSpan> lines = splitLines();
		boolean showGutter = Config.get().ideShowLineNumbers && lines.size() > 1;
		int gutterWidth = showGutter ? gutterWidth(lines.size()) : 0;
		int visibleW = Math.max(20, width - gutterWidth - PADDING_X * 2);

		for (int i = 0; i < lines.size(); i++) {
			LineSpan span = lines.get(i);
			if (cursor >= span.start && cursor <= span.end) {
				int caretOffset = font.width(span.text.substring(0, cursor - span.start));
				if (caretOffset - scrollX > visibleW - 6) {
					scrollX = caretOffset - visibleW + 12;
				} else if (caretOffset - scrollX < 4) {
					scrollX = Math.max(0, caretOffset - 12);
				}
				if (fixedHeight > 0) {
					int caretTop = i * LINE_HEIGHT;
					int visibleH = Math.max(LINE_HEIGHT, height - PADDING_Y * 2 - (needsHorizontalScrollbar() ? H_SCROLLBAR_HEIGHT + 2 : 0));
					if (caretTop - scrollY > visibleH - LINE_HEIGHT) {
						scrollY = Math.min(maxVerticalScroll(), caretTop - visibleH + LINE_HEIGHT);
					} else if (caretTop - scrollY < 0) {
						scrollY = Math.max(0, caretTop);
					}
				}
				break;
			}
		}
	}

	private int gutterWidth(int lineCount) {
		return font.width(Integer.toString(lineCount)) + GUTTER_PADDING * 2;
	}

	private List<LineSpan> splitLines() {
		List<LineSpan> lines = new ArrayList<>();
		int start = 0;
		int len = text.length();

		for (int i = 0; i < len; i++) {
			if (text.charAt(i) == '\n') {
				lines.add(new LineSpan(start, i, text.substring(start, i)));
				start = i + 1;
			}
		}
		lines.add(new LineSpan(start, len, text.substring(start)));
		return lines;
	}

	private void resetBlink() {
		lastBlinkReset = System.currentTimeMillis();
	}

	private static String normalize(String s) {
		return s == null ? "" : s.replace("\r\n", "\n").replace('\r', '\n');
	}

	private record LineSpan(int start, int end, String text) {
	}

	private record UndoSnapshot(String text, int cursor, int anchor) {
	}

	private record CollapsedMapping(String collapsed, int collapsedCursor, int[] collapsedToEditor) {
	}
}
