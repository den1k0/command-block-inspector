package com.zoo.commandblockinspector.client.ide;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Parses absolute and relative ({@code ~}) block/region coordinates from common world-editing
 * commands ({@code setblock}, {@code fill}, {@code clone}, {@code summon}, {@code tp},
 * {@code particle}, {@code execute if/unless block}, {@code positioned}) and draws subtle,
 * always-on-top 3D gizmo previews in the world.
 */
public final class CommandTargetPreview {
	private static final int COLOR_BLOCK = 0xFF5CE1E6;      // cyan for single target / clone dest
	private static final int COLOR_REGION = 0xFFFFD479;     // gold for fill regions
	private static final int COLOR_CLONE_SRC = 0xFF54C46A;  // green for clone source
	private static final int COLOR_TEST = 0xFFC79BFF;       // purple for if/unless block, positioned & selectors
	private static final double MAX_SPHERE_RADIUS = 128.0;

	private CommandTargetPreview() {
	}

	/** Renders 3D target previews for {@code command} originating from {@code origin}. */
	public static void render(BlockPos origin, String command) {
		if (origin == null || command == null || command.isBlank()) {
			return;
		}

		ParseResult parsed = parse(origin, command);
		if (parsed.boxes.isEmpty() && parsed.spheres.isEmpty() && parsed.rings.isEmpty()) {
			return;
		}

		Vec3 originCenter = Vec3.atCenterOf(origin);

		for (PreviewItem item : parsed.boxes) {
			int rgb = item.color & 0x00FFFFFF;
			int fill = (0x24 << 24) | rgb;
			int stroke = (0xCC << 24) | rgb;
			Gizmos.cuboid(item.box.inflate(0.004), GizmoStyle.strokeAndFill(stroke, 2.0F, fill)).setAlwaysOnTop();

			if (item.arrowTo != null) {
				Gizmos.arrow(item.box.getCenter(), item.arrowTo.getCenter(), stroke, 2.0F).setAlwaysOnTop();
			} else if (item.connectFromOrigin) {
				Vec3 targetCenter = item.box.getCenter();
				if (originCenter.distanceToSqr(targetCenter) > 0.25 && originCenter.distanceToSqr(targetCenter) < 128.0 * 128.0) {
					Gizmos.line(originCenter, targetCenter, (0x78 << 24) | rgb, 1.5F).setAlwaysOnTop();
				}
			}
		}

		for (SphereItem sphere : parsed.spheres) {
			renderSphere(sphere.center, sphere.radius, sphere.color, sphere.subtle);
			if (sphere.connectFromOrigin
					&& originCenter.distanceToSqr(sphere.center) > 0.25
					&& originCenter.distanceToSqr(sphere.center) < 128.0 * 128.0) {
				int rgb = sphere.color & 0x00FFFFFF;
				Gizmos.line(originCenter, sphere.center, (0x78 << 24) | rgb, 1.5F).setAlwaysOnTop();
			}
		}

		for (RingItem ring : parsed.rings) {
			int rgb = ring.color & 0x00FFFFFF;
			int argb = ((ring.subtle ? 0x70 : 0xCC) << 24) | rgb;
			int segs = Math.clamp((int) Math.ceil(ring.radius * 4.0), 24, 64);
			drawHorizontalRing(ring.center, ring.radius, 0.0, segs, argb, ring.subtle ? 1.4F : 2.0F);
			if (ring.connectFromOrigin
					&& originCenter.distanceToSqr(ring.center) > 0.25
					&& originCenter.distanceToSqr(ring.center) < 128.0 * 128.0) {
				Gizmos.line(originCenter, ring.center, (0x78 << 24) | rgb, 1.5F).setAlwaysOnTop();
			}
		}
	}

