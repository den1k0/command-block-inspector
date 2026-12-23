package com.zoo.commandblockinspector.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.zoo.commandblockinspector.CommandBlockInspector;
import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.screen.ConfigScreen;
import com.zoo.commandblockinspector.client.ide.ChainStatusOverlay;
import com.zoo.commandblockinspector.client.ide.CommandBlockIdeScreen;
import com.zoo.commandblockinspector.client.ide.CommandTargetPreview;
import com.zoo.commandblockinspector.client.ide.StructureBlockIdeScreen;
import com.zoo.commandblockinspector.client.ide.StructureHelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.properties.StructureMode;
import net.minecraft.world.phys.Vec3;

public final class CommandBlockInspectorClient implements ClientModInitializer {
	private static final Identifier HUD_ELEMENT_ID = Identifier.fromNamespaceAndPath(CommandBlockInspector.MOD_ID, "command_block_info");

	public static final KeyMapping TOGGLE_KEY = register("key.command_block_inspector.toggle", InputConstants.KEY_H);
	public static final KeyMapping COPY_KEY = register("key.command_block_inspector.copy", InputConstants.KEY_C);
	public static final KeyMapping CUT_KEY = register("key.command_block_inspector.cut", InputConstants.KEY_X);
	public static final KeyMapping PASTE_KEY = register("key.command_block_inspector.paste", InputConstants.KEY_V);
	public static final KeyMapping CHAIN_KEY = register("key.command_block_inspector.chain", InputConstants.KEY_B);

	/** One slot per binding, remembering whether it was already down on the previous tick. */
	private static final int TOGGLE = 0;
	private static final int COPY = 1;
	private static final int CUT = 2;
	private static final int PASTE = 3;
	private static final int CHAIN = 4;
	private static final boolean[] HELD = new boolean[5];

