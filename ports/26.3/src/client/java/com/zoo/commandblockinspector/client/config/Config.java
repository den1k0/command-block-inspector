package com.zoo.commandblockinspector.client.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.zoo.commandblockinspector.CommandBlockInspector;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.GameType;

/**
 * Stored in {@code config/command-block-inspector.json}.
 *
 * <p>The file is created on first use and rewritten whenever the player changes something, so it can
 * be edited by hand as well. Values are clamped on load, which also protects against a hand edited
 * file breaking the sliders.
 */
public final class Config {
	public static final float MIN_OPACITY = 0.05F;
	public static final float MAX_OPACITY = 1.0F;
	public static final float MIN_FADE_SPEED = 0.25F;
	public static final float MAX_FADE_SPEED = 3.0F;
	public static final float MIN_MARQUEE_SPEED = 5.0F;
	public static final float MAX_MARQUEE_SPEED = 120.0F;
	public static final float MIN_SLIDE_DISTANCE = 0.0F;
	public static final float MAX_SLIDE_DISTANCE = 160.0F;
	public static final int MIN_ICON_SIZE = 16;
	public static final int MAX_ICON_SIZE = 48;
	public static final int MIN_COMMAND_LINES = 1;
	/** The highest value is not a real limit: it means "show the whole command". */
	public static final int MAX_COMMAND_LINES = 16;
	/** 4.5 blocks is what vanilla allows for reaching a block. */
	public static final float MIN_INSPECT_RANGE = 4.5F;
	public static final float MAX_INSPECT_RANGE = 64.0F;
	public static final int MIN_IDE_CHAIN_LENGTH = 4;
	public static final int MAX_IDE_CHAIN_LENGTH = 64;
	public static final int MIN_CHAIN_STATUS_SCAN = 32;
	public static final int MAX_CHAIN_STATUS_SCAN = 512;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("command-block-inspector.json");

	private static Config instance;

	// General

	/** Master switch, also toggled by the "Toggle Command Block Inspector" key binding. */
	public boolean enabled = true;

	// Command Block IDE

	/** Replace the vanilla command block screen with the multi-block Command Block IDE. */
	public boolean useIdeScreen = true;

	/** Background opacity of the IDE card. */
	public float ideOpacity = 0.85F;

	/** Show axis-coloured block coordinates on each card in the IDE. */
	public boolean ideShowCoordinates = true;

	/** Show the last command output beneath each block's editor in the IDE. */
	public boolean ideShowLastOutput = true;

	/** Show line numbers in the gutter when a command spans multiple lines. */
	public boolean ideShowLineNumbers = true;

	/** Preserve the current line's indentation when pressing Enter in the IDE. */
	public boolean ideAutoIndent = true;

	/** Enable Brigadier command autocomplete popups and usage hints in the IDE. */
	public boolean ideAutocomplete = true;

	/** Maximum number of connected chain blocks loaded into the IDE; max value means unlimited. */
	public int ideMaxChainLength = MAX_IDE_CHAIN_LENGTH;

	/** Highlight block/region coordinates referenced by commands in the world. */
	public boolean showTargetPreview = true;

	/** Draw 3D status gizmos on empty, failed, or syntax-error blocks across the inspected chain. */
	public boolean showChainStatusGizmos = true;

	/** Maximum number of blocks around the focused block scanned for 3D chain status gizmos. */
	public int chainStatusScanLimit = 256;

	/** Show advanced chain/export/find/format tools in the Command Block IDE. */
	public boolean ideAdvancedMode = false;

	/** Background opacity of the panel. */
	public float opacity = 0.85F;

	/** Ignore other blocks when aiming: command blocks can be inspected through walls. */
	public boolean seeThroughBlocks = false;

	/** How far away a command block may be before it is ignored, in blocks. */
	public float inspectRange = 32.0F;

	// Animations

	/** Fade and slide animations for the panel. */
	public boolean animations = true;

	/** Interpolation curve used for the fade and the slide. */
	public Easing easing = Easing.SMOOTH;

