package com.zoo.commandblockinspector.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.zoo.commandblockinspector.CommandBlockInspector;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.CommandBlockEntity;

/**
 * Shared visual language for the HUD panel, config cards and the Command Block IDE: dark
 * translucent surfaces, 2 px variant accent stripes, axis colours, syntax highlighting and block
 * texture icons.
 */
public final class CommandBlockTheme {
	/** Command block variants, coloured like the blocks themselves. */
	public static final int COLOR_IMPULSE = 0xFFE58A3A; // orange
	public static final int COLOR_CHAIN = 0xFF54C46A;   // green
	public static final int COLOR_REPEAT = 0xFFB07BE8;  // purple
	public static final int COLOR_NEUTRAL = 0xFF8A8A8A;

	/** Card & row surfaces matching CardScreen and OptionRow. */
	public static final int COLOR_CARD = 0xCC101014;
	public static final int COLOR_CARD_INNER = 0xB814141A;
	public static final int COLOR_EDITOR_BG = 0xD80A0A0E;
	public static final int COLOR_BORDER = 0x4DFFFFFF;
	public static final int COLOR_BORDER_SUBTLE = 0x26FFFFFF;
	public static final int COLOR_ROW_BG = 0x1AFFFFFF;
	public static final int COLOR_ROW_HOVER = 0x3DFFFFFF;
	public static final int COLOR_ROW_ACTIVE = 0x2EFFFFFF;

	/** Text & status colours. */
	public static final int COLOR_TITLE = 0xFFFFFFFF;
	public static final int COLOR_LABEL = 0xFFE6E6E6;
	public static final int COLOR_DETAIL = 0xFFBDBDBD;
	public static final int COLOR_MUTED = 0xFF9E9E9E;
	public static final int COLOR_FOOTER = 0xFF7A7A7A;
	public static final int COLOR_ON = 0xFF7FE08A;
	public static final int COLOR_OFF = 0xFFE08080;
	public static final int COLOR_GOLD = 0xFFFFE08A;
	public static final int COLOR_WARNING = 0xFFFF6B6B;
	public static final int COLOR_FALLBACK_BADGE = 0xFFFF3B30;

	/** Axis colours for coordinates, matching red / green / blue. */
	public static final int COLOR_AXIS_X = 0xFFFF6B6B;
	public static final int COLOR_AXIS_Y = 0xFF6BE06B;
	public static final int COLOR_AXIS_Z = 0xFF6B9BFF;

	/** Syntax highlighting palette shared between the HUD and the IDE editor. */
	public static final int COLOR_SYNTAX_DEFAULT = 0xFFFFFFFF;
	public static final int COLOR_SYNTAX_NAME = 0xFFFFD479;
	public static final int COLOR_SYNTAX_NUMBER = 0xFF7FD4FF;
	public static final int COLOR_SYNTAX_SELECTOR = 0xFFC79BFF;
	public static final int COLOR_SYNTAX_STRING = 0xFF8FE08F;
	public static final int COLOR_SYNTAX_NBT = 0xFFFFB86B;
	public static final int COLOR_SYNTAX_RESOURCE = 0xFF8FE0D0;
	public static final int COLOR_SYNTAX_TAG = 0xFFFFA0D0;
	public static final int COLOR_SYNTAX_BOOLEAN = 0xFFFF9E64;

	public static final Identifier BADGE_SPRITE = Identifier.fromNamespaceAndPath(CommandBlockInspector.MOD_ID, "powered");

	private CommandBlockTheme() {
	}

	public static int accentColor(CommandBlockEntity.Mode mode) {
		return switch (mode) {
			case REDSTONE -> COLOR_IMPULSE;
			case SEQUENCE -> COLOR_CHAIN;
			case AUTO -> COLOR_REPEAT;
		};
	}

	public static Identifier iconTexture(CommandBlockEntity.Mode mode, boolean conditional) {
		String prefix = switch (mode) {
			case REDSTONE -> "command_block";
			case SEQUENCE -> "chain_command_block";
			case AUTO -> "repeating_command_block";
		};

		return Identifier.withDefaultNamespace("block/" + prefix + (conditional ? "_conditional" : "_side"));
	}

	public static String modeDisplayName(CommandBlockEntity.Mode mode) {
		return Component.translatable("advMode.mode." + mode.name().toLowerCase(Locale.ROOT)).getString();
	}

	public static TextureAtlasSprite sprite(Identifier atlasId, Identifier spriteId) {
		try {
			TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(atlasId);
			return atlas.getSprite(spriteId);
		} catch (RuntimeException e) {
			return null;
		}
	}

	public static void drawBlockIcon(GuiGraphicsExtractor extractor, CommandBlockEntity.Mode mode, boolean conditional,
			int x, int y, int size, float alpha) {
		drawBlockIcon(extractor, mode, conditional, x, y, size, alpha, false);
	}

