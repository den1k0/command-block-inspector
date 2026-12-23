package com.zoo.commandblockinspector.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.zoo.commandblockinspector.CommandBlockInspector;
import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.ide.ChainDiscoverer;
import com.zoo.commandblockinspector.client.ide.CommandBlockIdeScreen;
import com.zoo.commandblockinspector.client.ide.StructureBlockIdeScreen;
import com.zoo.commandblockinspector.client.ide.StructureHelper;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.screens.inventory.CommandBlockEditScreen;
import net.minecraft.client.gui.screens.inventory.StructureBlockEditScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.data.AtlasIds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.vehicle.minecart.MinecartCommandBlock;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.JigsawBlockEntity;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.StructureMode;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the command, the variant icon and the selected block data of the command block the crosshair
 * is pointing at, plus an outline around that block in the world.
 *
 * <p>In 26.1.2 HUD elements do not get a {@code GuiGraphics}: they extract their render state into a
 * {@link GuiGraphicsExtractor} ({@code Gui.extractRenderState}). Because that also means there is no
 * persistent frame buffer to animate against, all timing is done from
 * {@link DeltaTracker#getRealtimeDeltaTicks()} plus a wall clock timestamp, and every colour is
 * faded manually through its alpha channel.
 *
 * <p>Lines are built from coloured segments, which is what allows the coordinates to use one colour
 * per axis and the command to be syntax highlighted.
 */
public final class CommandBlockHudElement implements HudElement {
	private static final int COLOR_DETAIL = 0xFFBDBDBD;
	private static final int COLOR_JIGSAW = 0xFF63C5DA;
	private static final int COLOR_MUTED = 0xFF9E9E9E;
	private static final int COLOR_LAST_OUTPUT = 0xFF8C8C8C;
	private static final int COLOR_FALLBACK_BADGE = 0xFFFF3B30;
	private static final int COLOR_BACKGROUND_RGB = 0x101010;

	/** Axis colours for the coordinates line, matching the usual red / green / blue convention. */
	private static final int COLOR_AXIS_X = 0xFFFF6B6B;
	private static final int COLOR_AXIS_Y = 0xFF6BE06B;
	private static final int COLOR_AXIS_Z = 0xFF6B9BFF;

	/** Syntax highlighting, in the spirit of the colours vanilla uses in chat. */
	private static final int COLOR_SYNTAX_DEFAULT = 0xFFFFFFFF;
	private static final int COLOR_SYNTAX_NAME = 0xFFFFD479;
	private static final int COLOR_SYNTAX_NUMBER = 0xFF7FD4FF;
	private static final int COLOR_SYNTAX_SELECTOR = 0xFFC79BFF;
	private static final int COLOR_SYNTAX_STRING = 0xFF8FE08F;
	private static final int COLOR_SYNTAX_NBT = 0xFFFFB86B;
	private static final int COLOR_SYNTAX_RESOURCE = 0xFF8FE0D0;
	private static final int COLOR_SYNTAX_TAG = 0xFFFFA0D0;
	private static final int COLOR_SYNTAX_BOOLEAN = 0xFFFF9E64;
	private static final int COLOR_WARNING = 0xFFFF6B6B;

	/** Command block variants, coloured like the blocks themselves. */
	private static final int COLOR_IMPULSE = 0xFFE58A3A; // orange
	private static final int COLOR_CHAIN = 0xFF54C46A; // green
	private static final int COLOR_REPEAT = 0xFFB07BE8; // purple

	private static final int MAX_CONTENT_WIDTH = 460;
	private static final int TOP_MARGIN = 4;
	private static final int PADDING_X = 5;
	private static final int PADDING_Y = 4;
	private static final int ACCENT_WIDTH = 2;
	private static final int ICON_GAP = 6;
	private static final int BADGE_SIZE = 12;

	/**
	 * The powered badge is a normal GUI sprite. Vanilla's {@code minecraft:gui} atlas stitches every
	 * namespace's {@code textures/gui/sprites} directory, so our sprite is simply
	 * {@code command_block_inspector:powered} there - no extra atlas definition needed.
	 */
	private static final Identifier BADGE_SPRITE = Identifier.fromNamespaceAndPath(CommandBlockInspector.MOD_ID, "powered");

	/** Vanilla's own warning icon, shown over the block icon when the command would not run. */
	private static final Identifier WARNING_SPRITE = Identifier.withDefaultNamespace("dialog/warning_button");

	private static final float FADE_IN_MS = 180.0F;
	private static final float FADE_OUT_MS = 150.0F;
	private static final float SLIDE_MS = 220.0F;
	private static final float POWERED_FADE_MS = 220.0F;
	private static final float MARQUEE_PAUSE_MS = 900.0F;
	private static final float PULSE_PERIOD_MS = 800.0F;

	/** How often the block entity tag is re-read while the crosshair stays on the same block. */
	private static final long TAG_REFRESH_MS = 500L;

	/** What is currently on screen, kept while the panel fades out. */
	private Snapshot shown;
	private long shownSinceNanos;
	private long marqueeSinceNanos;
	private long lastFrameNanos;
	private float visibility;
	private float poweredPulse;

	/** UpdateLastExecution and chain overview are cached briefly while aiming at the same block. */
	private BlockPos tagPos;
	private long tagReadAt;
	private boolean updateLastExecution = true;
	private int cachedChainIndex;
	private int[] cachedChainColors = new int[0];

	/** Where to draw the extra see-through command block outline this frame, or {@code null}. */
	private static BlockPos highlightTarget;
	private static int highlightColor = COLOR_IMPULSE;
	private static Direction highlightFacing;
	private static String highlightCommand;

	/** Where the clipboard shortcuts may act, only set for players allowed to edit command blocks. */
	private static BlockPos clipboardTarget;

	/** Inspected Structure Block position (for Ctrl+C / Ctrl+V settings copy/paste), or {@code null}. */
	private static BlockPos structureTarget;

	/** Read by the level render event to know which command block to outline through walls. */
	public static BlockPos outlineTarget() {
		return highlightTarget;
	}

	/** Accent colour for the extra see-through command block outline. */
	public static int outlineColor() {
		return highlightColor;
	}

	/** Facing direction of the inspected command block, or {@code null}. */
	public static Direction outlineFacing() {
		return highlightFacing;
	}

	/** Command of the inspected command block (for target coordinate preview), or {@code null}. */
	public static String outlineCommand() {
		return highlightCommand;
	}

	/** Block the cut / copy / paste shortcuts apply to, or {@code null} when there is none. */
	public static BlockPos clipboardTarget() {
		return clipboardTarget;
	}

	/** Structure block the copy/paste shortcuts apply to, or {@code null} when there is none. */
	public static BlockPos structureTarget() {
		return structureTarget;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor extractor, DeltaTracker deltaTracker) {
		// Cleared every frame and set again below, so every early return drops both targets.
		highlightTarget = null;
		highlightFacing = null;
		highlightCommand = null;
		clipboardTarget = null;
		structureTarget = null;

		Config config = Config.get();
		Minecraft minecraft = Minecraft.getInstance();
		long now = System.currentTimeMillis();
		long nowNanos = System.nanoTime();
		// Use System.nanoTime() rather than DeltaTracker's millisecond timer so high frame rates
		// (500+ FPS, <2 ms/frame) never lose sub-millisecond time or slow down animations.
		float deltaMs = lastFrameNanos == 0L
				? 0.0F
				: Math.clamp((nowNanos - lastFrameNanos) / 1_000_000.0F, 0.0F, 100.0F);
		lastFrameNanos = nowNanos;
		float speedScale = 1.0F / Math.clamp(config.fadeSpeed, Config.MIN_FADE_SPEED, Config.MAX_FADE_SPEED);

		Snapshot current = config.enabled ? capture(minecraft) : null;

		if (current != null) {
			if (shown == null) {
				// Only a genuine appearance animates. Aiming from one command block straight at the
				// next one keeps the panel where it is and just swaps the contents.
				shownSinceNanos = nowNanos;
				marqueeSinceNanos = nowNanos;
				visibility = config.animations ? 0.0F : 1.0F;
				poweredPulse = 0.0F;
			} else if (!current.command().equals(shown.command())) {
				// A different command starts scrolling from the beginning again.
				marqueeSinceNanos = nowNanos;
			}

			shown = current;
		}

		if (shown == null) {
			return;
		}

		if (!config.animations) {
			visibility = current != null ? 1.0F : 0.0F;
			poweredPulse = shown.powered() ? 1.0F : 0.0F;
		} else {
			if (current != null) {
				visibility = Math.min(1.0F, visibility + deltaMs / (FADE_IN_MS * speedScale));
			} else {
				visibility = Math.max(0.0F, visibility - deltaMs / (FADE_OUT_MS * speedScale));
			}

			float pulseTarget = shown.powered() ? 1.0F : 0.0F;
			float step = deltaMs / POWERED_FADE_MS;

			poweredPulse = pulseTarget > poweredPulse
					? Math.min(pulseTarget, poweredPulse + step)
					: Math.max(pulseTarget, poweredPulse - step);
		}

		if (visibility <= 0.002F) {
			// Fully faded out: drop the snapshot so the next target animates in again.
			shown = null;
			return;
		}

		// The chosen easing curve shapes both the fade and the slide.
		float alpha = config.animations ? config.easing.apply(visibility) : visibility;

		// Drawn as an extra see-through gizmo outline without replacing vanilla's block outline.
		highlightTarget = shown.kind() == TargetKind.MINECART_COMMAND_BLOCK ? null : shown.pos();
		highlightColor = snapshotAccent(shown);
		highlightFacing = shown.facing();
		highlightCommand = (shown.hasCommand() && shown.permitted()) ? shown.command() : null;
		clipboardTarget = (shown.kind() == TargetKind.COMMAND_BLOCK && shown.permitted()) ? shown.pos() : null;
		structureTarget = (shown.kind() == TargetKind.STRUCTURE_BLOCK && shown.permitted()) ? shown.pos() : null;

		Font font = minecraft.font;
		int iconSize = Math.clamp(config.iconSize, Config.MIN_ICON_SIZE, Config.MAX_ICON_SIZE);
		int reserved = PADDING_X * 2 + ACCENT_WIDTH + iconSize + ICON_GAP;
		int maxTextWidth = Math.max(40, Math.min(MAX_CONTENT_WIDTH, extractor.guiWidth() - reserved - TOP_MARGIN * 2));

		// Every line has to stay on screen, even when the command is allowed to use as many lines as
		// it needs.
		int screenLineLimit = Math.max(1, (extractor.guiHeight() - 60) / (font.lineHeight + 1));

		List<Line> lines = buildLines(font, maxTextWidth, config, screenLineLimit);
		render(extractor, font, lines, maxTextWidth, alpha, now, nowNanos, speedScale, iconSize, config);
	}

	/** Collects the values of the block the player is aiming at, or {@code null} if there is none. */
	private Snapshot capture(Minecraft minecraft) {
		Config config = Config.get();
		LocalPlayer player = minecraft.player;

		if (minecraft.level == null || player == null
				|| minecraft.gui.screen() instanceof CommandBlockIdeScreen
				|| minecraft.gui.screen() instanceof CommandBlockEditScreen
				|| minecraft.gui.screen() instanceof StructureBlockIdeScreen
				|| minecraft.gui.screen() instanceof StructureBlockEditScreen) {
			return null;
		}

		// Optional restriction: only show the panel in the game modes the player allowed.
		MultiPlayerGameMode gameMode = minecraft.gameMode;
		GameType gameType = gameMode == null ? null : gameMode.getPlayerMode();

		if (gameType != null && !config.allowsGameMode(gameType)) {
			return null;
		}

		PermissionSet permissions = player.permissions();
		boolean permitted = permissions != null && permissions.hasPermission(Permissions.COMMANDS_GAMEMASTER);

		// Entity crosshair check first for Command Block Minecarts
		if (minecraft.hitResult instanceof EntityHitResult entityHit
				&& entityHit.getEntity() instanceof MinecartCommandBlock minecart) {
			Camera camera = minecraft.gameRenderer.mainCamera();
			if (!camera.isInitialized() || camera.position().distanceTo(entityHit.getLocation()) <= config.inspectRange) {
				BaseCommandBlock cmd = minecart.getCommandBlock();
				String raw = cmd.getCommand();
				String input = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
				Component lastOut = cmd.getLastOutput();
				return new Snapshot(
						TargetKind.MINECART_COMMAND_BLOCK,
						minecart.blockPosition().immutable(),
						CommandBlockEntity.Mode.REDSTONE,
						false,
						false,
						false,
						cmd.getSuccessCount(),
						cmd.isTrackOutput(),
						input,
						lastOut == null ? "" : lastOut.getString().trim(),
						permitted,
						null,
						true,
						0,
						new int[0],
						null);
			}
		}

		BlockPos pos = config.seeThroughBlocks
				? findTargetThroughBlocks(minecraft, config.inspectRange)
				: crosshairTarget(minecraft, config.inspectRange);

		if (pos == null) {
			return null;
		}

		BlockEntity blockEntity = minecraft.level.getBlockEntity(pos);

		if (blockEntity instanceof StructureBlockEntity structureBlock) {
			String name = structureBlock.getStructureName() == null ? "" : structureBlock.getStructureName().trim();
			BlockPos off = structureBlock.getStructurePos();
			Vec3i sz = structureBlock.getStructureSize();
			String detail = String.format(Locale.ROOT, "Offset: %d %d %d | Size: %dx%dx%d | Entities: %s",
					off.getX(), off.getY(), off.getZ(),
					sz.getX(), sz.getY(), sz.getZ(),
					bool(!structureBlock.isIgnoreEntities()));
			return new Snapshot(
					TargetKind.STRUCTURE_BLOCK,
					pos.immutable(),
					CommandBlockEntity.Mode.REDSTONE,
					false,
					false,
					false,
					0,
					false,
					name,
					detail,
					permitted,
					null,
					true,
					0,
					new int[0],
					structureBlock.getMode());
		}

		if (blockEntity instanceof JigsawBlockEntity jigsaw) {
			String pool = jigsaw.getPool() != null ? jigsaw.getPool().identifier().toString() : "";
			String name = jigsaw.getName() != null ? jigsaw.getName().toString() : "";
			String target = jigsaw.getTarget() != null ? jigsaw.getTarget().toString() : "";
			String finalState = jigsaw.getFinalState() == null ? "" : jigsaw.getFinalState();
			String joint = jigsaw.getJoint() != null ? jigsaw.getJoint().getSerializedName() : "";
			String detail = String.format(Locale.ROOT, "Name: %s -> %s | Final: %s | Joint: %s",
					name, target, finalState, joint);
			return new Snapshot(
					TargetKind.JIGSAW_BLOCK,
					pos.immutable(),
					CommandBlockEntity.Mode.REDSTONE,
					false,
					false,
					false,
					0,
					false,
					pool,
					detail,
					permitted,
					null,
					true,
					0,
					new int[0],
					null);
		}

		if (!(blockEntity instanceof CommandBlockEntity commandBlock)) {
			return null;
		}

		// The direction the block faces comes from the block state; all three variants share it.
		BlockState state = minecraft.level.getBlockState(pos);
		Direction facing = state.hasProperty(CommandBlock.FACING) ? state.getValue(CommandBlock.FACING) : null;
		readTagFlags(minecraft, pos.immutable(), commandBlock);

		BaseCommandBlock command = commandBlock.getCommandBlock();
		String text = command.getCommand();

		// Collapse runs of whitespace (including newlines pasted into the block) so that both the
		// display and the parse see the same canonical form.
		String input = text == null ? "" : text.trim().replaceAll("\\s+", " ");
		Component lastOutput = command.getLastOutput();

		boolean repeatingActive = commandBlock.getMode() == CommandBlockEntity.Mode.AUTO
				&& (commandBlock.isAutomatic() || commandBlock.isPowered() || minecraft.level.hasNeighborSignal(pos));

		return new Snapshot(
				TargetKind.COMMAND_BLOCK,
				pos.immutable(),
				commandBlock.getMode(),
				commandBlock.isConditional(),
				repeatingActive,
				commandBlock.isAutomatic(),
				command.getSuccessCount(),
				command.isTrackOutput(),
				input,
				lastOutput == null ? "" : lastOutput.getString().trim(),
				permitted,
				facing,
				updateLastExecution,
				cachedChainIndex,
				cachedChainColors,
				null);
	}

	/** Occluded raycast along the camera view ray up to {@code range}, respecting solid walls. */
	private static BlockPos crosshairTarget(Minecraft minecraft, double range) {
		Camera camera = minecraft.gameRenderer.mainCamera();
		if (camera.isInitialized() && minecraft.level != null && minecraft.player != null) {
			Vec3 eye = camera.position();
			Vec3 end = eye.add(toVec(camera.forwardVector()).scale(range));
			BlockHitResult hit = minecraft.level.clip(
					new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, minecraft.player));
			return hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : null;
		}

		if (!(minecraft.hitResult instanceof BlockHitResult hitResult) || hitResult.getType() != HitResult.Type.BLOCK) {
			return null;
		}
		return hitResult.getBlockPos();
	}

	/**
	 * Marches along the view ray and returns the first command block it meets, ignoring every other
	 * block. Only used when see through mode is enabled.
	 */
	private static BlockPos findTargetThroughBlocks(Minecraft minecraft, double range) {
		Camera camera = minecraft.gameRenderer.mainCamera();

		if (!camera.isInitialized()) {
			return null;
		}

		Vec3 eye = camera.position();
		Vec3 look = toVec(camera.forwardVector());
		int stepX = look.x > 0 ? 1 : (look.x < 0 ? -1 : 0);
		int stepY = look.y > 0 ? 1 : (look.y < 0 ? -1 : 0);
		int stepZ = look.z > 0 ? 1 : (look.z < 0 ? -1 : 0);

		if (stepX == 0 && stepY == 0 && stepZ == 0) {
			return null;
		}

		// Amanatides and Woo voxel traversal: every block the ray really passes through is visited
		// exactly once, so even a block that is only clipped at a corner cannot be missed.
		double deltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / look.x);
		double deltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / look.y);
		double deltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / look.z);
		int x = Mth.floor(eye.x);
		int y = Mth.floor(eye.y);
		int z = Mth.floor(eye.z);
		double maxX = stepX == 0 ? Double.POSITIVE_INFINITY : (stepX > 0 ? x + 1 - eye.x : eye.x - x) * deltaX;
		double maxY = stepY == 0 ? Double.POSITIVE_INFINITY : (stepY > 0 ? y + 1 - eye.y : eye.y - y) * deltaY;
		double maxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : (stepZ > 0 ? z + 1 - eye.z : eye.z - z) * deltaZ;
		double travelled = 0.0;
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		while (travelled <= range) {
			cursor.set(x, y, z);

			BlockEntity be = minecraft.level.getBlockEntity(cursor);
			if (be instanceof CommandBlockEntity
					|| be instanceof StructureBlockEntity
					|| be instanceof JigsawBlockEntity) {
				return cursor.immutable();
			}

			if (maxX <= maxY && maxX <= maxZ) {
				x += stepX;
				travelled = maxX;
				maxX += deltaX;
			} else if (maxY <= maxZ) {
				y += stepY;
				travelled = maxY;
				maxY += deltaY;
			} else {
				z += stepZ;
				travelled = maxZ;
				maxZ += deltaZ;
			}
		}

		return null;
	}

	/**
	 * {@code UpdateLastExecution} only exists in the block entity tag, so it is read from the
	 * serialised data. The result is cached, because the value does not change every frame.
	 */
	private void readTagFlags(Minecraft minecraft, BlockPos pos, CommandBlockEntity commandBlock) {
		long now = System.currentTimeMillis();

		if (!pos.equals(tagPos) || now - tagReadAt > TAG_REFRESH_MS) {
			tagPos = pos;
			tagReadAt = now;

			try {
				CompoundTag tag = commandBlock.saveWithoutMetadata(minecraft.level.registryAccess());
				updateLastExecution = tag.getBooleanOr("UpdateLastExecution", true);
			} catch (RuntimeException e) {
				// Behave like a freshly placed command block if the tag cannot be read.
				updateLastExecution = true;
			}

			// Compute full chain position & variant colours for the compact HUD chain strip
			List<BlockPos> chain = ChainDiscoverer.discoverFullChain(minecraft.level, pos);
			if (chain.size() > 1) {
				int[] colors = new int[chain.size()];
				int foundIdx = 0;
				for (int i = 0; i < chain.size(); i++) {
					BlockPos p = chain.get(i);
					if (p.equals(pos)) {
						foundIdx = i;
					}
					if (minecraft.level.getBlockEntity(p) instanceof CommandBlockEntity cbe) {
						colors[i] = accentColor(cbe.getMode());
					} else {
						colors[i] = COLOR_CHAIN;
					}
				}
				cachedChainIndex = foundIdx;
				cachedChainColors = colors;
			} else {
				cachedChainIndex = 0;
				cachedChainColors = new int[0];
			}
		}
	}

	private List<Line> buildLines(Font font, int maxTextWidth, Config config, int screenLineLimit) {
		List<Line> lines = new ArrayList<>();

		if (!shown.permitted()) {
			lines.add(line(tr("command_block_inspector.no_permission"), COLOR_MUTED));
			return lines;
		}

		if (shown.kind() == TargetKind.STRUCTURE_BLOCK) {
			lines.add(line(tr("command_block_inspector.structure.title") + " - " + structureModeName(shown.structureMode()),
					StructureHelper.COLOR_STRUCTURE));
			String name = shown.command().isEmpty() ? "(unnamed)" : shown.command();
			lines.add(line(name, shown.command().isEmpty() ? COLOR_MUTED : COLOR_SYNTAX_RESOURCE));
			if (config.showCoordinates) {
				lines.add(coordinatesLine(shown.pos()));
			}
			if (!shown.lastOutput().isEmpty()) {
				lines.add(line(shown.lastOutput(), COLOR_DETAIL));
			}
			return lines;
		}

		if (shown.kind() == TargetKind.JIGSAW_BLOCK) {
			lines.add(line(tr("command_block_inspector.jigsaw.title"), COLOR_JIGSAW));
			String pool = shown.command().isEmpty() ? "(empty pool)" : "Pool: " + shown.command();
			lines.add(line(pool, shown.command().isEmpty() ? COLOR_MUTED : COLOR_SYNTAX_RESOURCE));
			if (config.showCoordinates) {
				lines.add(coordinatesLine(shown.pos()));
			}
			if (!shown.lastOutput().isEmpty()) {
				for (String detail : wrap(font, List.of(shown.lastOutput().split(" \\| ")), maxTextWidth)) {
					lines.add(line(detail, COLOR_DETAIL));
				}
			}
			return lines;
		}

		if (shown.kind() == TargetKind.MINECART_COMMAND_BLOCK) {
			lines.add(line(tr("command_block_inspector.minecart.title"), COLOR_IMPULSE));
			lines.addAll(buildCommandLines(font, maxTextWidth, config, screenLineLimit));
			if (config.showCoordinates) {
				lines.add(coordinatesLine(shown.pos()));
			}
			if (config.showLastOutput && !shown.lastOutput().isEmpty()) {
				lines.add(line(tr("command_block_inspector.last_output", shown.lastOutput()), COLOR_LAST_OUTPUT));
			}
			return lines;
		}

		if (config.showChainOverview && shown.chainColors().length > 1) {
			lines.add(new Line(List.of(
					new Segment(tr("command_block_inspector.title") + " - " + modeName(shown), accentColor(shown.mode())),
					new Segment("  [" + (shown.chainIndex() + 1) + "/" + shown.chainColors().length + "]", CommandBlockTheme.COLOR_GOLD)), false));
		} else {
			lines.add(line(tr("command_block_inspector.title") + " - " + modeName(shown), accentColor(shown.mode())));
		}
		lines.addAll(buildCommandLines(font, maxTextWidth, config, screenLineLimit));

		if (config.showCoordinates) {
			lines.add(coordinatesLine(shown.pos()));
		}

		List<String> details = new ArrayList<>();
		if (config.showFacing && shown.facing() != null) {
			details.add(tr("command_block_inspector.facing", facingName(shown.facing())));
		}
		if (config.showAlwaysActive) {
			details.add(tr("command_block_inspector.always_active", bool(shown.alwaysActive())));
		}
		if (config.showSuccessCount) {
			details.add(tr("command_block_inspector.success_count", shown.successCount()));
		}
		if (config.showTrackOutput) {
			details.add(tr("command_block_inspector.track_output", bool(shown.trackOutput())));
		}
		if (config.showUpdateLastExecution) {
			details.add(tr("command_block_inspector.update_last_execution", bool(shown.updateLastExecution())));
		}

		for (String detail : wrap(font, details, maxTextWidth)) {
			lines.add(line(detail, COLOR_DETAIL));
		}

		if (config.showLastOutput && !shown.lastOutput().isEmpty()) {
			lines.add(line(tr("command_block_inspector.last_output", shown.lastOutput()), COLOR_LAST_OUTPUT));
		}

		return lines;
	}

	/**
	 * Wraps the command over up to {@code commandLines} lines at word boundaries and colours every
	 * word. The highest setting is not a limit: it shows the whole command, bounded only by the number
	 * of lines that fit on the screen.
	 */
	private List<Line> buildCommandLines(Font font, int maxTextWidth, Config config, int screenLineLimit) {
		List<Line> lines = new ArrayList<>();
		String command = shown.command();

		if (command.isEmpty()) {
			lines.add(line(tr("command_block_inspector.no_command"), COLOR_MUTED));
			return lines;
		}

		String[] words = command.split("\\s+");
		int allowed = Math.clamp(config.commandLines, Config.MIN_COMMAND_LINES, Config.MAX_COMMAND_LINES);
		int limit = allowed >= Config.MAX_COMMAND_LINES ? screenLineLimit : allowed;

		List<int[]> groups = new ArrayList<>();
		int first = 0;
		int width = 0;

		for (int i = 0; i < words.length; i++) {
			int wordWidth = font.width(words[i]) + (i == first ? 0 : font.width(" "));

			if (i > first && width + wordWidth > maxTextWidth && groups.size() < limit - 1) {
				groups.add(new int[] { first, i });
				first = i;
				wordWidth = font.width(words[i]);
			}

			width = i == first ? wordWidth : width + wordWidth;
		}

		groups.add(new int[] { first, words.length });

		for (int g = 0; g < groups.size(); g++) {
			int[] group = groups.get(g);
			List<Segment> segments = new ArrayList<>();

			for (int i = group[0]; i < group[1]; i++) {
				if (i > group[0]) {
					segments.add(new Segment(" ", COLOR_SYNTAX_DEFAULT));
				}

				int color = tokenColor(words[i], i == 0);

				segments.add(new Segment(words[i], color));
			}

			lines.add(new Line(segments, g == groups.size() - 1));
		}

		return lines;
	}

	/** Colour of a single command word, by its shape. */
	private static int tokenColor(String token, boolean isName) {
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

	/** Coordinates with one colour per axis. */
	private static Line coordinatesLine(BlockPos pos) {
		String separator = tr("command_block_inspector.separator");

		return new Line(List.of(
				new Segment(tr("command_block_inspector.axis.x", pos.getX()), COLOR_AXIS_X),
				new Segment(separator, COLOR_DETAIL),
				new Segment(tr("command_block_inspector.axis.y", pos.getY()), COLOR_AXIS_Y),
				new Segment(separator, COLOR_DETAIL),
				new Segment(tr("command_block_inspector.axis.z", pos.getZ()), COLOR_AXIS_Z)), false);
	}

	private void render(GuiGraphicsExtractor extractor, Font font, List<Line> lines, int maxTextWidth, float alpha, long now,
			long nowNanos, float speedScale, int iconSize, Config config) {
		int lineHeight = font.lineHeight + 1;
		int textWidth = 0;

		for (Line line : lines) {
			textWidth = Math.max(textWidth, Math.min(lineWidth(font, line), maxTextWidth));
		}

		boolean showChainStrip = config.showChainOverview && shown.permitted() && shown.chainColors().length > 1;
		int stripHeight = showChainStrip ? 6 : 0;

		int panelWidth = ACCENT_WIDTH + PADDING_X * 2 + iconSize + ICON_GAP + textWidth;
		int panelHeight = Math.max(iconSize, lines.size() * lineHeight) + PADDING_Y * 2 + stripHeight;

		// Slide the panel down by the configured distance.
		float shownElapsedMs = (nowNanos - shownSinceNanos) / 1_000_000.0F;
		float progress = config.animations ? Math.clamp(shownElapsedMs / (SLIDE_MS * speedScale), 0.0F, 1.0F) : 1.0F;
		float eased = config.animations ? config.easing.apply(progress) : 1.0F;
		int slide = Math.round(-(1.0F - eased) * config.slideDistance);

		int left = Math.max(0, (extractor.guiWidth() - panelWidth) / 2);
		int top = TOP_MARGIN + slide;

		int panelAccent = snapshotAccent(shown);
		int backgroundAlpha = Math.round(255.0F * Math.clamp(alpha * config.opacity, 0.0F, 1.0F));
		extractor.fill(left, top, left + panelWidth, top + panelHeight, (backgroundAlpha << 24) | COLOR_BACKGROUND_RGB);
		extractor.fill(left, top, left + ACCENT_WIDTH, top + panelHeight, withAlpha(panelAccent, alpha));

		int iconX = left + ACCENT_WIDTH + PADDING_X;
		int iconY = top + PADDING_Y;
		extractor.nextStratum();
		drawIcon(extractor, iconX, iconY, iconSize, alpha);
		drawPoweredBadge(extractor, iconX, iconY, iconSize, alpha, now, config);

		if (shown.hasCommand() && shown.permitted() && shown.command().isEmpty()) {
			drawWarningBadge(extractor, iconX, iconY, iconSize, alpha);
		}

		int textX = iconX + iconSize + ICON_GAP;
		int textY = top + PADDING_Y;
		float marqueeElapsedMs = (nowNanos - marqueeSinceNanos) / 1_000_000.0F;

		for (Line line : lines) {
			if (line.scrollable() && config.marquee && lineWidth(font, line) > maxTextWidth) {
				int offset = Math.round(marqueeOffset(lineWidth(font, line), maxTextWidth, marqueeElapsedMs, config.marqueeSpeed));
				extractor.enableScissor(textX, textY - 1, textX + maxTextWidth, textY + font.lineHeight + 1);
				drawSegments(extractor, font, line.segments(), textX - offset, textY, alpha);
				extractor.disableScissor();
			} else {
				drawSegments(extractor, font, truncate(font, line, maxTextWidth), textX, textY, alpha);
			}

			textY += lineHeight;
		}

		// Compact chain overview strip along the bottom of the panel
		if (showChainStrip) {
			int[] chainColors = shown.chainColors();
			int availW = panelWidth - ACCENT_WIDTH - PADDING_X * 2;
			int pipW = 4;
			int pipGap = 2;
			int plusReserve = 6; // space for a 3x3 '+' + gap when truncated
			int maxPips = Math.min(chainColors.length, Math.max(2, (availW - plusReserve * 2) / (pipW + pipGap)));
			int startPip = 0;
			if (chainColors.length > maxPips) {
				startPip = Math.clamp(shown.chainIndex() - maxPips / 2, 0, chainColors.length - maxPips);
			}
			boolean hasMoreLeft = startPip > 0;
			boolean hasMoreRight = startPip + maxPips < chainColors.length;

			int stripX = left + ACCENT_WIDTH + PADDING_X;
			int stripY = top + panelHeight - 5;
			int plusColor = withAlpha(0xDDFFFFFF, alpha);

			if (hasMoreLeft) {
				// Crisp 3x3 '+' centred vertically on the 2 px pips (stripY..stripY+2)
				extractor.fill(stripX, stripY, stripX + 3, stripY + 1, plusColor);
				extractor.fill(stripX + 1, stripY - 1, stripX + 2, stripY + 2, plusColor);
				stripX += plusReserve;
			}

			for (int i = 0; i < maxPips; i++) {
				int idx = startPip + i;
				boolean isCurrent = idx == shown.chainIndex();
				int px = stripX + i * (pipW + pipGap);
				if (isCurrent) {
					extractor.fill(px, stripY - 1, px + pipW, stripY + 2, withAlpha(0xFFFFFFFF, alpha));
				} else {
					extractor.fill(px, stripY, px + pipW, stripY + 2, withAlpha(chainColors[idx], alpha * 0.7F));
				}
			}

			if (hasMoreRight) {
				int rx = stripX + maxPips * (pipW + pipGap) + 1;
				extractor.fill(rx, stripY, rx + 3, stripY + 1, plusColor);
				extractor.fill(rx + 1, stripY - 1, rx + 2, stripY + 2, plusColor);
			}
		}
	}

	private static void drawSegments(GuiGraphicsExtractor extractor, Font font, List<Segment> segments, int x, int y, float alpha) {
		int cursor = x;

		for (Segment segment : segments) {
			extractor.text(font, segment.text(), cursor, y, withAlpha(segment.color(), alpha));
			cursor += font.width(segment.text());
		}
	}

	private static int snapshotAccent(Snapshot s) {
		return switch (s.kind()) {
			case STRUCTURE_BLOCK -> StructureHelper.COLOR_STRUCTURE;
			case JIGSAW_BLOCK -> COLOR_JIGSAW;
			case MINECART_COMMAND_BLOCK -> COLOR_IMPULSE;
			case COMMAND_BLOCK -> accentColor(s.mode());
		};
	}

	/** The block texture that distinguishes both the variant and the conditional state. */
	private void drawIcon(GuiGraphicsExtractor extractor, int x, int y, int iconSize, float alpha) {
		Identifier texId = switch (shown.kind()) {
			case STRUCTURE_BLOCK -> Identifier.withDefaultNamespace("block/structure_block_" + shown.structureMode().getSerializedName());
			case JIGSAW_BLOCK -> Identifier.withDefaultNamespace("block/jigsaw_top");
			case MINECART_COMMAND_BLOCK -> Identifier.withDefaultNamespace("block/command_block_front");
			case COMMAND_BLOCK -> iconTexture(shown.mode(), shown.conditional());
		};
		TextureAtlasSprite sprite = sprite(AtlasIds.BLOCKS, texId);
		int color = withAlpha(0xFFFFFFFF, alpha);
		int fallback = snapshotAccent(shown);

		if (sprite != null) {
			extractor.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, iconSize, iconSize, color);
		} else {
			extractor.fill(x, y, x + iconSize, y + iconSize, withAlpha(fallback, alpha));
		}
	}

	/** Warning icon centred on top of the block icon, for commands that did not succeed. */
	private void drawWarningBadge(GuiGraphicsExtractor extractor, int iconX, int iconY, int iconSize, float alpha) {
		int size = Math.max(10, iconSize - 6);
		int x = iconX + (iconSize - size) / 2;
		int y = iconY + (iconSize - size) / 2;
		TextureAtlasSprite warning = sprite(AtlasIds.GUI, WARNING_SPRITE);

		extractor.fill(x - 1, y - 1, x + size + 1, y + size + 1, withAlpha(0x99000000, alpha));

		if (warning != null) {
			extractor.blitSprite(RenderPipelines.GUI_TEXTURED, warning, x, y, size, size, withAlpha(0xFFFFFFFF, alpha));
		} else {
			extractor.fill(x, y, x + size, y + size, withAlpha(COLOR_WARNING, alpha));
		}
	}

	/**
	 * Active indicator for Repeating command blocks (shown when Always Active or receiving redstone
	 * power), fading in/out smoothly with the panel.
	 */
	private void drawPoweredBadge(GuiGraphicsExtractor extractor, int iconX, int iconY, int iconSize, float alpha, long now, Config config) {
		if (poweredPulse <= 0.01F || shown.mode() != CommandBlockEntity.Mode.AUTO) {
			return;
		}

		CommandBlockTheme.drawRunningBadge(extractor, iconX, iconY, iconSize, 9, alpha * poweredPulse, now, config.animations);
	}

	private static TextureAtlasSprite sprite(Identifier atlasId, Identifier spriteId) {
		try {
			TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(atlasId);
			return atlas.getSprite(spriteId);
		} catch (RuntimeException e) {
			// Atlas not ready (or a resource pack without the sprite): use the flat fallback.
			return null;
		}
	}

	private static Vec3 toVec(org.joml.Vector3fc vector) {
		return new Vec3(vector.x(), vector.y(), vector.z());
	}

	private static Identifier iconTexture(CommandBlockEntity.Mode mode, boolean conditional) {
		String prefix = switch (mode) {
			case REDSTONE -> "command_block";
			case SEQUENCE -> "chain_command_block";
			case AUTO -> "repeating_command_block";
		};

		// The side texture is the one that differs between normal and conditional blocks.
		return Identifier.withDefaultNamespace("block/" + prefix + (conditional ? "_conditional" : "_side"));
	}

	private static int accentColor(CommandBlockEntity.Mode mode) {
		return switch (mode) {
			case REDSTONE -> COLOR_IMPULSE;
			case SEQUENCE -> COLOR_CHAIN;
			case AUTO -> COLOR_REPEAT;
		};
	}

	/** "Impulse" / "Chain" / "Repeat", using the vanilla translation keys so it follows the language. */
	private static String structureModeName(StructureMode mode) {
		return switch (mode) {
			case SAVE -> "Save Mode";
			case LOAD -> "Load Mode";
			case CORNER -> "Corner Mode";
			case DATA -> "Data Mode";
		};
	}

	private static String modeName(Snapshot snapshot) {
		String mode = Component.translatable("advMode.mode." + snapshot.mode().name().toLowerCase(Locale.ROOT)).getString();

		if (snapshot.conditional()) {
			mode += " (" + Component.translatable("advMode.mode.conditional").getString() + ")";
		}

		return mode;
	}

	/** "North" / "Up" / … straight from the vanilla direction name, so it stays in sync. */
	private static String facingName(Direction direction) {
		return tr("command_block_inspector.facing." + direction.getName());
	}

	/** Right to left scrolling with a pause at both ends. */
	private static float marqueeOffset(float contentWidth, int maxTextWidth, float elapsedMs, float speed) {
		float pixelsPerSecond = Math.max(1.0F, speed);
		float travel = contentWidth - maxTextWidth;
		float travelMs = travel / pixelsPerSecond * 1000.0F;
		float cycle = MARQUEE_PAUSE_MS * 2.0F + travelMs;
		float time = cycle > 0.0F ? elapsedMs % cycle : 0.0F;

		if (time < MARQUEE_PAUSE_MS) {
			return 0.0F;
		}

		time -= MARQUEE_PAUSE_MS;

		if (time < travelMs) {
			return time / 1000.0F * pixelsPerSecond;
		}

		return travel;
	}

	private static int lineWidth(Font font, Line line) {
		int width = 0;

		for (Segment segment : line.segments()) {
			width += font.width(segment.text());
		}

		return width;
	}

	/** Drops or shortens the segments that do not fit into the panel. */
	private static List<Segment> truncate(Font font, Line line, int maxWidth) {
		if (lineWidth(font, line) <= maxWidth) {
			return line.segments();
		}

		List<Segment> result = new ArrayList<>();
		int used = 0;

		for (Segment segment : line.segments()) {
			String text = segment.text().replace('\n', ' ').replace('\r', ' ');
			int width = font.width(text);

			if (used + width <= maxWidth) {
				result.add(new Segment(text, segment.color()));
				used += width;
				continue;
			}

			String ellipsis = "...";
			int ellipsisWidth = font.width(ellipsis);
			int remaining = maxWidth - used;

			if (remaining > ellipsisWidth) {
				result.add(new Segment(font.plainSubstrByWidth(text, remaining - ellipsisWidth) + ellipsis, segment.color()));
			}

			break;
		}

		return result;
	}

	/** Splits the readable chunks into as few lines as fit next to each other. */
	private static List<String> wrap(Font font, List<String> chunks, int maxWidth) {
		String separator = tr("command_block_inspector.separator.detail");
		List<String> lines = new ArrayList<>();
		StringBuilder current = new StringBuilder();

		for (String chunk : chunks) {
			String candidate = current.isEmpty() ? chunk : current + separator + chunk;

			if (!current.isEmpty() && font.width(candidate) > maxWidth) {
				lines.add(current.toString());
				current = new StringBuilder(chunk);
			} else {
				current = new StringBuilder(candidate);
			}
		}

		if (!current.isEmpty()) {
			lines.add(current.toString());
		}

		return lines;
	}

	private static String bool(boolean value) {
		return tr(value ? "command_block_inspector.true" : "command_block_inspector.false");
	}

	private static int withAlpha(int color, float alpha) {
		int a = Math.round(((color >>> 24) & 0xFF) * Math.clamp(alpha, 0.0F, 1.0F));
		return (a << 24) | (color & 0x00FFFFFF);
	}

	private static String tr(String key, Object... args) {
		return Component.translatable(key, args).getString();
	}

	private static Line line(String text, int color) {
		return new Line(List.of(new Segment(text, color)), false);
	}

	private record Segment(String text, int color) {
	}

	private record Line(List<Segment> segments, boolean scrollable) {
	}

	private enum TargetKind {
		COMMAND_BLOCK,
		STRUCTURE_BLOCK,
		JIGSAW_BLOCK,
		MINECART_COMMAND_BLOCK
	}

	private record Snapshot(TargetKind kind, BlockPos pos, CommandBlockEntity.Mode mode, boolean conditional, boolean powered,
			boolean alwaysActive, int successCount, boolean trackOutput, String command, String lastOutput, boolean permitted,
			Direction facing, boolean updateLastExecution, int chainIndex, int[] chainColors, StructureMode structureMode) {
		boolean hasCommand() {
			return kind == TargetKind.COMMAND_BLOCK || kind == TargetKind.MINECART_COMMAND_BLOCK;
		}
	}
}
