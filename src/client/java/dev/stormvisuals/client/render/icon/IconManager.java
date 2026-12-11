package dev.stormvisuals.client.render.icon;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import dev.stormvisuals.client.StormVisualsClient;
import net.minecraft.resources.Identifier;

import java.nio.file.Path;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central cache and GPU lifecycle manager for high-DPI mipmapped PNG icons.
 * Supports loading from mod resources ({@code assets/<ns>/textures/icons/<name>.png})
 * or external PNG files on disk.
 */
public final class IconManager {
	private static final IconManager INSTANCE = new IconManager();

	private final Map<Identifier, PngIcon> resourceIcons = new ConcurrentHashMap<>();
	private final Map<Path, PngIcon> externalIcons = new ConcurrentHashMap<>();
	private GpuSampler highQualitySampler;

	private IconManager() {
	}

	public static IconManager get() {
		return INSTANCE;
	}

	GpuSampler getHighQualitySampler() {
		if (this.highQualitySampler == null) {
			var device = RenderSystem.getDevice();
			int maxAniso = 1;
			try {
				maxAniso = Math.clamp(8, 1, Math.max(1, device.getDeviceInfo().limits().maxAnisotropy()));
			} catch (Throwable ignored) {
				maxAniso = 1;
			}
			this.highQualitySampler = device.createSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				FilterMode.LINEAR,
				FilterMode.LINEAR,
				maxAniso, // Up to 8x anisotropic (clamped to device limit) + trilinear mipmapping
				OptionalDouble.empty()
			);
		}
		return this.highQualitySampler;
	}

	/** Loads an icon from {@code assets/stormvisuals/textures/icons/<name>.png}. */
	public PngIcon of(String name) {
		return load(Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, "textures/icons/" + name + ".png"));
	}

	/** Loads any PNG resource by full Minecraft {@link Identifier}. */
	public PngIcon load(Identifier resourceId) {
		return this.resourceIcons.computeIfAbsent(resourceId, PngIcon::new);
	}

	/** Loads an external PNG file directly from disk (e.g. user-supplied custom icons). */
	public PngIcon loadExternal(Path path) {
		return this.externalIcons.computeIfAbsent(path.toAbsolutePath().normalize(), PngIcon::new);
	}

	public int preloadAllRegistered() {
		int loaded = 0;
		for (PngIcon icon : this.resourceIcons.values()) {
			if (icon.ensureLoaded()) loaded++;
		}
		for (PngIcon icon : this.externalIcons.values()) {
			if (icon.ensureLoaded()) loaded++;
		}
		return loaded;
	}

	/** Hot-reloads a single icon from disk by its base name (without .png) if present. */
	public boolean hotReloadByName(String iconName, Path pngFile) {
		Identifier id = Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, "textures/icons/" + iconName + ".png");
		PngIcon icon = this.resourceIcons.computeIfAbsent(id, PngIcon::new);
		return icon.reloadFromFile(pngFile);
	}

	/** Hot-reloads all PNG icons found inside the given icons folder. */
	public int hotReloadAllFromDir(Path iconsDir) {
		if (iconsDir == null || !java.nio.file.Files.isDirectory(iconsDir)) {
			return 0;
		}
		int count = 0;
		try (var stream = java.nio.file.Files.list(iconsDir)) {
			for (Path p : stream.toList()) {
				String fn = p.getFileName().toString();
				if (fn.endsWith(".png")) {
					String name = fn.substring(0, fn.length() - 4);
					if (hotReloadByName(name, p)) {
						count++;
					}
				}
			}
		} catch (Exception e) {
			StormVisualsClient.LOGGER.warn("[HotSwap] Could not scan icons dir {}: {}", iconsDir, e.getMessage());
		}
		return count;
	}

	public void closeAll() {
		for (PngIcon icon : this.resourceIcons.values()) {
			icon.close();
		}
		for (PngIcon icon : this.externalIcons.values()) {
			icon.close();
		}
		if (this.highQualitySampler != null) {
			this.highQualitySampler.close();
			this.highQualitySampler = null;
		}
	}
}
