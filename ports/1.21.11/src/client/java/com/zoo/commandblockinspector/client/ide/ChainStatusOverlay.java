package com.zoo.commandblockinspector.client.ide;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.zoo.commandblockinspector.client.config.Config;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

/**
 * Renders 3D chain diagnostics across the inspected command block chain:
 * <ul>
 *   <li><b>Pulsing Red {@code X}</b> — Brigadier syntax error</li>
 *   <li><b>Crimson {@code R}</b> — Chain block left on Needs Redstone with no signal (blocks the chain)</li>
 *   <li><b>Amber {@code C}</b> — Conditional block whose predecessor has {@code SuccessCount == 0}</li>
 *   <li><b>Orange {@code !}</b> — Valid command that ran and failed ({@code SuccessCount == 0} with non-empty {@code LastOutput})</li>
 *   <li><b>Gray {@code ?}</b> — Empty command block</li>
 *   <li><b>Merged Chain Flow Line</b> — Connects chain blocks in green, turning red at breakpoints (collinear segments merged for zero stutter)</li>
 *   <li><b>Success Flash</b> — Brief fading green badge when a block succeeds</li>
 * </ul>
 */
public final class ChainStatusOverlay {
	private static final int COLOR_SYNTAX_ERROR = 0xFFFF4757;
	private static final int COLOR_NEEDS_REDSTONE = 0xFFFF5252;
	private static final int COLOR_CONDITIONAL_BLOCKED = 0xFFFFD166;
	private static final int COLOR_FAILED = 0xFFFF9F43;
	private static final int COLOR_EMPTY = 0xFFB0BEC5;
	private static final int COLOR_FLOW_OK = 0xFF54C46A;
	private static final int COLOR_FLOW_BROKEN = 0xFFFF6B6B;
	private static final int COLOR_BADGE_BG = 0xFF101014; // Opaque so it renders BEFORE translucent border & text

	private static final long REFRESH_INTERVAL_MS = 1000L;
	private static final long SUCCESS_FLASH_MS = 650L;
	private static final double MAX_RENDER_DIST_SQ = 160.0 * 160.0;
	private static final int MAX_SYNTAX_CACHE = 2048;
	private static final double BADGE_HALF = 0.20;
	private static final float TEXT_SCALE = 0.55F;
	private static final double TEXT_VERTICAL_OFFSET = 0.10;

	private static BlockPos cachedOrigin;
	private static int cachedScanLimit;
	private static long cachedAtMs;
	private static boolean dirty;
	private static List<ChainNode> cachedIssueNodes = List.of();
	private static List<ChainNode> cachedWindowNodes = List.of();
	private static List<FlowSegment> cachedFlowSegments = List.of();

	// Caches Brigadier syntax checks by collapsed command string so long chains never stutter on re-scan
	private static final Map<String, Boolean> syntaxErrorCache = new HashMap<>();
	private static CommandDispatcher<ClientSuggestionProvider> lastDispatcher;

	private static final Map<BlockPos, Integer> lastSuccessCounts = new HashMap<>();
	private static final Map<BlockPos, Long> successFlashUntil = new HashMap<>();

	private ChainStatusOverlay() {
	}

	/** Called when the client receives a block-entity sync packet for a command block. */
	public static void onBlockEntityUpdated(Minecraft mc, BlockPos pos) {
		if (mc == null || mc.level == null || pos == null) {
			return;
		}
		if (mc.level.getBlockEntity(pos) instanceof CommandBlockEntity entity) {
			BlockPos key = pos.immutable();
			int count = entity.getCommandBlock().getSuccessCount();
			Integer prev = lastSuccessCounts.put(key, count);
			if (count > 0 && (prev == null || count != prev || cachedOrigin != null)) {
				successFlashUntil.put(key, System.currentTimeMillis() + SUCCESS_FLASH_MS);
			}
			if (cachedOrigin != null) {
				dirty = true;
			}
		}
	}