	private static void renderSphere(Vec3 center, double radius, int color, boolean subtle) {
		int rgb = color & 0x00FFFFFF;
		int segments = Math.clamp((int) Math.ceil(radius * 6.0), 32, 56);

		// 1. Crisp horizontal equator ring for horizontal footprint & elevation
		int equatorColor = ((subtle ? 0x68 : 0xB8) << 24) | rgb;
		drawHorizontalRing(center, radius, 0.0, segments, equatorColor, subtle ? 1.3F : 1.8F);

		// 2. Subtle center crosshair
		if (!subtle) {
			double r = 0.14;
			int crossCol = (0x99 << 24) | rgb;
			Gizmos.line(center.add(-r, 0, 0), center.add(r, 0, 0), crossCol, 1.4F).setAlwaysOnTop();
			Gizmos.line(center.add(0, -r, 0), center.add(0, r, 0), crossCol, 1.4F).setAlwaysOnTop();
			Gizmos.line(center.add(0, 0, -r), center.add(0, 0, r), crossCol, 1.4F).setAlwaysOnTop();
		}

		// 3. Exact camera-facing tangent silhouette rim so the true outer edge is crisp from any angle
		Minecraft mc = Minecraft.getInstance();
		Camera camera = mc != null ? mc.gameRenderer.getMainCamera() : null;
		if (camera != null && camera.isInitialized()) {
			Vec3 toCam = camera.position().subtract(center);
			double dist = toCam.length();
			if (dist > radius + 0.05) {
				Vec3 dir = toCam.scale(1.0 / dist);
				double ratio = radius / dist;
				double rimRadius = radius * Math.sqrt(Math.max(0.0, 1.0 - ratio * ratio));
				Vec3 rimCenter = center.add(dir.scale(radius * ratio));

				Vec3 refUp = Math.abs(dir.y) < 0.99 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
				Vec3 u = dir.cross(refUp).normalize().scale(rimRadius);
				Vec3 v = dir.cross(u).normalize().scale(rimRadius);

				int rimColor = ((subtle ? 0x78 : 0xD4) << 24) | rgb;
				float rimWidth = subtle ? 1.5F : 2.1F;
				double step = (Math.PI * 2.0) / segments;
				Vec3 prev = rimCenter.add(u);
				for (int i = 1; i <= segments; i++) {
					double angle = i * step;
					Vec3 next = rimCenter.add(u.scale(Math.cos(angle))).add(v.scale(Math.sin(angle)));
					Gizmos.line(prev, next, rimColor, rimWidth).setAlwaysOnTop();
					prev = next;
				}
			}
		}

		// 4. Surface footprint ring: exact spherical cross-section on the walkable floor surface above
		if (!subtle && mc != null && mc.level != null) {
			Double surfaceY = findUpperFloorSurfaceY(mc.level, center, radius);
			if (surfaceY != null) {
				double dy = surfaceY - center.y;
				if (dy > 0.35 && dy < radius - 0.05) {
					double floorR = Math.sqrt(radius * radius - dy * dy);
					double ringY = surfaceY + 0.03;
					int footColor = (0xAA << 24) | rgb;
					int dropColor = (0x55 << 24) | rgb;

					// Dashed footprint ring on the floor above
					int footSegs = Math.clamp((int) Math.ceil(floorR * 8.0), 24, 64);
					double step = (Math.PI * 2.0) / footSegs;
					for (int i = 0; i < footSegs; i += 2) {
						double a0 = i * step;
						double a1 = (i + 1) * step;
						Vec3 p0 = new Vec3(center.x + Math.cos(a0) * floorR, ringY, center.z + Math.sin(a0) * floorR);
						Vec3 p1 = new Vec3(center.x + Math.cos(a1) * floorR, ringY, center.z + Math.sin(a1) * floorR);
						Gizmos.line(p0, p1, footColor, 1.8F).setAlwaysOnTop();
					}

					// Subtle vertical plumb line from sphere center up to the floor
					Vec3 floorCenter = new Vec3(center.x, ringY, center.z);
					Gizmos.line(center, floorCenter, dropColor, 1.2F).setAlwaysOnTop();
				}
			}
		}
	}

