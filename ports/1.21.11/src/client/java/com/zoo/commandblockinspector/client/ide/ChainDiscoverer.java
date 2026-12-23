package com.zoo.commandblockinspector.client.ide;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.zoo.commandblockinspector.client.config.Config;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Discovers the ordered chain of command blocks connected to a given block.
 *
 * <p>Follows Minecraft's actual chain execution rules: a command block triggers the block it faces
 * when that next block is a Chain ({@link CommandBlockEntity.Mode#SEQUENCE}) command block, even
 * around corners.
 */
public final class ChainDiscoverer {
	public static final int MAX_CHAIN_BLOCKS = 64;

	private ChainDiscoverer() {
	}

	/**
	 * Returns all command block positions in the chain containing {@code origin}, ordered from the
	 * head of the chain to the tail, capped by {@link Config#ideMaxChainLength} while guaranteeing
	 * {@code origin} is always included.
	 */
	public static List<BlockPos> discoverChain(ClientLevel level, BlockPos origin) {
		int configured = Config.get().ideMaxChainLength;
		int limit = configured >= Config.MAX_IDE_CHAIN_LENGTH
				? Integer.MAX_VALUE
				: Math.clamp(configured, Config.MIN_IDE_CHAIN_LENGTH, Config.MAX_IDE_CHAIN_LENGTH);
		List<BlockPos> full = discoverFullChain(level, origin);
		if (full.size() <= limit) {
			return full;
		}
		int originIdx = full.indexOf(origin.immutable());
		if (originIdx < 0 || originIdx < limit) {
			return new ArrayList<>(full.subList(0, limit));
		}
		int start = Math.max(0, originIdx - limit + 1);
		return new ArrayList<>(full.subList(start, Math.min(full.size(), start + limit)));
	}

	/**
	 * Discovers the entire connected chain containing {@code origin} (cycle-safe via visited set),
	 * used by the HUD chain overview so block positions like {@code [100/100]} are always accurate.
	 */
	public static List<BlockPos> discoverFullChain(ClientLevel level, BlockPos origin) {
		BlockPos start = origin.immutable();
		BlockPos head = findChainHead(level, start, Integer.MAX_VALUE);
		List<BlockPos> chain = new ArrayList<>();
		Set<BlockPos> visited = new HashSet<>();

		BlockPos current = head;

		while (current != null && visited.add(current)) {
			if (!(level.getBlockEntity(current) instanceof CommandBlockEntity)) {
				break;
			}

			chain.add(current);

			Direction facing = facingOf(level.getBlockState(current));

			if (facing == null) {
				break;
			}

			BlockPos next = current.relative(facing);

			if (!(level.getBlockEntity(next) instanceof CommandBlockEntity nextEntity)) {
				break;
			}

			// Only chain command blocks continue an execution chain.
			if (nextEntity.getMode() != CommandBlockEntity.Mode.SEQUENCE) {
				break;
			}

			current = next.immutable();
		}

		if (chain.isEmpty()) {
			chain.add(start);
		}

		return chain;
	}

	/**
	 * Walks forward starting at {@code firstNext} along connected Chain command blocks, skipping
	 * any positions already in {@code visited}.
	 */
	public static List<BlockPos> discoverForward(ClientLevel level, BlockPos firstNext, Set<BlockPos> alreadyVisited) {
		int configured = Config.get().ideMaxChainLength;
		int limit = configured >= Config.MAX_IDE_CHAIN_LENGTH
				? Integer.MAX_VALUE
				: Math.clamp(configured, Config.MIN_IDE_CHAIN_LENGTH, Config.MAX_IDE_CHAIN_LENGTH);
		List<BlockPos> result = new ArrayList<>();
		Set<BlockPos> visited = new HashSet<>(alreadyVisited);
		BlockPos current = firstNext.immutable();

		while (current != null && visited.size() < limit && visited.add(current)) {
			if (!(level.getBlockEntity(current) instanceof CommandBlockEntity entity)
					|| entity.getMode() != CommandBlockEntity.Mode.SEQUENCE) {
				break;
			}

			result.add(current);

			Direction facing = facingOf(level.getBlockState(current));
			if (facing == null) {
				break;
			}

			current = current.relative(facing).immutable();
		}

		return result;
	}

	/**
	 * Walks backwards from {@code start} while the current block is a Chain block and an adjacent
	 * command block faces into it, returning the first block in the chain.
	 */
	private static BlockPos findChainHead(ClientLevel level, BlockPos start, int limit) {
		BlockPos current = start;
		Set<BlockPos> visited = new HashSet<>();
		visited.add(current);

		for (int steps = 0; steps < limit; steps++) {
			if (!(level.getBlockEntity(current) instanceof CommandBlockEntity entity)) {
				break;
			}

			// Impulse and Repeat blocks are always chain heads.
			if (entity.getMode() != CommandBlockEntity.Mode.SEQUENCE) {
				break;
			}

			BlockPos prev = findPreviousInChain(level, current, facingOf(level.getBlockState(current)), visited);

			if (prev == null) {
				break;
			}

			current = prev;
			visited.add(current);
		}

		return current;
	}

	/**
	 * Finds a command block adjacent to {@code current} whose facing points into {@code current}.
	 * Straight-line predecessors are checked first before corner turns.
	 */
	private static BlockPos findPreviousInChain(ClientLevel level, BlockPos current, Direction currentFacing, Set<BlockPos> visited) {
		if (currentFacing != null) {
			BlockPos behind = current.relative(currentFacing.getOpposite());

			if (!visited.contains(behind) && pointsInto(level, behind, current)) {
				return behind.immutable();
			}
		}

		for (Direction dir : Direction.values()) {
			if (currentFacing != null && dir == currentFacing.getOpposite()) {
				continue;
			}

			BlockPos neighbor = current.relative(dir);

			if (!visited.contains(neighbor) && pointsInto(level, neighbor, current)) {
				return neighbor.immutable();
			}
		}

		return null;
	}

	private static boolean pointsInto(ClientLevel level, BlockPos candidate, BlockPos target) {
		if (!(level.getBlockEntity(candidate) instanceof CommandBlockEntity)) {
			return false;
		}

		Direction facing = facingOf(level.getBlockState(candidate));
		return facing != null && candidate.relative(facing).equals(target);
	}

	public static Direction facingOf(BlockState state) {
		return state.hasProperty(CommandBlock.FACING) ? state.getValue(CommandBlock.FACING) : null;
	}
}