	/** Renders 3D chain status badges, merged flow line, and success flashes for the chain containing {@code focusPos}. */
	public static void render(Minecraft mc, BlockPos focusPos) {
		if (mc == null || mc.level == null || focusPos == null) {
			return;
		}
		if (!(mc.level.getBlockEntity(focusPos) instanceof CommandBlockEntity)) {
			return;
		}

		long now = System.currentTimeMillis();
		int scanLimit = Math.clamp(Config.get().chainStatusScanLimit, Config.MIN_CHAIN_STATUS_SCAN, Config.MAX_CHAIN_STATUS_SCAN);
		boolean focusMovedOutsideWindow = cachedOrigin == null || scanLimit != cachedScanLimit || !isInsideCachedWindow(focusPos, scanLimit);
		if (focusMovedOutsideWindow || dirty || now - cachedAtMs >= REFRESH_INTERVAL_MS) {
			cachedOrigin = focusPos.immutable();
			cachedScanLimit = scanLimit;
			cachedAtMs = now;
			dirty = false;
			scanChain(mc, cachedOrigin, scanLimit, now);
		}

		if (cachedIssueNodes.isEmpty() && cachedFlowSegments.isEmpty() && successFlashUntil.isEmpty()) {
			return;
		}

		Camera camera = mc.gameRenderer.getMainCamera();
		if (!camera.isInitialized()) {
			return;
		}
		Vec3 camPos = camera.position();
		Vector3fc leftVec = camera.leftVector();
		Vector3fc upVec = camera.upVector();
		Vector3fc fwdVec = camera.forwardVector();
		Vec3 rightUnit = new Vec3(-leftVec.x(), -leftVec.y(), -leftVec.z());
		Vec3 upUnit = new Vec3(upVec.x(), upVec.y(), upVec.z());
		Vec3 towardCam = new Vec3(-fwdVec.x(), -fwdVec.y(), -fwdVec.z());

		float syntaxPulse = 0.5F + 0.5F * (float) Math.sin((now % 1800L) / 1800.0 * Math.PI * 2.0);

		// 1. Pre-merged chain flow lines (collinear same-status runs merged into single lines)
		for (FlowSegment seg : cachedFlowSegments) {
			if (camPos.distanceToSqr(seg.a) > MAX_RENDER_DIST_SQ && camPos.distanceToSqr(seg.b) > MAX_RENDER_DIST_SQ) {
				continue;
			}
			int rgb = (seg.broken ? COLOR_FLOW_BROKEN : COLOR_FLOW_OK) & 0x00FFFFFF;
			int lineCol = ((seg.broken ? 0x99 : 0x7A) << 24) | rgb;
			Gizmos.line(seg.a, seg.b, lineCol, seg.broken ? 2.0F : 1.5F).setAlwaysOnTop();
		}

		// 2. Per-block issue badges + subtle outlines
		for (ChainNode node : cachedIssueNodes) {
			if (camPos.distanceToSqr(node.center) > MAX_RENDER_DIST_SQ) {
				continue;
			}
			boolean isFocused = node.pos.equals(focusPos);
			drawBadge(node.pos, node.center, rightUnit, upUnit, towardCam, node.status, isFocused, syntaxPulse);
		}

		// 3. Live success flashes on healthy blocks
		if (!successFlashUntil.isEmpty()) {
			for (ChainNode node : cachedWindowNodes) {
				if (node.status != Status.OK) {
					continue;
				}
				Long flashEnd = successFlashUntil.get(node.pos);
				if (flashEnd == null) {
					continue;
				}
				long remaining = flashEnd - now;
				if (remaining > 0L) {
					if (camPos.distanceToSqr(node.center) <= MAX_RENDER_DIST_SQ) {
						float fade = Math.clamp(remaining / (float) SUCCESS_FLASH_MS, 0.0F, 1.0F);
						drawSuccessFlash(node.pos, node.center, rightUnit, upUnit, towardCam, node.pos.equals(focusPos), fade);
					}
				} else {
					successFlashUntil.remove(node.pos);
				}
			}
		}
	}

	private static boolean isInsideCachedWindow(BlockPos pos, int scanLimit) {
		if (cachedWindowNodes.isEmpty()) {
			return false;
		}
		int size = cachedWindowNodes.size();
		for (int i = 0; i < size; i++) {
			if (cachedWindowNodes.get(i).pos.equals(pos)) {
				boolean nearEdge = size >= scanLimit && (i < 16 || i > size - 16);
				return !nearEdge;
			}
		}
		return false;
	}