	private static Double findUpperFloorSurfaceY(ClientLevel level, Vec3 center, double maxRise) {
		int bx = Mth.floor(center.x);
		int bz = Mth.floor(center.z);
		int startY = Mth.floor(center.y + 0.51);
		int maxY = Math.min(level.getMaxY() - 1, Mth.floor(center.y + maxRise));
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();

		for (int y = startY; y <= maxY; y++) {
			cursor.set(bx, y, bz);
			BlockState state = level.getBlockState(cursor);
			if (state.isAir()) {
				continue;
			}
			VoxelShape shape = state.getCollisionShape(level, cursor);
			if (shape.isEmpty()) {
				continue;
			}
			// Check that the space directly above is open/walkable
			above.set(bx, y + 1, bz);
			if (level.getBlockState(above).getCollisionShape(level, above).isEmpty()) {
				return y + shape.max(Direction.Axis.Y);
			}
		}
		return null;
	}

	private static void drawHorizontalRing(Vec3 center, double radius, double yOffset, int segments, int argb, float width) {
		double y = center.y + yOffset;
		double step = (Math.PI * 2.0) / segments;
		Vec3 prev = new Vec3(center.x + radius, y, center.z);
		for (int i = 1; i <= segments; i++) {
			double angle = i * step;
			Vec3 next = new Vec3(center.x + Math.cos(angle) * radius, y, center.z + Math.sin(angle) * radius);
			Gizmos.line(prev, next, argb, width).setAlwaysOnTop();
			prev = next;
		}
	}

	private static void drawMeridianRing(Vec3 center, double radius, double yaw, int segments, int argb, float width) {
		double cosYaw = Math.cos(yaw);
		double sinYaw = Math.sin(yaw);
		double step = (Math.PI * 2.0) / segments;
		Vec3 prev = new Vec3(center.x + radius * cosYaw, center.y, center.z + radius * sinYaw);
		for (int i = 1; i <= segments; i++) {
			double angle = i * step;
			double horiz = Math.cos(angle) * radius;
			double vert = Math.sin(angle) * radius;
			Vec3 next = new Vec3(center.x + horiz * cosYaw, center.y + vert, center.z + horiz * sinYaw);
			Gizmos.line(prev, next, argb, width).setAlwaysOnTop();
			prev = next;
		}
	}