	/** Multiplier for the fade in / fade out / slide durations; higher means faster. */
	public float fadeSpeed = 1.0F;

	/** How far the panel slides in, in pixels. Zero disables the sliding part. */
	public float slideDistance = 40.0F;

	// Display

	/** Scroll commands that are too long instead of cutting them off. */
	public boolean marquee = true;

	/** Scroll speed of long commands, in pixels per second. */
	public float marqueeSpeed = 30.0F;

	/** Size of the command block icon in the panel, in pixels. */
	public int iconSize = 24;

	/** How many lines the command may occupy before the last one starts scrolling. */
	public int commandLines = 1;

	// Which data lines are shown

	public boolean showCoordinates = true;
	public boolean showFacing = true;
	public boolean showAlwaysActive = true;
	public boolean showSuccessCount = true;
	public boolean showTrackOutput = true;
	public boolean showLastOutput = true;
	public boolean showUpdateLastExecution = true;
	public boolean showChainOverview = true;

	// In which game modes the panel is allowed to appear

	/** Survival and Adventure share a single switch, they behave the same way here. */
	public boolean survivalAdventureVisible = true;

	public boolean creativeVisible = true;

	/** On by default, because spectating is the mode the clipboard shortcuts are most useful in. */
	public boolean spectatorVisible = true;

	/** Whether the panel may be shown in the player's current game mode. */
	public boolean allowsGameMode(GameType gameMode) {
		return switch (gameMode) {
			case SURVIVAL, ADVENTURE -> survivalAdventureVisible;
			case CREATIVE -> creativeVisible;
			case SPECTATOR -> spectatorVisible;
			default -> true;
		};
	}

	public static Config get() {
		if (instance == null) {
			load();
		}

		return instance;
	}

	private static void load() {
		Config loaded = null;

		if (Files.exists(PATH)) {
			try (Reader reader = Files.newBufferedReader(PATH, StandardCharsets.UTF_8)) {
				loaded = GSON.fromJson(reader, Config.class);
			} catch (IOException | JsonParseException e) {
				CommandBlockInspector.LOGGER.warn("Could not read {}, falling back to defaults", PATH, e);
			}
		}

		instance = loaded != null ? loaded : new Config();
		instance.clamp();
	}

	public static void save() {
		Config config = get();
		config.clamp();

		try {
			Files.createDirectories(PATH.getParent());

			try (Writer writer = Files.newBufferedWriter(PATH, StandardCharsets.UTF_8)) {
				GSON.toJson(config, writer);
			}
		} catch (IOException e) {
			CommandBlockInspector.LOGGER.warn("Could not write {}", PATH, e);
		}
	}

	/** Keeps hand edited values inside the ranges the screens allow. */
	public void clamp() {
		opacity = clamp(opacity, MIN_OPACITY, MAX_OPACITY);
		fadeSpeed = clamp(fadeSpeed, MIN_FADE_SPEED, MAX_FADE_SPEED);
		marqueeSpeed = clamp(marqueeSpeed, MIN_MARQUEE_SPEED, MAX_MARQUEE_SPEED);
		slideDistance = clamp(slideDistance, MIN_SLIDE_DISTANCE, MAX_SLIDE_DISTANCE);
		iconSize = Math.max(MIN_ICON_SIZE, Math.min(MAX_ICON_SIZE, iconSize));
		commandLines = Math.max(MIN_COMMAND_LINES, Math.min(MAX_COMMAND_LINES, commandLines));
		inspectRange = clamp(inspectRange, MIN_INSPECT_RANGE, MAX_INSPECT_RANGE);
		ideOpacity = clamp(ideOpacity, MIN_OPACITY, MAX_OPACITY);
		ideMaxChainLength = Math.max(MIN_IDE_CHAIN_LENGTH, Math.min(MAX_IDE_CHAIN_LENGTH, ideMaxChainLength));
		chainStatusScanLimit = Math.max(MIN_CHAIN_STATUS_SCAN, Math.min(MAX_CHAIN_STATUS_SCAN, chainStatusScanLimit));

		if (easing == null) {
			easing = Easing.SMOOTH;
		}
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}