	private static void scanChain(Minecraft mc, BlockPos origin, int scanLimit, long now) {
		ClientLevel level = mc.level;
		if (level == null) {
			cachedIssueNodes = List.of();
			cachedWindowNodes = List.of();
			cachedFlowSegments = List.of();
			return;
		}

		ClientPacketListener connection = mc.getConnection();
		CommandDispatcher<ClientSuggestionProvider> dispatcher = connection != null ? connection.getCommands() : null;
		ClientSuggestionProvider provider = connection != null ? connection.getSuggestionsProvider() : null;
		if (dispatcher != lastDispatcher) {
			syntaxErrorCache.clear();
			lastDispatcher = dispatcher;
		}

		int halfWindow = Math.max(16, scanLimit / 2);
		List<BlockPos> fullChain = ChainDiscoverer.discoverFullChain(level, origin);
		int focusIdx = fullChain.indexOf(origin);
		int startIdx = focusIdx >= 0 ? Math.max(0, focusIdx - halfWindow) : 0;
		int endIdx = focusIdx >= 0 ? Math.min(fullChain.size(), focusIdx + halfWindow + 1) : Math.min(fullChain.size(), scanLimit);

		List<ChainNode> windowNodes = new ArrayList<>(endIdx - startIdx);
		List<ChainNode> issueNodes = new ArrayList<>();

		int prevSuccessCount = -1;
		if (startIdx > 0 && level.getBlockEntity(fullChain.get(startIdx - 1)) instanceof CommandBlockEntity prevBe) {
			prevSuccessCount = prevBe.getCommandBlock().getSuccessCount();
		}

		for (int i = startIdx; i < endIdx; i++) {
			BlockPos pos = fullChain.get(i);
			if (!(level.getBlockEntity(pos) instanceof CommandBlockEntity entity)) {
				continue;
			}
			int curSuccess = entity.getCommandBlock().getSuccessCount();
			Integer seen = lastSuccessCounts.put(pos, curSuccess);
			if (seen != null && curSuccess > seen) {
				successFlashUntil.put(pos, now + SUCCESS_FLASH_MS);
			}

			Status status = evaluate(level, pos, entity, prevSuccessCount, dispatcher, provider);
			ChainNode node = new ChainNode(pos, Vec3.atCenterOf(pos), status);
			windowNodes.add(node);
			if (status != Status.OK) {
				issueNodes.add(node);
			}
			prevSuccessCount = curSuccess;
		}

		// Merge collinear same-color flow segments so a 100-block straight chain draws as 1 line instead of 100
		List<FlowSegment> segments = new ArrayList<>();
		if (windowNodes.size() > 1) {
			boolean chainBlocked = false;
			Vec3 runStart = null;
			Vec3 runEnd = null;
			int runDx = 0, runDy = 0, runDz = 0;
			boolean runBroken = false;

			for (int i = 0; i < windowNodes.size() - 1; i++) {
				ChainNode cur = windowNodes.get(i);
				ChainNode next = windowNodes.get(i + 1);
				if (cur.status == Status.NEEDS_REDSTONE_CHAIN || cur.status == Status.SYNTAX_ERROR) {
					chainBlocked = true;
				}
				boolean segBroken = chainBlocked
						|| cur.status == Status.FAILED
						|| next.status == Status.NEEDS_REDSTONE_CHAIN
						|| next.status == Status.CONDITIONAL_BLOCKED
						|| next.status == Status.SYNTAX_ERROR;

				int dx = next.pos.getX() - cur.pos.getX();
				int dy = next.pos.getY() - cur.pos.getY();
				int dz = next.pos.getZ() - cur.pos.getZ();

				if (runStart != null && segBroken == runBroken && dx == runDx && dy == runDy && dz == runDz) {
					runEnd = next.center;
				} else {
					if (runStart != null) {
						segments.add(new FlowSegment(runStart, runEnd, runBroken));
					}
					runStart = cur.center;
					runEnd = next.center;
					runDx = dx;
					runDy = dy;
					runDz = dz;
					runBroken = segBroken;
				}
			}
			if (runStart != null) {
				segments.add(new FlowSegment(runStart, runEnd, runBroken));
			}
		}

		cachedWindowNodes = windowNodes;
		cachedIssueNodes = issueNodes;
		cachedFlowSegments = segments;
	}