	private static ParseResult parse(BlockPos origin, String rawCommand) {
		String collapsed = CommandLayoutStore.collapseCommand(rawCommand).trim();
		if (collapsed.startsWith("/")) {
			collapsed = collapsed.substring(1).trim();
		}
		if (collapsed.isEmpty()) {
			return new ParseResult(List.of(), List.of(), List.of());
		}

		String[] tokens = tokenize(collapsed);
		List<PreviewItem> out = new ArrayList<>();
		List<SphereItem> spheres = new ArrayList<>();
		List<RingItem> rings = new ArrayList<>();
		// Command blocks execute from their centre (x + 0.5, y + 0.5, z + 0.5), matching vanilla's
		// CommandSourceStack#getPosition() so relative offsets like ~-2.5 land at the exact spot.
		Vec3 ref = Vec3.atCenterOf(origin);

		int i = 0;
		while (i < tokens.length) {
			String tok = tokens[i];

			// Selector influence sphere / volume: @a[distance=..4.5], @e[x=..,dx=..], etc.
			if (isSelectorWithArgs(tok)) {
				parseSelectorPreview(tok, ref, out, spheres);
				i++;
				continue;
			}

			// execute clauses: positioned <x y z>, if/unless block <x y z>
			if (tok.equals("positioned") && i + 3 < tokens.length) {
				Vec3 v = parseVec3(tokens, i + 1, ref);
				if (v != null) {
					ref = v;
					out.add(new PreviewItem(pointBox(v, 0.25), COLOR_TEST, true, null));
					i += 4;
					continue;
				}
			}

			if ((tok.equals("if") || tok.equals("unless")) && i + 4 < tokens.length && tokens[i + 1].equals("block")) {
				BlockPos p = parseBlockPos(tokens, i + 2, ref);
				if (p != null) {
					out.add(new PreviewItem(new AABB(p), COLOR_TEST, true, null));
					i += 5;
					continue;
				}
			}

			if ((tok.equals("if") || tok.equals("unless")) && i + 10 < tokens.length && tokens[i + 1].equals("blocks")) {
				BlockPos a = parseBlockPos(tokens, i + 2, ref);
				BlockPos b = parseBlockPos(tokens, i + 5, ref);
				BlockPos dst = parseBlockPos(tokens, i + 8, ref);
				if (a != null && b != null && dst != null) {
					AABB srcBox = regionBox(a, b);
					int sizeX = Math.abs(b.getX() - a.getX()) + 1;
					int sizeY = Math.abs(b.getY() - a.getY()) + 1;
					int sizeZ = Math.abs(b.getZ() - a.getZ()) + 1;
					AABB dstBox = new AABB(dst.getX(), dst.getY(), dst.getZ(),
							dst.getX() + sizeX, dst.getY() + sizeY, dst.getZ() + sizeZ);
					out.add(new PreviewItem(srcBox, COLOR_TEST, false, dstBox));
					out.add(new PreviewItem(dstBox, COLOR_BLOCK, false, null));
					i += 11;
					continue;
				}
			}

			if (tok.equals("forceload") && i + 3 < tokens.length) {
				String sub = tokens[i + 1];
				if (sub.equals("add") || sub.equals("remove") || sub.equals("query")) {
					Double x1 = parseCoord(tokens[i + 2], ref.x);
					Double z1 = parseCoord(tokens[i + 3], ref.z);
					if (x1 != null && z1 != null) {
						Double x2 = (i + 5 < tokens.length) ? parseCoord(tokens[i + 4], ref.x) : null;
						Double z2 = (i + 5 < tokens.length) ? parseCoord(tokens[i + 5], ref.z) : null;
						int ix1 = (int) Math.floor(x1);
						int iz1 = (int) Math.floor(z1);
						int ix2 = x2 != null ? (int) Math.floor(x2) : ix1;
						int iz2 = z2 != null ? (int) Math.floor(z2) : iz1;
						int minCx = Math.floorDiv(Math.min(ix1, ix2), 16);
						int maxCx = Math.floorDiv(Math.max(ix1, ix2), 16);
						int minCz = Math.floorDiv(Math.min(iz1, iz2), 16);
						int maxCz = Math.floorDiv(Math.max(iz1, iz2), 16);
						if ((maxCx - minCx + 1) * (maxCz - minCz + 1) <= 64) {
							AABB chunkBox = new AABB(
									minCx * 16.0, origin.getY() - 2.0, minCz * 16.0,
									(maxCx + 1) * 16.0, origin.getY() + 10.0, (maxCz + 1) * 16.0);
							out.add(new PreviewItem(chunkBox, COLOR_REGION, true, null));
						}
					}
				}
				break;
			}

			if (tok.equals("spreadplayers") && i + 4 < tokens.length) {
				Double cx = parseCoord(tokens[i + 1], ref.x);
				Double cz = parseCoord(tokens[i + 2], ref.z);
				Double spreadDist = parseDouble(tokens[i + 3]);
				Double maxRange = parseDouble(tokens[i + 4]);
				if (cx != null && cz != null && maxRange != null && maxRange > 0.25 && maxRange <= MAX_SPHERE_RADIUS) {
					Vec3 center = new Vec3(cx, ref.y, cz);
					rings.add(new RingItem(center, maxRange, COLOR_REGION, false, true));
					if (spreadDist != null && spreadDist > 0.25 && spreadDist < maxRange) {
						rings.add(new RingItem(center, spreadDist, COLOR_REGION, true, false));
					}
				}
				break;
			}

			if (tok.equals("setblock") && i + 3 < tokens.length) {
				BlockPos p = parseBlockPos(tokens, i + 1, ref);
				if (p != null) {
					out.add(new PreviewItem(new AABB(p), COLOR_BLOCK, true, null));
				}
				break;
			}

			if (tok.equals("fill") && i + 6 < tokens.length) {
				BlockPos a = parseBlockPos(tokens, i + 1, ref);
				BlockPos b = parseBlockPos(tokens, i + 4, ref);
				if (a != null && b != null) {
					out.add(new PreviewItem(regionBox(a, b), COLOR_REGION, true, null));
				}
				break;
			}

			if (tok.equals("clone") && i + 9 < tokens.length) {
				BlockPos a = parseBlockPos(tokens, i + 1, ref);
				BlockPos b = parseBlockPos(tokens, i + 4, ref);
				BlockPos dst = parseBlockPos(tokens, i + 7, ref);
				if (a != null && b != null && dst != null) {
					AABB srcBox = regionBox(a, b);
					int sizeX = Math.abs(b.getX() - a.getX()) + 1;
					int sizeY = Math.abs(b.getY() - a.getY()) + 1;
					int sizeZ = Math.abs(b.getZ() - a.getZ()) + 1;
					AABB dstBox = new AABB(dst.getX(), dst.getY(), dst.getZ(),
							dst.getX() + sizeX, dst.getY() + sizeY, dst.getZ() + sizeZ);
					out.add(new PreviewItem(srcBox, COLOR_CLONE_SRC, false, dstBox));
					out.add(new PreviewItem(dstBox, COLOR_BLOCK, false, null));
				}
				break;
			}

			if (tok.equals("summon") && i + 4 < tokens.length) {
				Vec3 v = parseVec3(tokens, i + 2, ref);
				if (v != null) {
					out.add(new PreviewItem(summonBox(tokens[i + 1], v), COLOR_BLOCK, true, null));
				}
				break;
			}

			if (tok.equals("particle") && i + 4 < tokens.length) {
				Vec3 v = parseVec3(tokens, i + 2, ref);
				if (v != null) {
					out.add(new PreviewItem(pointBox(v, 0.25), COLOR_BLOCK, true, null));
				}
				break;
			}

			if ((tok.equals("tp") || tok.equals("teleport"))) {
				// Also inspect a selector target if present (e.g. tp @e[distance=..5] ~ ~5 ~)
				if (i + 1 < tokens.length && isSelectorWithArgs(tokens[i + 1])) {
					parseSelectorPreview(tokens[i + 1], ref, out, spheres);
				}
				// tp <x y z> or tp <target> <x y z>
				Vec3 v = (i + 4 < tokens.length) ? parseVec3(tokens, i + 2, ref) : null;
				if (v == null && i + 3 < tokens.length) {
					v = parseVec3(tokens, i + 1, ref);
				}
				if (v != null) {
					out.add(new PreviewItem(entityBox(v), COLOR_BLOCK, true, null));
				}
				break;
			}

			i++;
		}

		return new ParseResult(out, spheres, rings);
	}

