package com.zoo.commandblockinspector.client.ide;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.zoo.commandblockinspector.CommandBlockInspector;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;

/**
 * Remembers multiline command layouts locally so players can split long commands across multiple
 * lines in the IDE while Minecraft stores the collapsed single-line command in the block entity.
 */
public final class CommandLayoutStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("command-block-inspector-layouts.json");
	private static final Type MAP_TYPE = new TypeToken<LinkedHashMap<String, Entry>>() {}.getType();
	private static final int MAX_ENTRIES = 512;

	private static Map<String, Entry> entries;

	private CommandLayoutStore() {
	}

	/**
	 * Restores the saved multiline layout for {@code pos} if the block's live command still matches
	 * the collapsed form we saved; otherwise returns {@code liveCommand} unchanged.
	 */
	public static String loadLayout(BlockPos pos, String liveCommand) {
		String safe = liveCommand == null ? "" : liveCommand;
		Entry entry = map().get(key(pos));

		if (entry != null && entry.collapsed != null && entry.formatted != null
				&& entry.collapsed.equals(safe.trim())) {
			return entry.formatted;
		}

		return safe;
	}

	/** Saves a multiline layout if it actually spans multiple lines; removes single-line entries. */
	public static void saveLayout(BlockPos pos, String formattedText) {
		String key = key(pos);

		if (formattedText == null || !formattedText.contains("\n")) {
			if (map().remove(key) != null) {
				persist();
			}
			return;
		}

		String collapsed = collapseCommand(formattedText);
		Map<String, Entry> store = map();
		store.remove(key);
		store.put(key, new Entry(collapsed, formattedText));

		while (store.size() > MAX_ENTRIES) {
			String oldest = store.keySet().iterator().next();
			store.remove(oldest);
		}

		persist();
	}

	/**
	 * Collapses a multiline editor string into a single-line command suitable for Minecraft command
	 * blocks: trims per-line indentation and joins non-empty lines with a single space.
	 */
	public static String collapseCommand(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}

		if (!text.contains("\n") && !text.contains("\r")) {
			return text;
		}

		String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
		StringBuilder out = new StringBuilder();

		for (String raw : lines) {
			String trimmed = raw.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			if (!out.isEmpty()) {
				out.append(' ');
			}
			out.append(trimmed);
		}

		return out.toString();
	}

	/**
	 * Toggles formatting on a command: if already multiline, collapses it back to one line;
	 * otherwise splits {@code execute} subcommands onto indented lines for readability.
	 */
	public static String toggleFormat(String text) {
		if (text == null || text.isBlank()) {
			return text == null ? "" : text;
		}

		if (text.contains("\n")) {
			return collapseCommand(text);
		}

		return formatExecuteCommand(text.trim());
	}

	private static String formatExecuteCommand(String command) {
		String stripped = command.startsWith("/") ? command.substring(1) : command;
		if (!stripped.startsWith("execute ")) {
			return command;
		}

		StringBuilder out = new StringBuilder();
		int i = 0;
		int len = command.length();
		int braceDepth = 0;
		int bracketDepth = 0;
		char quote = 0;

		while (i < len) {
			char c = command.charAt(i);

			if (quote != 0) {
				out.append(c);
				if (c == '\\' && i + 1 < len) {
					out.append(command.charAt(++i));
				} else if (c == quote) {
					quote = 0;
				}
				i++;
				continue;
			}

			if (c == '"' || c == '\'') {
				quote = c;
				out.append(c);
				i++;
				continue;
			}

			if (c == '{') {
				braceDepth++;
			} else if (c == '}') {
				braceDepth = Math.max(0, braceDepth - 1);
			} else if (c == '[') {
				bracketDepth++;
			} else if (c == ']') {
				bracketDepth = Math.max(0, bracketDepth - 1);
			}

			if (braceDepth == 0 && bracketDepth == 0 && c == ' ') {
				String rest = command.substring(i + 1);
				if (startsWithExecuteClause(rest)) {
					out.append("\n  ");
					i++;
					continue;
				}
			}

			out.append(c);
			i++;
		}

		return out.toString();
	}

	private static boolean startsWithExecuteClause(String rest) {
		String[] clauses = {
				"as ", "at ", "positioned ", "align ", "facing ", "rotated ",
				"in ", "anchored ", "if ", "unless ", "store ", "on ", "summon ", "run "
		};

		for (String clause : clauses) {
			if (rest.startsWith(clause)) {
				return true;
			}
		}

		return false;
	}

	private static String key(BlockPos pos) {
		return pos.getX() + "," + pos.getY() + "," + pos.getZ();
	}

	private static Map<String, Entry> map() {
		if (entries == null) {
			load();
		}
		return entries;
	}

	private static void load() {
		entries = new LinkedHashMap<>();

		if (!Files.exists(PATH)) {
			return;
		}

		try (Reader reader = Files.newBufferedReader(PATH, StandardCharsets.UTF_8)) {
			Map<String, Entry> loaded = GSON.fromJson(reader, MAP_TYPE);
			if (loaded != null) {
				entries.putAll(loaded);
			}
		} catch (IOException | JsonParseException e) {
			CommandBlockInspector.LOGGER.warn("Could not read {}, starting with empty IDE layouts", PATH, e);
		}
	}

	private static void persist() {
		try {
			Files.createDirectories(PATH.getParent());
			try (Writer writer = Files.newBufferedWriter(PATH, StandardCharsets.UTF_8)) {
				GSON.toJson(entries, writer);
			}
		} catch (IOException e) {
			CommandBlockInspector.LOGGER.warn("Could not write {}", PATH, e);
		}
	}

	private static final class Entry {
		String collapsed;
		String formatted;

		Entry() {
		}

		Entry(String collapsed, String formatted) {
			this.collapsed = collapsed;
			this.formatted = formatted;
		}
	}
}