	private static Status evaluate(ClientLevel level, BlockPos pos, CommandBlockEntity entity, int prevSuccessCount,
			CommandDispatcher<ClientSuggestionProvider> dispatcher, ClientSuggestionProvider provider) {
		BaseCommandBlock cmdBlock = entity.getCommandBlock();
		String raw = cmdBlock.getCommand();
		if (raw == null || raw.isBlank()) {
			return Status.EMPTY;
		}

		if (dispatcher != null && provider != null && hasSyntaxError(raw, dispatcher, provider)) {
			return Status.SYNTAX_ERROR;
		}

		if (entity.getMode() == CommandBlockEntity.Mode.SEQUENCE
				&& !entity.isAutomatic()
				&& !entity.isPowered()
				&& !level.hasNeighborSignal(pos)) {
			return Status.NEEDS_REDSTONE_CHAIN;
		}

		if (entity.isConditional() && prevSuccessCount == 0) {
			return Status.CONDITIONAL_BLOCKED;
		}

		Component lastOut = cmdBlock.getLastOutput();
		boolean hasLastOutput = lastOut != null && !lastOut.getString().isBlank();
		if (cmdBlock.getSuccessCount() == 0 && hasLastOutput) {
			return Status.FAILED;
		}

		return Status.OK;
	}

	private static boolean hasSyntaxError(String raw, CommandDispatcher<ClientSuggestionProvider> dispatcher, ClientSuggestionProvider provider) {
		String collapsed = CommandLayoutStore.collapseCommand(raw).trim();
		if (collapsed.isEmpty()) {
			return false;
		}
		Boolean cached = syntaxErrorCache.get(collapsed);
		if (cached != null) {
			return cached;
		}

		StringReader reader = new StringReader(collapsed);
		if (reader.canRead() && reader.peek() == '/') {
			reader.skip();
		}
		ParseResults<ClientSuggestionProvider> parse = dispatcher.parse(reader, provider);
		boolean err = !parse.getExceptions().isEmpty() || parse.getContext().getNodes().isEmpty();

		if (syntaxErrorCache.size() >= MAX_SYNTAX_CACHE) {
			syntaxErrorCache.clear();
		}
		syntaxErrorCache.put(collapsed, err);
		return err;
	}