	private static KeyMapping register(String name, int defaultKey) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, defaultKey, KeyMapping.Category.MISC));
	}

	@Override
	public void onInitializeClient() {
		// Read (and create) the config once during startup.
		Config.get();

		// Drawn right after the crosshair, i.e. while the world is on screen.
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, HUD_ELEMENT_ID, new CommandBlockHudElement());

		// Keep vanilla's block outline untouched on whatever block the crosshair hits, and draw an
		// extra always-on-top outline around the inspected command block (plus coordinate previews).
		LevelRenderEvents.END_EXTRACTION.register(context -> {
			Minecraft mc = Minecraft.getInstance();
			BlockPos target = CommandBlockHudElement.outlineTarget();
			boolean ideOpen = mc.gui.screen() instanceof CommandBlockIdeScreen;
			boolean structOpen = mc.gui.screen() instanceof StructureBlockIdeScreen;

			if (target != null || ideOpen || structOpen) {
				try (var ignored = mc.levelRenderer.collectPerFrameRenderThreadGizmos()) {
					if (target != null) {
						drawInspectorOutline(target, CommandBlockHudElement.outlineColor(), CommandBlockHudElement.outlineFacing());
						if (Config.get().showChainStatusGizmos) {
							ChainStatusOverlay.render(mc, target);
						}
						if (Config.get().showTargetPreview) {
							CommandTargetPreview.render(target, CommandBlockHudElement.outlineCommand());
						}
					} else if (ideOpen && (Config.get().showTargetPreview || Config.get().showChainStatusGizmos)) {
						CommandBlockIdeScreen ide = (CommandBlockIdeScreen) mc.gui.screen();
						BlockPos idePos = ide.focusedBlockPos();
						if (idePos != null) {
							drawInspectorOutline(idePos, ide.focusedBlockColor(), ide.focusedBlockFacing());
							if (Config.get().showChainStatusGizmos) {
								ChainStatusOverlay.render(mc, idePos);
							}
							if (Config.get().showTargetPreview) {
								CommandTargetPreview.render(idePos, ide.focusedBlockCommand());
							}
						}
					} else if (structOpen) {
						StructureBlockIdeScreen struct = (StructureBlockIdeScreen) mc.gui.screen();
						drawInspectorOutline(struct.blockPos(), StructureHelper.COLOR_STRUCTURE, null);
						if (struct.currentMode() == StructureMode.SAVE || struct.currentMode() == StructureMode.LOAD) {
							StructureHelper.renderBoundsPreview(struct.blockPos(), struct.previewOffset(),
									struct.previewSize(), struct.previewMirror(), struct.previewRotation());
						}
					}
				}
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (pressed(client, TOGGLE_KEY, TOGGLE)) {
				Config config = Config.get();
				config.enabled = !config.enabled;
				Config.save();
				toggleFeedback(client, config.enabled);
			}

			if (pressed(client, COPY_KEY, COPY) && client.hasControlDown()) {
				BlockPos structPos = CommandBlockHudElement.structureTarget();
				if (structPos != null && client.level != null
						&& client.level.getBlockEntity(structPos) instanceof StructureBlockEntity sbe) {
					StructureHelper.copy(client, sbe);
				} else {
					CommandClipboard.copy(client, false);
				}
			}

			if (pressed(client, CUT_KEY, CUT) && client.hasControlDown()) {
				CommandClipboard.copy(client, true);
			}

			if (pressed(client, PASTE_KEY, PASTE) && client.hasControlDown()) {
				BlockPos structPos = CommandBlockHudElement.structureTarget();
				if (structPos != null && client.level != null
						&& client.level.getBlockEntity(structPos) instanceof StructureBlockEntity sbe) {
					StructureHelper.paste(client, sbe);
				} else {
					CommandClipboard.paste(client);
				}
			}

			if (pressed(client, CHAIN_KEY, CHAIN)) {
				ChainBuilder.appendChain(client);
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				ClientCommands.literal("cmdi-config").executes(context -> {
					Minecraft minecraft = Minecraft.getInstance();
					minecraft.execute(() -> minecraft.gui.setScreen(new ConfigScreen(minecraft.gui.screen())));
					return 1;
				})));
	}

	/**
	 * Whether a binding was pressed since the last tick, so that each shortcut runs exactly once per
	 * press.
	 *
	 * <p>The key handler queues a click for every key repeat as well, not only for the first press, so
	 * a plain {@code while (key.consumeClick())} would run the action again on every repeat while the
	 * key is held. Everything it queued is drained here, and only the frame in which the key was not
	 * held before counts as a press. The frame after the release is skipped even though it can still
	 * carry the tail of those repeats, while a tap that began and ended between two ticks does count,
	 * because anything the handler queued is visible here exactly once.
	 *
	 * <p>Presses that arrive while a screen is open - chat, a config page, the rebinding rows - are
	 * dropped as well, because the shortcuts belong to the game, not to a GUI.
	 */
	private static boolean pressed(Minecraft minecraft, KeyMapping key, int index) {
		boolean down = key.isDown();
		boolean wasHeld = HELD[index];
		boolean queued = false;

		HELD[index] = down;

		while (key.consumeClick()) {
			queued = true;
		}

		if (minecraft.gui.screen() != null) {
			return false;
		}

		return queued && !wasHeld;
	}

	/**
	 * Draws a sleek, always-on-top outline around the inspected command block: a softly pulsing
	 * translucent fill, non-overlapping coloured edge segments, crisp white corner brackets, and a
	 * subtle facing arrow.
	 */
	private static void drawInspectorOutline(BlockPos pos, int accentColor, Direction facing) {
		int rgb = accentColor & 0x00FFFFFF;
		float pulse = Config.get().animations
				? 0.55F + 0.45F * (float) Math.sin(System.currentTimeMillis() / 420.0)
				: 0.75F;

		int fillAlpha = Math.round(14 + 20 * pulse);
		int strokeAlpha = Math.round(180 + 75 * pulse);
		int fillColor = (fillAlpha << 24) | rgb;
		int strokeColor = (strokeAlpha << 24) | rgb;

		// Softly glowing interior (fill only so it never competes with the corner brackets)
		Gizmos.cuboid(pos, 0.002F, GizmoStyle.fill(fillColor)).setAlwaysOnTop();

		double pad = 0.008;
		double arm = 0.22;
		double minX = pos.getX() - pad;
		double minY = pos.getY() - pad;
		double minZ = pos.getZ() - pad;
		double maxX = pos.getX() + 1.0 + pad;
		double maxY = pos.getY() + 1.0 + pad;
		double maxZ = pos.getZ() + 1.0 + pad;
		int bracketColor = 0xF0FFFFFF;

		// Coloured middle edge segments (strictly between the corner brackets so they never overdraw them)
		for (int sy = 0; sy <= 1; sy++) {
			double y = sy == 0 ? minY : maxY;
			for (int sz = 0; sz <= 1; sz++) {
				double z = sz == 0 ? minZ : maxZ;
				Gizmos.line(new Vec3(minX + arm, y, z), new Vec3(maxX - arm, y, z), strokeColor, 2.0F).setAlwaysOnTop();
			}
		}
		for (int sx = 0; sx <= 1; sx++) {
			double x = sx == 0 ? minX : maxX;
			for (int sz = 0; sz <= 1; sz++) {
				double z = sz == 0 ? minZ : maxZ;
				Gizmos.line(new Vec3(x, minY + arm, z), new Vec3(x, maxY - arm, z), strokeColor, 2.0F).setAlwaysOnTop();
			}
		}
		for (int sx = 0; sx <= 1; sx++) {
			double x = sx == 0 ? minX : maxX;
			for (int sy = 0; sy <= 1; sy++) {
				double y = sy == 0 ? minY : maxY;
				Gizmos.line(new Vec3(x, y, minZ + arm), new Vec3(x, y, maxZ - arm), strokeColor, 2.0F).setAlwaysOnTop();
			}
		}

		// Crisp white corner brackets on all 8 corners
		for (int sx = 0; sx <= 1; sx++) {
			double cx = sx == 0 ? minX : maxX;
			double dx = sx == 0 ? arm : -arm;
			for (int sy = 0; sy <= 1; sy++) {
				double cy = sy == 0 ? minY : maxY;
				double dy = sy == 0 ? arm : -arm;
				for (int sz = 0; sz <= 1; sz++) {
					double cz = sz == 0 ? minZ : maxZ;
					double dz = sz == 0 ? arm : -arm;
					Vec3 corner = new Vec3(cx, cy, cz);
					Gizmos.line(corner, new Vec3(cx + dx, cy, cz), bracketColor, 2.5F).setAlwaysOnTop();
					Gizmos.line(corner, new Vec3(cx, cy + dy, cz), bracketColor, 2.5F).setAlwaysOnTop();
					Gizmos.line(corner, new Vec3(cx, cy, cz + dz), bracketColor, 2.5F).setAlwaysOnTop();
				}
			}
		}

		// Subtle directional arrow showing which way the command block points
		if (facing != null) {
			Vec3 center = Vec3.atCenterOf(pos);
			Vec3 dir = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());
			Vec3 start = center.add(dir.scale(0.52));
			Vec3 end = center.add(dir.scale(0.88));
			Gizmos.arrow(start, end, strokeColor, 2.5F).setAlwaysOnTop();
		}
	}

	/** The overlay toggle answers like the clipboard shortcuts do: a click plus a line above the bar. */
	private static void toggleFeedback(Minecraft minecraft, boolean enabled) {
		CommandClipboard.uiSound(minecraft, SoundEvents.UI_BUTTON_CLICK.value(), enabled ? 1.2F : 0.85F);

		if (minecraft.player != null) {
			minecraft.player.sendOverlayMessage(Component.translatable(enabled
					? "command_block_inspector.overlay.enabled"
					: "command_block_inspector.overlay.disabled"));
		}
	}
}
