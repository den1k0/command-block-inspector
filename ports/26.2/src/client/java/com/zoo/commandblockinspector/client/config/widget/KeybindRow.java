package com.zoo.commandblockinspector.client.config.widget;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * One key binding of the mod, showing the control it belongs to, what that control does and the key
 * it is currently on.
 *
 * <p>Clicking the row makes it listen: the next key press becomes the new binding, Escape cancels and
 * Backspace or Delete leave the binding empty. A key that another control already uses is only
 * pointed out in red - it is never taken away from that control - so rebinding here can not silently
 * break an unrelated vanilla key. The changed bindings are written to {@code options.txt} right away.
 */
public class KeybindRow extends OptionRow {
	private static final int COLOR_DESCRIPTION = 0xFF9E9E9E;
	private static final int COLOR_CONFLICT = 0xFFFF6B6B;
	private static final int COLOR_KEY = 0xFFFFE08A;
	private static final int COLOR_KEY_LISTENING = 0xFFFFC24D;
	private static final int COLOR_CHIP = 0x4DFFFFFF;
	private static final int COLOR_CHIP_LISTENING = 0x66FFC24D;
	private static final int COLOR_CHIP_CONFLICT = 0x40FF6B6B;
	private static final int CHIP_HEIGHT = 12;
	private static final int CHIP_PADDING = 5;
	private static final int CHIP_MARGIN = 6;

	/** Below this height the second line is dropped and only the control name is drawn. */
	private static final int TWO_LINE_HEIGHT = 26;

	private final KeyMapping mapping;
	private final Component description;

	private boolean listening;

	public KeybindRow(int x, int y, int width, int height, KeyMapping mapping, int accent, Component description) {
		super(x, y, width, height, Component.translatable(mapping.getName()), accent);
		this.mapping = mapping;
		this.description = description;
	}

	/** Whether the row is waiting for the key that should replace the current binding. */
	public boolean isListening() {
		return listening;
	}

	/** Stops waiting without touching the binding. */
	public void cancelListening() {
		listening = false;
	}

	/** Applies the key press this row has been waiting for. */
	public void capture(KeyEvent event) {
		switch (event.key()) {
			case InputConstants.KEY_ESCAPE -> cancelListening();
			case InputConstants.KEY_BACKSPACE, InputConstants.KEY_DELETE -> apply(InputConstants.UNKNOWN);
			default -> apply(InputConstants.getKey(event));
		}
	}

	/** Returns the binding to the key it was registered with; the page saves the options afterwards. */
	public void resetToDefault() {
		cancelListening();
		mapping.setKey(mapping.getDefaultKey());
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		// The click sound already comes from AbstractWidget#mouseClicked.
		listening = true;
	}

	private void apply(InputConstants.Key key) {
		mapping.setKey(key);
		listening = false;
		Minecraft.getInstance().options.save();
	}

	@Override
	protected String valueText() {
		// Unused: this row paints itself, because the key chip takes the place of the usual value.
		return "";
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		Minecraft minecraft = Minecraft.getInstance();
		Font font = minecraft.font;
		List<KeyMapping> conflicts = conflicts(minecraft);
		int x = getX();
		int y = getY();

		extractor.fill(x, y, getRight(), getBottom(), isHovered() ? COLOR_BACKGROUND_HOVER : COLOR_BACKGROUND);
		extractor.fill(x, y, x + 2, getBottom(), listening ? COLOR_KEY_LISTENING : accent);

		String chip = chipText();
		int chipRight = getRight() - CHIP_MARGIN;
		int chipLeft = chipRight - font.width(chip) - CHIP_PADDING * 2;
		int textWidth = Math.max(20, chipLeft - x - 15);

		extractor.text(font, fit(font, getMessage().getString(), textWidth), x + 9, y + 3, COLOR_LABEL);

		if (getHeight() >= TWO_LINE_HEIGHT) {
			// Second line: what the control does, or which other controls already hold the key.
			boolean conflicted = !conflicts.isEmpty();
			Component detail = conflicted
					? Component.translatable("command_block_inspector.config.keybinding.conflict", conflictNames(conflicts))
					: description;

			extractor.text(font, fit(font, detail.getString(), textWidth), x + 9, y + 3 + font.lineHeight,
					conflicted ? COLOR_CONFLICT : COLOR_DESCRIPTION);
		}

		int chipTop = y + (getHeight() - CHIP_HEIGHT) / 2;
		extractor.fill(chipLeft, chipTop, chipRight, chipTop + CHIP_HEIGHT,
				listening ? COLOR_CHIP_LISTENING : conflicts.isEmpty() ? COLOR_CHIP : COLOR_CHIP_CONFLICT);
		extractor.text(font, chip, chipLeft + CHIP_PADDING, chipTop + (CHIP_HEIGHT - font.lineHeight) / 2 + 1,
				listening ? COLOR_KEY_LISTENING : conflicts.isEmpty() ? COLOR_KEY : COLOR_CONFLICT);
	}

	/** Text inside the chip: the current key, or a prompt while the row waits for one. */
	private String chipText() {
		return listening
				? Component.translatable("command_block_inspector.config.keybinding.listening").getString()
				: mapping.getTranslatedKeyMessage().getString();
	}

	/**
	 * The controls that would really fire together with this key.
	 *
	 * <p>Two kinds of binding are left out, and the vanilla controls screen leaves both out as well:
	 *
	 * <ul>
	 * <li>the debug controls, which only act while the debug modifier (F3) is held, so sharing a plain
	 * letter with them never clashes;</li>
	 * <li>pairs where both sides are still on the key they shipped with - which is why the creative
	 * mode toolbar activators on C and X are not reported next to our own defaults.</li>
	 * </ul>
	 */
	private List<KeyMapping> conflicts(Minecraft minecraft) {
		if (listening || mapping.isUnbound()) {
			return List.of();
		}

		List<KeyMapping> conflicts = new ArrayList<>();

		for (KeyMapping other : minecraft.options.keyMappings) {
			if (other == mapping || other.getCategory() == KeyMapping.Category.DEBUG || !other.same(mapping)) {
				continue;
			}

			if (other.isDefault() && mapping.isDefault()) {
				continue;
			}

			conflicts.add(other);
		}

		return conflicts;
	}

	/** The conflicting controls as one readable list. */
	private static String conflictNames(List<KeyMapping> conflicts) {
		StringBuilder builder = new StringBuilder();

		for (KeyMapping conflict : conflicts) {
			if (builder.length() > 0) {
				builder.append(", ");
			}

			builder.append(Component.translatable(conflict.getName()).getString());
		}

		return builder.toString();
	}

	/** Shortens text so that it can never run into the key chip. */
	private static String fit(Font font, String text, int maxWidth) {
		if (font.width(text) <= maxWidth) {
			return text;
		}

		StringBuilder builder = new StringBuilder();

		for (int i = 0; i < text.length(); i++) {
			if (font.width(builder.toString() + "\u2026") > maxWidth) {
				break;
			}

			builder.append(text.charAt(i));
		}

		return builder + "\u2026";
	}
}