	/** Splits a command on whitespace while keeping {@code [...]}, {@code {...}}, and quoted strings intact. */
	private static String[] tokenize(String input) {
		List<String> tokens = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		int bracketDepth = 0;
		int braceDepth = 0;
		char quote = 0;

		for (int i = 0; i < input.length(); i++) {
			char c = input.charAt(i);
			if (quote != 0) {
				cur.append(c);
				if (c == '\\' && i + 1 < input.length()) {
					cur.append(input.charAt(++i));
				} else if (c == quote) {
					quote = 0;
				}
				continue;
			}
			if (c == '"' || c == '\'') {
				quote = c;
				cur.append(c);
			} else if (c == '[') {
				bracketDepth++;
				cur.append(c);
			} else if (c == ']') {
				if (bracketDepth > 0) bracketDepth--;
				cur.append(c);
			} else if (c == '{') {
				braceDepth++;
				cur.append(c);
			} else if (c == '}') {
				if (braceDepth > 0) braceDepth--;
				cur.append(c);
			} else if (Character.isWhitespace(c) && bracketDepth == 0 && braceDepth == 0) {
				if (!cur.isEmpty()) {
					tokens.add(cur.toString());
					cur.setLength(0);
				}
			} else {
				cur.append(c);
			}
		}
		if (!cur.isEmpty()) {
			tokens.add(cur.toString());
		}
		return tokens.toArray(new String[0]);
	}

