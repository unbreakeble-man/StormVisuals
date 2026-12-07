package dev.stormvisuals.client.hotswap;

import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.IconManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.HashMap;
import java.util.Map;

/**
 * Lightweight background {@link WatchService} daemon that automatically hot-reloads:
 * <ul>
 *     <li>GLSL Shaders ({@code src/client/resources/assets/stormvisuals/shaders/core/*.vsh/.fsh})</li>
 *     <li>PNG Icons ({@code src/client/resources/assets/stormvisuals/textures/icons/*.png})</li>
 *     <li>MTSDF Fonts ({@code src/client/resources/assets/stormvisuals/fonts/*.png/.json})</li>
 *     <li>Live Design Tokens ({@code config/stormvisuals_design.json})</li>
 *     <li>Java HotSwap completion ping ({@code config/.hotswap_ping})</li>
 * </ul>
 * Every GPU operation is marshaled safely onto Minecraft's render thread with zero crash risk.
 */
public final class LiveAssetReloader {
	private static volatile boolean started = false;
	@Nullable
	private static Path devAssetsRoot = null;
	@Nullable
	private static Path shadersDir = null;
	@Nullable
	private static Path iconsDir = null;
	@Nullable
	private static Path fontsDir = null;
	@Nullable
	private static Path configDir = null;

	private LiveAssetReloader() {
	}

	public static synchronized void start() {
		if (started) {
			return;
		}
		started = true;

		configDir = FabricLoader.getInstance().getConfigDir();
		devAssetsRoot = locateDevAssetsRoot();
		if (devAssetsRoot != null) {
			shadersDir = devAssetsRoot.resolve("shaders").resolve("core");
			iconsDir = devAssetsRoot.resolve("textures").resolve("icons");
			fontsDir = devAssetsRoot.resolve("fonts");
			StormVisualsClient.LOGGER.info("[HotSwap] Watching dev assets root: {}", devAssetsRoot);
		} else {
			StormVisualsClient.LOGGER.info("[HotSwap] Running outside dev workspace — watching config only: {}", configDir);
		}

		Thread watcher = new Thread(LiveAssetReloader::watchLoop, "StormVisuals-HotSwap-Watcher");
		watcher.setDaemon(true);
		watcher.start();
	}

	@Nullable
	private static Path locateDevAssetsRoot() {
		Path gameDir = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
		Path[] candidates = {
			gameDir.resolve("..").resolve("src/client/resources/assets/stormvisuals").normalize(),
			gameDir.resolve("src/client/resources/assets/stormvisuals").normalize()
		};
		for (Path c : candidates) {
			if (Files.isDirectory(c)) {
				return c;
			}
		}
		return null;
	}

	/** Manual full reload triggered by F9 or {@code /sv reload}. */
	public static void reloadAllNow() {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			SafeRenderGuard.clearErrors();
			DesignConfig.loadOrCreate(false);

			int icons = 0;
			int fonts = 0;
			if (shadersDir != null) {
				StormRenderPipelines.hotReloadFromDisk(shadersDir, null);
			}
			if (iconsDir != null) {
				icons = IconManager.get().hotReloadAllFromDir(iconsDir);
			}
			if (fontsDir != null) {
				fonts = MsdfFonts.hotReloadAll(fontsDir);
			}
			SafeRenderGuard.showToast(
				"HotSwap All: design + shaders + " + icons + " icons + " + fonts + " fonts",
				false
			);
		});
	}

	private static void watchLoop() {
		try (WatchService ws = FileSystems.getDefault().newWatchService()) {
			Map<WatchKey, String> keyMap = new HashMap<>();

			registerIfExists(ws, keyMap, configDir, "config");
			registerIfExists(ws, keyMap, shadersDir, "shaders");
			registerIfExists(ws, keyMap, iconsDir, "icons");
			registerIfExists(ws, keyMap, fontsDir, "fonts");

			Map<String, Long> lastTrigger = new HashMap<>();

			while (!Thread.currentThread().isInterrupted()) {
				WatchKey key = ws.take();
				String kind = keyMap.get(key);
				if (kind == null) {
					key.reset();
					continue;
				}
				// Small settle pause so IDE/editor finishes writing file atomically
				Thread.sleep(110L);

				for (WatchEvent<?> ev : key.pollEvents()) {
					if (ev.kind() == StandardWatchEventKinds.OVERFLOW) continue;
					Object ctx = ev.context();
					if (!(ctx instanceof Path rel)) continue;
					String fileName = rel.getFileName().toString();
					if (fileName.endsWith(".tmp") || fileName.endsWith("~")) continue;

					String dedupKey = kind + ":" + fileName;
					long now = System.currentTimeMillis();
					Long prev = lastTrigger.get(dedupKey);
					if (prev != null && (now - prev) < 220L) {
						continue;
					}
					lastTrigger.put(dedupKey, now);

					handleFileChange(kind, fileName);
				}
				key.reset();
			}
		} catch (InterruptedException ignored) {
			Thread.currentThread().interrupt();
		} catch (Throwable t) {
			StormVisualsClient.LOGGER.warn("[HotSwap] Watcher stopped: {}", t.getMessage());
		}
	}

	private static void registerIfExists(WatchService ws, Map<WatchKey, String> map, @Nullable Path dir, String label) {
		if (dir == null) return;
		try {
			Files.createDirectories(dir);
			WatchKey key = dir.register(ws, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_CREATE);
			map.put(key, label);
		} catch (Exception e) {
			StormVisualsClient.LOGGER.warn("[HotSwap] Could not watch {}: {}", dir, e.getMessage());
		}
	}

	private static void handleFileChange(String kind, String fileName) {
		Minecraft mc = Minecraft.getInstance();
		switch (kind) {
			case "config" -> {
				if (fileName.equals("stormvisuals_design.json")) {
					mc.execute(() -> DesignConfig.loadOrCreate(true));
				} else if (fileName.equals(".hotswap_ping") && configDir != null) {
					Path pingFile = configDir.resolve(".hotswap_ping");
					String info = "Java classes reloaded";
					try {
						String txt = Files.readString(pingFile, StandardCharsets.UTF_8).trim();
						if (!txt.isEmpty()) info = txt;
					} catch (Exception ignored) {
					}
					final String toast = info;
					mc.execute(() -> {
						SafeRenderGuard.clearErrors();
						SafeRenderGuard.showToast("HotSwap: " + toast, false);
					});
				}
			}
			case "shaders" -> {
				if (fileName.endsWith(".vsh") || fileName.endsWith(".fsh")) {
					Path dir = shadersDir;
					mc.execute(() -> StormRenderPipelines.hotReloadFromDisk(dir, fileName));
				}
			}
			case "icons" -> {
				if (fileName.endsWith(".png") && iconsDir != null) {
					String base = fileName.substring(0, fileName.length() - 4);
					Path full = iconsDir.resolve(fileName);
					mc.execute(() -> {
						if (IconManager.get().hotReloadByName(base, full)) {
							SafeRenderGuard.showToast("HotSwap Icon: " + fileName, false);
						} else {
							SafeRenderGuard.showToast("Icon reload failed: " + fileName, true);
						}
					});
				}
			}
			case "fonts" -> {
				if ((fileName.endsWith(".png") || fileName.endsWith(".json")) && fontsDir != null) {
					Path dir = fontsDir;
					mc.execute(() -> {
						int n = MsdfFonts.hotReloadAll(dir);
						if (n > 0) {
							SafeRenderGuard.showToast("HotSwap Font: " + fileName, false);
						}
					});
				}
			}
		}
	}
}