	private static void drawBadge(BlockPos pos, Vec3 center, Vec3 rightUnit, Vec3 upUnit, Vec3 towardCam,
			Status status, boolean isFocused, float syntaxPulse) {
		String symbol;
		int color;
		switch (status) {
			case SYNTAX_ERROR -> {
				symbol = "X";
				color = COLOR_SYNTAX_ERROR;
			}
			case NEEDS_REDSTONE_CHAIN -> {
				symbol = "R";
				color = COLOR_NEEDS_REDSTONE;
			}
			case CONDITIONAL_BLOCKED -> {
				symbol = "C";
				color = COLOR_CONDITIONAL_BLOCKED;
			}
			case FAILED -> {
				symbol = "!";
				color = COLOR_FAILED;
			}
			case EMPTY -> {
				symbol = "?";
				color = COLOR_EMPTY;
			}
			default -> {
				return;
			}
		}

		int rgb = color & 0x00FFFFFF;
		boolean isSyntax = status == Status.SYNTAX_ERROR;

		if (!isFocused) {
			AABB box = new AABB(pos).inflate(0.004);
			int strokeAlpha = isSyntax ? Math.round(0x58 + syntaxPulse * 0x24) : 0x66;
			int fillAlpha = isSyntax ? Math.round(0x0C + syntaxPulse * 0x0A) : 0x10;
			float boxStroke = isSyntax ? (1.3F + syntaxPulse * 0.35F) : 1.25F;
			Gizmos.cuboid(box, GizmoStyle.strokeAndFill((strokeAlpha << 24) | rgb, boxStroke, (fillAlpha << 24) | rgb))
					.setAlwaysOnTop();
		}

		Vec3 right = rightUnit.scale(BADGE_HALF);
		Vec3 up = upUnit.scale(BADGE_HALF);
		Vec3 tl = center.subtract(right).add(up);
		Vec3 tr = center.add(right).add(up);
		Vec3 br = center.add(right).subtract(up);
		Vec3 bl = center.subtract(right).subtract(up);
		Gizmos.rect(tl, bl, br, tr, GizmoStyle.fill(COLOR_BADGE_BG)).setAlwaysOnTop();

		int fgColor = (0xFE << 24) | rgb;
		float borderWidth = isSyntax ? (3.0F + syntaxPulse * 0.6F) : 3.2F;
		Gizmos.line(tl, tr, fgColor, borderWidth).setAlwaysOnTop();
		Gizmos.line(tr, br, fgColor, borderWidth).setAlwaysOnTop();
		Gizmos.line(br, bl, fgColor, borderWidth).setAlwaysOnTop();
		Gizmos.line(bl, tl, fgColor, borderWidth).setAlwaysOnTop();

		Vec3 textPos = center.add(upUnit.scale(TEXT_VERTICAL_OFFSET)).add(towardCam.scale(0.01));
		Gizmos.billboardText(symbol, textPos, TextGizmo.Style.forColorAndCentered(fgColor).withScale(TEXT_SCALE))
				.setAlwaysOnTop();
	}

	private static void drawSuccessFlash(BlockPos pos, Vec3 center, Vec3 rightUnit, Vec3 upUnit, Vec3 towardCam,
			boolean isFocused, float fade) {
		int rgb = COLOR_FLOW_OK & 0x00FFFFFF;
		if (!isFocused) {
			AABB box = new AABB(pos).inflate(0.005);
			int strokeAlpha = Math.max(8, Math.round(0xB8 * fade));
			int fillAlpha = Math.max(4, Math.round(0x26 * fade));
			Gizmos.cuboid(box, GizmoStyle.strokeAndFill((strokeAlpha << 24) | rgb, 1.8F, (fillAlpha << 24) | rgb))
					.setAlwaysOnTop();
		}

		Vec3 right = rightUnit.scale(BADGE_HALF);
		Vec3 up = upUnit.scale(BADGE_HALF);
		Vec3 tl = center.subtract(right).add(up);
		Vec3 tr = center.add(right).add(up);
		Vec3 br = center.add(right).subtract(up);
		Vec3 bl = center.subtract(right).subtract(up);
		Gizmos.rect(tl, bl, br, tr, GizmoStyle.fill(COLOR_BADGE_BG)).setAlwaysOnTop();

		int fgAlpha = Math.max(12, Math.min(0xFE, Math.round(0xFE * fade)));
		int fgColor = (fgAlpha << 24) | rgb;
		float borderWidth = 3.2F;
		Gizmos.line(tl, tr, fgColor, borderWidth).setAlwaysOnTop();
		Gizmos.line(tr, br, fgColor, borderWidth).setAlwaysOnTop();
		Gizmos.line(br, bl, fgColor, borderWidth).setAlwaysOnTop();
		Gizmos.line(bl, tl, fgColor, borderWidth).setAlwaysOnTop();

		Vec3 textPos = center.add(upUnit.scale(TEXT_VERTICAL_OFFSET)).add(towardCam.scale(0.01));
		Gizmos.billboardText("\u2714", textPos,
				TextGizmo.Style.forColorAndCentered(fgColor).withScale(TEXT_SCALE))
				.setAlwaysOnTop();
	}

	private enum Status {
		OK,
		EMPTY,
		FAILED,
		CONDITIONAL_BLOCKED,
		NEEDS_REDSTONE_CHAIN,
		SYNTAX_ERROR
	}

	private record ChainNode(BlockPos pos, Vec3 center, Status status) {
	}

	private record FlowSegment(Vec3 a, Vec3 b, boolean broken) {
	}
}
