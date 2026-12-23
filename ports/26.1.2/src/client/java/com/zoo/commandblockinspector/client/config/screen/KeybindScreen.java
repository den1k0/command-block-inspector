package com.zoo.commandblockinspector.client.config.screen;

import java.util.ArrayList;
import java.util.List;

import com.zoo.commandblockinspector.client.CommandBlockInspectorClient;
import com.zoo.commandblockinspector.client.config.widget.ActionRow;
import com.zoo.commandblockinspector.client.config.widget.KeybindRow;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Every key binding of the mod together with the action behind it, and rebinding in place: click a
 * row and press the key you want.
 *
 * <p>The keys can of course still be changed in Options - Controls like any other mod; this page
 * exists so the actions are visible next to the keys they belong to.
 */
public class KeybindScreen extends CardScreen {
	private static final int BINDING_ROWS = 5;
	/** Two lines per row: the control on top, what it does underneath. */
	private static final int TWO_LINE_ROW_HEIGHT = 28;

	private static final String[] IDS = { "toggle", "copy", "cut", "paste", "chain" };
	private static final int[] ACCENTS = { ACCENT_MAIN, ACCENT_CHAIN, ACCENT_CHAIN, ACCENT_CHAIN, ACCENT_REPEAT };

	private final List<KeybindRow> rows = new ArrayList<>();

	public KeybindScreen(Screen parent) {
		super(parent,
				Component.translatable("command_block_inspector.config.category.keybinds"),
				Component.translatable("command_block_inspector.config.subtitle.keybinds"));
	}

	/** Every binding of this mod, in the order the page lists them. */
	public static KeyMapping[] bindings() {
		return new KeyMapping[] {
				CommandBlockInspectorClient.TOGGLE_KEY,
				CommandBlockInspectorClient.COPY_KEY,
				CommandBlockInspectorClient.CUT_KEY,
				CommandBlockInspectorClient.PASTE_KEY,
				CommandBlockInspectorClient.CHAIN_KEY
		};
	}

	/** The bound keys as one line, shown as the value of this page on the main config screen. */
	public static String summary() {
		StringBuilder builder = new StringBuilder();

		for (KeyMapping mapping : bindings()) {
			builder.append(mapping.getTranslatedKeyMessage().getString()).append(", ");
		}

		return builder.length() == 0 ? "" : builder.substring(0, builder.length() - 2);
	}

	@Override
	protected int rowCount() {
		return BINDING_ROWS + 2;
	}

	@Override
	protected int preferredRowHeight() {
		return TWO_LINE_ROW_HEIGHT;
	}

	@Override
	protected void addRows() {
		rows.clear();
		KeyMapping[] mappings = bindings();

		for (int i = 0; i < mappings.length; i++) {
			KeybindRow row = new KeybindRow(rowX(), nextRowY(), rowWidth(), rowHeight(), mappings[i], ACCENTS[i],
					Component.translatable("command_block_inspector.config.keybinding." + IDS[i]));

			rows.add(row);
			addRow(row);
		}

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.keybinding.reset"), this::resetDefaults));

		addRow(new ActionRow(rowX(), nextRowY(), rowWidth(), rowHeight(),
				Component.translatable("command_block_inspector.config.back"), this::onClose));
	}

	/** Puts every binding of this mod back to the key it ships with. */
	private void resetDefaults() {
		for (KeybindRow row : rows) {
			row.resetToDefault();
		}

		if (this.minecraft != null) {
			this.minecraft.options.save();
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		for (KeybindRow row : rows) {
			if (row.isListening()) {
				// The row swallows the press, which also stops Escape from closing the page.
				row.capture(event);
				return true;
			}
		}

		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// Clicking anywhere ends the wait of a listening row; the row under the cursor may start again.
		for (KeybindRow row : rows) {
			row.cancelListening();
		}

		return super.mouseClicked(event, doubleClick);
	}
}
