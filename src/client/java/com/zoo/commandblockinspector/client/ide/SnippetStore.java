package com.zoo.commandblockinspector.client.ide;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.zoo.commandblockinspector.CommandBlockInspector;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Persists reusable command snippets for the Command Block IDE in
 * {@code config/command-block-inspector-snippets.json}, seeded with common mapmaking templates.
 */
public final class SnippetStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("command-block-inspector-snippets.json");
	private static final Type LIST_TYPE = new TypeToken<List<Snippet>>() {}.getType();

	private static List<Snippet> snippets;

	private SnippetStore() {
	}

	public static List<Snippet> get() {
		if (snippets == null) {
			load();
		}
		return snippets;
	}

	public static void add(String label, String command) {
		if (command == null || command.isBlank()) {
			return;
		}
		String cleanCmd = CommandLayoutStore.collapseCommand(command).trim();
		String cleanLabel = (label == null || label.isBlank()) ? autoLabel(cleanCmd) : label.trim();
		get().add(0, new Snippet(cleanLabel, cleanCmd));
		save();
	}

	public static void remove(int index) {
		List<Snippet> list = get();
		if (index >= 0 && index < list.size()) {
			list.remove(index);
			save();
		}
	}

	public static void resetDefaults() {
		snippets = new ArrayList<>(defaults());
		save();
	}

	private static String autoLabel(String cmd) {
		String s = cmd.startsWith("/") ? cmd.substring(1).trim() : cmd;
		if (s.length() > 26) {
			return s.substring(0, 25) + "…";
		}
		return s;
	}

	private static void load() {
		if (Files.exists(PATH)) {
			try (Reader reader = Files.newBufferedReader(PATH, StandardCharsets.UTF_8)) {
				List<Snippet> loaded = GSON.fromJson(reader, LIST_TYPE);
				if (loaded != null) {
					snippets = new ArrayList<>();
					for (Snippet s : loaded) {
						if (s != null && s.command != null && !s.command.isBlank()) {
							String lbl = (s.label == null || s.label.isBlank()) ? autoLabel(s.command) : s.label;
							snippets.add(new Snippet(lbl, s.command));
						}
					}
					return;
				}
			} catch (IOException | JsonParseException e) {
				CommandBlockInspector.LOGGER.warn("Could not read {}, falling back to defaults", PATH, e);
			}
		}
		snippets = new ArrayList<>(defaults());
		save();
	}

	private static void save() {
		try {
			Files.createDirectories(PATH.getParent());
			try (Writer writer = Files.newBufferedWriter(PATH, StandardCharsets.UTF_8)) {
				GSON.toJson(snippets, LIST_TYPE, writer);
			}
		} catch (IOException e) {
			CommandBlockInspector.LOGGER.warn("Could not write {}", PATH, e);
		}
	}

	private static List<Snippet> defaults() {
		return List.of(
				new Snippet("Execute as @a at @s", "execute as @a at @s run "),
				new Snippet("Proximity check (5b)", "execute if entity @a[distance=..5] run "),
				new Snippet("Tellraw colored text", "tellraw @a {\"text\":\"\",\"color\":\"#FFFFFF\"}"),
				new Snippet("Actionbar title", "title @a actionbar {\"text\":\"\",\"color\":\"#FFD479\"}"),
				new Snippet("Summon tagged marker", "summon minecraft:marker ~ ~ ~ {Tags:[\"marker\"]}"),
				new Snippet("Particle burst", "particle minecraft:flame ~ ~1 ~ 0.25 0.25 0.25 0.01 12"),
				new Snippet("Play sound at @s", "playsound minecraft:entity.experience_orb.pickup master @s ~ ~ ~ 1 1"));
	}

	public static final class Snippet {
		public String label;
		public String command;

		public Snippet() {
		}

		public Snippet(String label, String command) {
			this.label = label;
			this.command = command;
		}
	}
}