	/**
	 * Draws the command block side/conditional texture. When {@code pointDown} is true (used in the
	 * vertical IDE chain list), rotates the sprite 180° so the arrow points down into the next block.
	 */
	public static void drawBlockIcon(GuiGraphicsExtractor extractor, CommandBlockEntity.Mode mode, boolean conditional,
			int x, int y, int size, float alpha, boolean pointDown) {
		TextureAtlasSprite sprite = sprite(AtlasIds.BLOCKS, iconTexture(mode, conditional));

		if (sprite != null) {
			if (pointDown) {
				var pose = extractor.pose();
				pose.pushMatrix();
				pose.translate(x + size / 2.0F, y + size / 2.0F);
				pose.rotate((float) Math.PI);
				pose.translate(-size / 2.0F, -size / 2.0F);
				extractor.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, 0, 0, size, size, withAlpha(0xFFFFFFFF, alpha));
				pose.popMatrix();
			} else {
				extractor.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, size, size, withAlpha(0xFFFFFFFF, alpha));
			}
		} else {
			extractor.fill(x, y, x + size, y + size, withAlpha(accentColor(mode), alpha));
		}
	}

	/**
	 * Crisp active-running indicator for Repeating command blocks (shown when Always Active or
	 * powered by redstone): dark frame, vivid red border and a pulsing hot red-white core so it
	 * stands out cleanly against the purple repeating block.
	 */
	public static void drawRunningBadge(GuiGraphicsExtractor extractor, int iconX, int iconY, int iconSize, int badgeSize,
			float alpha, long now, boolean animate) {
		float pulse = animate
				? 0.55F + 0.45F * (float) Math.sin(now / 380.0 * Math.PI)
				: 1.0F;
		int size = Math.max(7, badgeSize);
		int x = iconX + iconSize - size + 2;
		int y = iconY - 2;

		// Dark backing + vivid red ring
		extractor.fill(x, y, x + size, y + size, withAlpha(0xE6101014, alpha));
		int borderColor = withAlpha(COLOR_FALLBACK_BADGE, alpha * (0.75F + 0.25F * pulse));
		extractor.fill(x, y, x + size, y + 1, borderColor);
		extractor.fill(x, y + size - 1, x + size, y + size, borderColor);
		extractor.fill(x, y, x + 1, y + size, borderColor);
		extractor.fill(x + size - 1, y, x + size, y + size, borderColor);

		// Bright pulsing core
		int inset = 2;
		int coreColor = withAlpha(0xFFFFD0CC, alpha * pulse);
		extractor.fill(x + inset, y + inset, x + size - inset, y + size - inset, coreColor);
	}

	/** Colour of a single command word, by its shape. */
	public static int tokenColor(String token, boolean isName) {
		if (token.isEmpty()) {
			return COLOR_SYNTAX_DEFAULT;
		}

		if (isName) {
			return COLOR_SYNTAX_NAME;
		}

		char start = token.charAt(0);

		if (start == '@') {
			return COLOR_SYNTAX_SELECTOR;
		}
		if (start == '#') {
			return COLOR_SYNTAX_TAG;
		}
		if (start == '"' || start == '\'') {
			return COLOR_SYNTAX_STRING;
		}
		if (start == '{' || start == '[') {
			return COLOR_SYNTAX_NBT;
		}
		if (start == '~' || start == '^' || start == '.' || start == '-' || Character.isDigit(start)) {
			return COLOR_SYNTAX_NUMBER;
		}
		if (token.equals("true") || token.equals("false")) {
			return COLOR_SYNTAX_BOOLEAN;
		}
		if (token.indexOf(':') > 0) {
			return COLOR_SYNTAX_RESOURCE;
		}

		return COLOR_SYNTAX_DEFAULT;
	}

	/**
	 * Splits a line of command text into syntax-coloured runs while preserving exact whitespace, so
	 * an editor can draw each run sequentially without changing character widths.
	 */
	public static List<StyledRun> highlightLine(String line, boolean firstNonEmptyTokenIsCommand) {
		List<StyledRun> runs = new ArrayList<>();

		if (line.isEmpty()) {
			return runs;
		}

		// .mcfunction comment lines
		String trimmed = line.stripLeading();
		if (trimmed.startsWith("#")) {
			runs.add(new StyledRun(line, 0xFF7D8C7D));
			return runs;
		}

		boolean expectCommandName = firstNonEmptyTokenIsCommand;
		int i = 0;
		int len = line.length();

		while (i < len) {
			char c = line.charAt(i);

			if (Character.isWhitespace(c)) {
				int start = i;
				while (i < len && Character.isWhitespace(line.charAt(i))) {
					i++;
				}
				runs.add(new StyledRun(line.substring(start, i), COLOR_SYNTAX_DEFAULT));
				continue;
			}

			// Quoted string literal on this line
			if (c == '"' || c == '\'') {
				int start = i;
				char quote = c;
				i++;
				while (i < len) {
					char ch = line.charAt(i);
					if (ch == '\\' && i + 1 < len) {
						i += 2;
						continue;
					}
					i++;
					if (ch == quote) {
						break;
					}
				}
				runs.add(new StyledRun(line.substring(start, i), COLOR_SYNTAX_STRING));
				expectCommandName = false;
				continue;
			}

			int start = i;
			while (i < len && !Character.isWhitespace(line.charAt(i))) {
				i++;
			}

			String token = line.substring(start, i);
			int color = tokenColor(token, expectCommandName);
			expectCommandName = false;
			runs.add(new StyledRun(token, color));
		}

		return runs;
	}

	public static int withAlpha(int color, float alpha) {
		int a = Math.round(((color >>> 24) & 0xFF) * Math.clamp(alpha, 0.0F, 1.0F));
		return (a << 24) | (color & 0x00FFFFFF);
	}

	public record StyledRun(String text, int color) {
	}
}
