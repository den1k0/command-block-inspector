package com.zoo.commandblockinspector.client.ide;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Finds {@code function namespace:path} references inside commands and locates the corresponding
 * unpacked {@code .mcfunction} file inside the active singleplayer world's {@code datapacks/} folder.
 */
public final class DatapackFunctionHelper {
	private static final Pattern FUNCTION_CALL = Pattern.compile("(?:^|\\s)/?function\\s+([a-z0-9_.-]+:[a-z0-9_./-]+)");

	private DatapackFunctionHelper() {
	}

	/** Extracts the first {@code namespace:path} referenced by a {@code function} command, or {@code null}. */
	public static String extractFunctionId(String command) {
		if (command == null || command.isBlank()) {
			return null;
		}
		String collapsed = CommandLayoutStore.collapseCommand(command);
		Matcher m = FUNCTION_CALL.matcher(collapsed);
		return m.find() ? m.group(1) : null;
	}

	/**
	 * Resolves an unpacked {@code .mcfunction} file in the singleplayer world's {@code datapacks/}
	 * directory. Returns {@code null} in multiplayer or if the function only lives inside a zip.
	 */
	public static ResolvedFunction resolve(Minecraft minecraft, String functionId) {
		if (minecraft == null || functionId == null) {
			return null;
		}
		int colon = functionId.indexOf(':');
		if (colon <= 0 || colon >= functionId.length() - 1) {
			return null;
		}
		String namespace = functionId.substring(0, colon);
		String relPath = functionId.substring(colon + 1);
		if (relPath.contains("..")) {
			return null;
		}

		IntegratedServer server = minecraft.getSingleplayerServer();
		if (server == null) {
			return null;
		}

		Path datapacksDir = server.getWorldPath(LevelResource.DATAPACK_DIR);
		if (!Files.isDirectory(datapacksDir)) {
			return null;
		}

		try (DirectoryStream<Path> stream = Files.newDirectoryStream(datapacksDir)) {
			for (Path pack : stream) {
				if (!Files.isDirectory(pack)) {
					continue;
				}
				// Modern 1.21+ / 26.x path: data/<ns>/function/<path>.mcfunction
				Path modern = pack.resolve("data").resolve(namespace).resolve("function").resolve(relPath + ".mcfunction");
				if (Files.isRegularFile(modern)) {
					return new ResolvedFunction(functionId, pack.getFileName().toString(), modern);
				}
				// Legacy fallback: data/<ns>/functions/<path>.mcfunction
				Path legacy = pack.resolve("data").resolve(namespace).resolve("functions").resolve(relPath + ".mcfunction");
				if (Files.isRegularFile(legacy)) {
					return new ResolvedFunction(functionId, pack.getFileName().toString(), legacy);
				}
			}
		} catch (IOException ignored) {
		}

		return null;
	}

	public record ResolvedFunction(String id, String packName, Path file) {
	}
}