	private static boolean isSelectorWithArgs(String token) {
		if (token.length() < 4 || token.charAt(0) != '@' || token.charAt(2) != '[' || !token.endsWith("]")) {
			return false;
		}
		char kind = token.charAt(1);
		return kind == 'a' || kind == 'e' || kind == 'p' || kind == 'r' || kind == 'n' || kind == 's';
	}

	private static void parseSelectorPreview(String selector, Vec3 ref, List<PreviewItem> boxes, List<SphereItem> spheres) {
		String body = selector.substring(3, selector.length() - 1);
		List<String> entries = splitTopLevel(body, ',');

		double cx = ref.x;
		double cy = ref.y;
		double cz = ref.z;
		boolean hasExplicitPos = false;
		Double dx = null, dy = null, dz = null;
		Double distMin = null, distMax = null;

		for (String entry : entries) {
			int eq = entry.indexOf('=');
			if (eq <= 0) {
				continue;
			}
			String key = entry.substring(0, eq).trim();
			String val = entry.substring(eq + 1).trim();
			switch (key) {
				case "x" -> {
					Double v = parseDouble(val);
					if (v != null) { cx = v; hasExplicitPos = true; }
				}
				case "y" -> {
					Double v = parseDouble(val);
					if (v != null) { cy = v; hasExplicitPos = true; }
				}
				case "z" -> {
					Double v = parseDouble(val);
					if (v != null) { cz = v; hasExplicitPos = true; }
				}
				case "dx" -> dx = parseDouble(val);
				case "dy" -> dy = parseDouble(val);
				case "dz" -> dz = parseDouble(val);
				case "distance" -> {
					int dots = val.indexOf("..");
					if (dots >= 0) {
						String left = val.substring(0, dots).trim();
						String right = val.substring(dots + 2).trim();
						if (!left.isEmpty()) distMin = parseDouble(left);
						if (!right.isEmpty()) distMax = parseDouble(right);
					} else {
						Double exact = parseDouble(val);
						if (exact != null) {
							distMax = exact;
						}
					}
				}
				default -> {
				}
			}
		}

		Vec3 center = new Vec3(cx, cy, cz);

		if (distMax != null && distMax > 0.05 && distMax <= MAX_SPHERE_RADIUS) {
			spheres.add(new SphereItem(center, distMax, COLOR_TEST, false, hasExplicitPos));
			if (distMin != null && distMin > 0.05 && distMin < distMax) {
				spheres.add(new SphereItem(center, distMin, COLOR_TEST, true, false));
			}
		} else if (distMin != null && distMin > 0.05 && distMin <= MAX_SPHERE_RADIUS) {
			spheres.add(new SphereItem(center, distMin, COLOR_TEST, false, hasExplicitPos));
		}

		if (dx != null || dy != null || dz != null) {
			double ddx = dx == null ? 0.0 : dx;
			double ddy = dy == null ? 0.0 : dy;
			double ddz = dz == null ? 0.0 : dz;
			double minX = Math.min(cx, cx + ddx);
			double minY = Math.min(cy, cy + ddy);
			double minZ = Math.min(cz, cz + ddz);
			double maxX = Math.max(cx, cx + ddx) + 1.0;
			double maxY = Math.max(cy, cy + ddy) + 1.0;
			double maxZ = Math.max(cz, cz + ddz) + 1.0;
			boxes.add(new PreviewItem(new AABB(minX, minY, minZ, maxX, maxY, maxZ), COLOR_TEST, true, null));
		}
	}

