package com.zoo.commandblockinspector.client.ide;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetStructureBlockPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.properties.StructureMode;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

/**
 * Utilities for Structure Blocks: discovering saved {@code .nbt} structures in the singleplayer
 * world, rendering live 3D bounding box previews, and copying/pasting structure block settings.
 */
public final class StructureHelper {
	public static final int COLOR_STRUCTURE = 0xFFD66BFF;

	private static CopiedStructure clipboard;

	private StructureHelper() {
	}

	/** Scans {@code generated/} and unpacked {@code datapacks/} for {@code .nbt} structure IDs. */
	public static List<String> listSavedStructures(Minecraft minecraft) {
		Set<String> found = new LinkedHashSet<>();
		IntegratedServer server = minecraft == null ? null : minecraft.getSingleplayerServer();
		if (server == null) {
			return List.of();
		}

		// 1. world/generated/<ns>/structures/<path>.nbt
		Path generated = server.getWorldPath(LevelResource.GENERATED_DIR);
		if (Files.isDirectory(generated)) {
			scanNamespaces(generated, "structures", found);
			scanNamespaces(generated, "structure", found);
		}

		// 2. world/datapacks/<pack>/data/<ns>/structure(s)/<path>.nbt
		Path datapacks = server.getWorldPath(LevelResource.DATAPACK_DIR);
		if (Files.isDirectory(datapacks)) {
			try (DirectoryStream<Path> packs = Files.newDirectoryStream(datapacks)) {
				for (Path pack : packs) {
					Path dataDir = pack.resolve("data");
					if (Files.isDirectory(dataDir)) {
						scanNamespaces(dataDir, "structure", found);
						scanNamespaces(dataDir, "structures", found);
					}
				}
			} catch (IOException ignored) {
			}
		}

		List<String> sorted = new ArrayList<>(found);
		Collections.sort(sorted);
		return sorted;
	}

	private static void scanNamespaces(Path root, String folderName, Set<String> out) {
		try (DirectoryStream<Path> namespaces = Files.newDirectoryStream(root)) {
			for (Path nsDir : namespaces) {
				if (!Files.isDirectory(nsDir)) {
					continue;
				}
				String ns = nsDir.getFileName().toString();
				Path structDir = nsDir.resolve(folderName);
				if (!Files.isDirectory(structDir)) {
					continue;
				}
				try (Stream<Path> walk = Files.walk(structDir)) {
					walk.filter(Files::isRegularFile).forEach(file -> {
						String rel = structDir.relativize(file).toString().replace('\\', '/');
						if (rel.endsWith(".nbt")) {
							out.add(ns + ":" + rel.substring(0, rel.length() - 4));
						}
					});
				}
			}
		} catch (IOException ignored) {
		}
	}

	/** Computes the world-space bounding box of a structure block given its offset, size, mirror, and rotation. */
	public static AABB computeBounds(BlockPos blockPos, BlockPos offset, Vec3i size, Mirror mirror, Rotation rotation) {
		int sx = Math.max(0, size.getX());
		int sy = Math.max(0, size.getY());
		int sz = Math.max(0, size.getZ());
		if (sx == 0 || sy == 0 || sz == 0) {
			return null;
		}

		BlockPos start = blockPos.offset(offset);
		BlockPos corner = new BlockPos(sx - 1, sy - 1, sz - 1);
		// Apply mirror & rotation relative to start
		BlockPos transformed = transformCorner(corner, mirror, rotation);
		BlockPos end = start.offset(transformed);

		int minX = Math.min(start.getX(), end.getX());
		int minY = Math.min(start.getY(), end.getY());
		int minZ = Math.min(start.getZ(), end.getZ());
		int maxX = Math.max(start.getX(), end.getX()) + 1;
		int maxY = Math.max(start.getY(), end.getY()) + 1;
		int maxZ = Math.max(start.getZ(), end.getZ()) + 1;
		return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
	}

