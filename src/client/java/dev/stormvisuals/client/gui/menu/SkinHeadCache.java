package dev.stormvisuals.client.gui.menu;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Async cache of licensed Minecraft player head textures (64x64 helm) fetched by username.
 * Kept as a separate helper class so StormMainMenuScreen remains 100% HotSwap-friendly.
 */
public final class SkinHeadCache {
	private static final int HEAD_PX = 64;
	private static final Map<String, Identifier> READY = new ConcurrentHashMap<>();
	private static final Map<String, DynamicTexture> TEXTURES = new ConcurrentHashMap<>();
	private static final Map<String, int[]> PENDING = new ConcurrentHashMap<>();
	private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();

	private SkinHeadCache() {
	}

	@Nullable
	public static Identifier getHeadTexture(String username) {
		if (username == null || username.isBlank()) {
			return null;
		}
		String key = username.trim().toLowerCase(Locale.ROOT);

		Identifier ready = READY.get(key);
		if (ready != null) {
			return ready;
		}

		// Upload if background download finished
		int[] pixels = PENDING.remove(key);
		if (pixels != null) {
			Minecraft mc = Minecraft.getInstance();
			if (mc != null && mc.getTextureManager() != null) {
				try {
					NativeImage img = new NativeImage(HEAD_PX, HEAD_PX, false);
					for (int py = 0; py < HEAD_PX; py++) {
						int row = py * HEAD_PX;
						for (int px = 0; px < HEAD_PX; px++) {
							img.setPixel(px, py, pixels[row + px]);
						}
					}
					String safeKey = key.replaceAll("[^a-z0-9_]", "_");
					Identifier id = Identifier.fromNamespaceAndPath("stormvisuals", "skin_head/" + safeKey);
					DynamicTexture tex = new DynamicTexture(() -> "StormVisuals Skin Head " + safeKey, img);
					mc.getTextureManager().register(id, tex);
					TEXTURES.put(key, tex);
					READY.put(key, id);
					return id;
				} catch (Exception ignored) {
				}
			}
		}

		// Kick off async fetch once per username
		if (IN_FLIGHT.add(key)) {
			String cleanName = username.trim();
			CompletableFuture.runAsync(() -> fetchAsync(key, cleanName));
		}

		return null;
	}

	private static void fetchAsync(String key, String username) {
		String encoded = URLEncoder.encode(username, StandardCharsets.UTF_8);
		String[] urls = {
			"https://minotar.net/helm/" + encoded + "/" + HEAD_PX + ".png",
			"https://mc-heads.net/avatar/" + encoded + "/" + HEAD_PX
		};
		for (String url : urls) {
			int[] pixels = downloadAndScale(url);
			if (pixels != null) {
				PENDING.put(key, pixels);
				return;
			}
		}
	}

	@Nullable
	private static int[] downloadAndScale(String urlStr) {
		HttpURLConnection conn = null;
		try {
			conn = (HttpURLConnection) URI.create(urlStr).toURL().openConnection();
			conn.setRequestMethod("GET");
			conn.setConnectTimeout(4000);
			conn.setReadTimeout(4000);
			conn.setRequestProperty("User-Agent", "StormVisuals/26.2");
			if (conn.getResponseCode() != 200) {
				return null;
			}
			try (InputStream in = conn.getInputStream()) {
				BufferedImage src = ImageIO.read(in);
				if (src == null || src.getWidth() <= 0 || src.getHeight() <= 0) {
					return null;
				}
				int sw = src.getWidth();
				int sh = src.getHeight();
				int[] out = new int[HEAD_PX * HEAD_PX];
				for (int y = 0; y < HEAD_PX; y++) {
					int sy = (y * sh) / HEAD_PX;
					int row = y * HEAD_PX;
					for (int x = 0; x < HEAD_PX; x++) {
						int sx = (x * sw) / HEAD_PX;
						out[row + x] = src.getRGB(sx, sy);
					}
				}
				return out;
			}
		} catch (Exception ignored) {
			return null;
		} finally {
			if (conn != null) {
				conn.disconnect();
			}
		}
	}
}