	private static List<String> splitTopLevel(String input, char sep) {
		List<String> parts = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		int depth = 0;
		char quote = 0;
		for (int i = 0; i < input.length(); i++) {
			char c = input.charAt(i);
			if (quote != 0) {
				cur.append(c);
				if (c == '\\' && i + 1 < input.length()) {
					cur.append(input.charAt(++i));
				} else if (c == quote) {
					quote = 0;
				}
				continue;
			}
			if (c == '"' || c == '\'') {
				quote = c;
				cur.append(c);
			} else if (c == '{' || c == '[') {
				depth++;
				cur.append(c);
			} else if (c == '}' || c == ']') {
				if (depth > 0) depth--;
				cur.append(c);
			} else if (c == sep && depth == 0) {
				parts.add(cur.toString());
				cur.setLength(0);
			} else {
				cur.append(c);
			}
		}
		if (!cur.isEmpty()) {
			parts.add(cur.toString());
		}
		return parts;
	}

	private static Double parseDouble(String raw) {
		if (raw == null || raw.isEmpty()) {
			return null;
		}
		try {
			return Double.parseDouble(raw);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * Looks up the entity's actual registered hitbox from {@link BuiltInRegistries#ENTITY_TYPE} so
	 * every vanilla and modded mob previews at its true size, falling back to a 1x1x1 box when the
	 * entity is unknown or zero-sized (such as {@code minecraft:marker}).
	 */
	private static AABB summonBox(String rawId, Vec3 feet) {
		String idStr = rawId.contains(":") ? rawId : "minecraft:" + rawId;
		Identifier id = Identifier.tryParse(idStr);
		if (id != null) {
			EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
			if (type != null) {
				double w = type.getWidth();
				double h = type.getHeight();
				if (w > 0.05 && h > 0.05) {
					double halfW = w / 2.0;
					return new AABB(feet.x - halfW, feet.y, feet.z - halfW,
							feet.x + halfW, feet.y + h, feet.z + halfW);
				}
			}
		}
		return new AABB(feet.x - 0.5, feet.y, feet.z - 0.5, feet.x + 0.5, feet.y + 1.0, feet.z + 0.5);
	}

	private static AABB entityBox(Vec3 feet) {
		return new AABB(feet.x - 0.35, feet.y, feet.z - 0.35, feet.x + 0.35, feet.y + 1.8, feet.z + 0.35);
	}

	private static AABB pointBox(Vec3 center, double half) {
		return new AABB(center.x - half, center.y - half, center.z - half,
				center.x + half, center.y + half, center.z + half);
	}

	private static AABB regionBox(BlockPos a, BlockPos b) {
		int minX = Math.min(a.getX(), b.getX());
		int minY = Math.min(a.getY(), b.getY());
		int minZ = Math.min(a.getZ(), b.getZ());
		int maxX = Math.max(a.getX(), b.getX()) + 1;
		int maxY = Math.max(a.getY(), b.getY()) + 1;
		int maxZ = Math.max(a.getZ(), b.getZ()) + 1;
		return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
	}

	private static BlockPos parseBlockPos(String[] tokens, int start, Vec3 ref) {
		Vec3 v = parseVec3(tokens, start, ref);
		return v == null ? null : BlockPos.containing(v);
	}

	private static Vec3 parseVec3(String[] tokens, int start, Vec3 ref) {
		Double x = parseCoord(tokens[start], ref.x);
		Double y = parseCoord(tokens[start + 1], ref.y);
		Double z = parseCoord(tokens[start + 2], ref.z);
		if (x == null || y == null || z == null) {
			return null;
		}
		return new Vec3(x, y, z);
	}

	private static Double parseCoord(String token, double ref) {
		if (token == null || token.isEmpty() || token.charAt(0) == '^') {
			return null;
		}
		try {
			if (token.charAt(0) == '~') {
				if (token.length() == 1) {
					return ref;
				}
				return ref + Double.parseDouble(token.substring(1));
			}
			return Double.parseDouble(token);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private record PreviewItem(AABB box, int color, boolean connectFromOrigin, AABB arrowTo) {
	}

	private record SphereItem(Vec3 center, double radius, int color, boolean subtle, boolean connectFromOrigin) {
	}

	private record RingItem(Vec3 center, double radius, int color, boolean subtle, boolean connectFromOrigin) {
	}

	private record ParseResult(List<PreviewItem> boxes, List<SphereItem> spheres, List<RingItem> rings) {
	}
}