	private static BlockPos transformCorner(BlockPos pos, Mirror mirror, Rotation rotation) {
		int x = pos.getX();
		int y = pos.getY();
		int z = pos.getZ();

		if (mirror == Mirror.LEFT_RIGHT) {
			z = -z;
		} else if (mirror == Mirror.FRONT_BACK) {
			x = -x;
		}

		return switch (rotation) {
			case NONE -> new BlockPos(x, y, z);
			case CLOCKWISE_90 -> new BlockPos(-z, y, x);
			case CLOCKWISE_180 -> new BlockPos(-x, y, -z);
			case COUNTERCLOCKWISE_90 -> new BlockPos(z, y, -x);
		};
	}

	/** Renders a crisp live 3D bounding box preview for a structure block. */
	public static void renderBoundsPreview(BlockPos blockPos, BlockPos offset, Vec3i size, Mirror mirror, Rotation rotation) {
		AABB box = computeBounds(blockPos, offset, size, mirror, rotation);
		if (box == null) {
			return;
		}
		int rgb = COLOR_STRUCTURE & 0x00FFFFFF;
		Gizmos.cuboid(box.inflate(0.005), GizmoStyle.strokeAndFill((0xD8 << 24) | rgb, 2.2F, (0x1C << 24) | rgb))
				.setAlwaysOnTop();
	}

	/** Copies a Structure Block's settings into the mod's structure clipboard. */
	public static boolean copy(Minecraft minecraft, StructureBlockEntity entity) {
		if (minecraft == null || entity == null) {
			return false;
		}
		clipboard = new CopiedStructure(
				entity.getMode(),
				entity.getStructureName(),
				entity.getStructurePos().immutable(),
				new Vec3i(entity.getStructureSize().getX(), entity.getStructureSize().getY(), entity.getStructureSize().getZ()),
				entity.getMirror(),
				entity.getRotation(),
				entity.getMetaData(),
				entity.isIgnoreEntities(),
				entity.isStrict(),
				entity.getShowAir(),
				entity.getShowBoundingBox(),
				entity.getIntegrity(),
				entity.getSeed());
		minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.35F, 0.25F));
		if (minecraft.player != null) {
			minecraft.player.displayClientMessage(Component.translatable("command_block_inspector.structure.copied",
					entity.getStructureName().isEmpty() ? "(unnamed)" : entity.getStructureName()), true);
		}
		return true;
	}

	/** Pastes previously copied Structure Block settings onto {@code target}. */
	public static boolean paste(Minecraft minecraft, StructureBlockEntity target) {
		if (minecraft == null || target == null || clipboard == null || minecraft.player == null
				|| !minecraft.player.canUseGameMasterBlocks()) {
			return false;
		}
		ClientPacketListener conn = minecraft.getConnection();
		if (conn == null) {
			return false;
		}
		conn.send(new ServerboundSetStructureBlockPacket(
				target.getBlockPos(),
				StructureBlockEntity.UpdateType.UPDATE_DATA,
				clipboard.mode,
				clipboard.name,
				clipboard.offset,
				clipboard.size,
				clipboard.mirror,
				clipboard.rotation,
				clipboard.data,
				clipboard.ignoreEntities,
				clipboard.strict,
				clipboard.showAir,
				clipboard.showBoundingBox,
				clipboard.integrity,
				clipboard.seed));
		minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.1F, 0.25F));
		minecraft.player.displayClientMessage(Component.translatable("command_block_inspector.structure.pasted",
				clipboard.name.isEmpty() ? "(unnamed)" : clipboard.name), true);
		return true;
	}

	private record CopiedStructure(StructureMode mode, String name, BlockPos offset, Vec3i size,
			Mirror mirror, Rotation rotation, String data, boolean ignoreEntities, boolean strict,
			boolean showAir, boolean showBoundingBox, float integrity, long seed) {
	}
}
