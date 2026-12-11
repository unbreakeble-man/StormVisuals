package dev.stormvisuals.client.render.debris;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.Optional;

/**
 * Перекрашивает спрайты древних обломков напрямую в GPU-атласах текстур.
 * Работает одинаково в Vanilla и с Sodium/Indigo, без пересборки чанков.
 */
final class AncientDebrisAtlasUpdater {
	private static final Logger LOGGER = LoggerFactory.getLogger("stormvisuals");

	private static final Identifier[] SPRITE_IDS = {
		Identifier.withDefaultNamespace("block/ancient_debris_side"),
		Identifier.withDefaultNamespace("block/ancient_debris_top")
	};
	private static final Identifier[] TEXTURE_PATHS = {
		Identifier.withDefaultNamespace("textures/block/ancient_debris_side.png"),
		Identifier.withDefaultNamespace("textures/block/ancient_debris_top.png")
	};

	private static boolean appliedEnabled = false;
	private static int appliedRgb = -1;
	private static GpuTexture lastBlocksTexture = null;
	private static GpuTexture lastItemsTexture = null;

	private AncientDebrisAtlasUpdater() {
	}

	static void tick(Minecraft mc, boolean enabled, int argb) {
		if (mc == null || mc.gui.overlay() != null || mc.getAtlasManager() == null || mc.getResourceManager() == null) {
			return;
		}
		TextureAtlas blocksAtlas = getAtlasSafe(mc, AtlasIds.BLOCKS);
		TextureAtlas itemsAtlas = getAtlasSafe(mc, AtlasIds.ITEMS);
		GpuTexture curBlocks = getTextureSafe(blocksAtlas);
		GpuTexture curItems = getTextureSafe(itemsAtlas);
		if (curBlocks == null || curBlocks.isClosed() || (curBlocks.usage() & GpuTexture.USAGE_COPY_DST) == 0) {
			return;
		}

		int rgb = argb & 0x00FFFFFF;
		int stateKey = rgb | 0x01000000;
		boolean atlasReloaded = (curBlocks != lastBlocksTexture) || (curItems != lastItemsTexture);
		if (!atlasReloaded && enabled == appliedEnabled && (!enabled || stateKey == appliedRgb)) {
			return;
		}

		// Свежезагруженный атлас уже содержит оригинальные текстуры — не трогаем, если модуль выключен.
		if (atlasReloaded && !enabled) {
			appliedEnabled = false;
			appliedRgb = stateKey;
			lastBlocksTexture = curBlocks;
			lastItemsTexture = curItems;
			return;
		}

		boolean updatedAny = false;
		if (blocksAtlas != null && !curBlocks.isClosed()) {
			updatedAny |= applyToAtlas(mc, blocksAtlas, curBlocks, enabled, rgb);
		}
		if (itemsAtlas != null && curItems != null && !curItems.isClosed()
			&& (curItems.usage() & GpuTexture.USAGE_COPY_DST) != 0) {
			updatedAny |= applyToAtlas(mc, itemsAtlas, curItems, enabled, rgb);
		}

		if (updatedAny || !enabled) {
			appliedEnabled = enabled;
			appliedRgb = stateKey;
			lastBlocksTexture = curBlocks;
			lastItemsTexture = curItems;
		}
	}

	private static TextureAtlas getAtlasSafe(Minecraft mc, Identifier atlasId) {
		try {
			return mc.getAtlasManager().getAtlasOrThrow(atlasId);
		} catch (Exception ignored) {
			return null;
		}
	}

	private static GpuTexture getTextureSafe(TextureAtlas atlas) {
		if (atlas == null) {
			return null;
		}
		try {
			return atlas.getTexture();
		} catch (IllegalStateException ignored) {
			// Atlas texture is not initialized yet during startup or resource reload.
			return null;
		}
	}

	private static boolean applyToAtlas(
		Minecraft mc,
		TextureAtlas atlas,
		GpuTexture gpuTexture,
		boolean enabled,
		int rgb
	) {
		boolean updated = false;
		TextureAtlasSprite missing = atlas.missingSprite();
		int atlasW = gpuTexture.getWidth(0);
		int atlasH = gpuTexture.getHeight(0);
		for (int i = 0; i < SPRITE_IDS.length; i++) {
			TextureAtlasSprite sprite = atlas.getSprite(SPRITE_IDS[i]);
			if (sprite == null || sprite == missing) {
				continue;
			}
			int spriteW = sprite.contents().width();
			int spriteH = sprite.contents().height();
			if (spriteW <= 0 || spriteH <= 0) {
				continue;
			}
			// В Minecraft 26.2 sprite.getX()/getY() указывают на начало области с padding,
			// а фактический спрайт начинается с (x + padX, y + padY) = (u0 * atlasW, v0 * atlasH).
			int contentX = Math.round(sprite.getU0() * atlasW);
			int contentY = Math.round(sprite.getV0() * atlasH);
			int padX = Math.max(0, contentX - sprite.getX());
			int padY = Math.max(0, contentY - sprite.getY());
			try (NativeImage base = loadSpriteImage(mc, TEXTURE_PATHS[i], spriteW, spriteH)) {
				if (base == null) {
					continue;
				}
				if (enabled) {
					recolorImage(base, rgb);
				}
				if (padX > 0 || padY > 0) {
					int dstW = spriteW + padX * 2;
					int dstH = spriteH + padY * 2;
					try (NativeImage padded = new NativeImage(NativeImage.Format.RGBA, dstW, dstH, false)) {
						for (int py = 0; py < dstH; py++) {
							int sy = Math.max(0, Math.min(spriteH - 1, py - padY));
							for (int px = 0; px < dstW; px++) {
								int sx = Math.max(0, Math.min(spriteW - 1, px - padX));
								padded.setPixel(px, py, base.getPixel(sx, sy));
							}
						}
						uploadWithMipmaps(gpuTexture, sprite.getX(), sprite.getY(), padded);
					}
				} else {
					uploadWithMipmaps(gpuTexture, contentX, contentY, base);
				}
				updated = true;
			} catch (Exception e) {
				LOGGER.warn("Failed to update AncientDebris sprite {}: {}", SPRITE_IDS[i], e.getMessage());
			}
		}
		return updated;
	}

	private static NativeImage loadSpriteImage(Minecraft mc, Identifier texturePath, int targetW, int targetH) {
		Optional<Resource> res = mc.getResourceManager().getResource(texturePath);
		if (res.isEmpty()) {
			return null;
		}
		try (InputStream in = res.get().open(); NativeImage loaded = NativeImage.read(NativeImage.Format.RGBA, in)) {
			NativeImage result = new NativeImage(NativeImage.Format.RGBA, targetW, targetH, false);
			int srcW = loaded.getWidth();
			int srcH = Math.min(loaded.getHeight(), srcW); // Первый кадр, если текстура анимирована
			for (int y = 0; y < targetH; y++) {
				int sy = Math.min(srcH - 1, (y * srcH) / targetH);
				for (int x = 0; x < targetW; x++) {
					int sx = Math.min(srcW - 1, (x * srcW) / targetW);
					result.setPixel(x, y, loaded.getPixel(sx, sy));
				}
			}
			return result;
		} catch (Exception e) {
			LOGGER.warn("Failed to read texture {}: {}", texturePath, e.getMessage());
			return null;
		}
	}

	private static void recolorImage(NativeImage img, int rgb) {
		int w = img.getWidth();
		int h = img.getHeight();
		float minLum = 1.0f;
		float maxLum = 0.0f;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int px = img.getPixel(x, y);
				int a = (px >>> 24) & 0xFF;
				if (a == 0) {
					continue;
				}
				float lum = luminance(px);
				if (lum < minLum) minLum = lum;
				if (lum > maxLum) maxLum = lum;
			}
		}

		float range = Math.max(0.08f, maxLum - minLum);
		float tr = ((rgb >>> 16) & 0xFF) / 255.0f;
		float tg = ((rgb >>> 8) & 0xFF) / 255.0f;
		float tb = (rgb & 0xFF) / 255.0f;

		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int px = img.getPixel(x, y);
				int a = (px >>> 24) & 0xFF;
				if (a == 0) {
					continue;
				}
				float norm = clamp01((luminance(px) - minLum) / range);
				// Сохраняем контрастный рельеф древних обломков, но делаем цвет ярким и насыщенным.
				float shade = 0.28f + norm * 0.72f;
				int nr = Math.min(255, Math.round(tr * shade * 255.0f));
				int ng = Math.min(255, Math.round(tg * shade * 255.0f));
				int nb = Math.min(255, Math.round(tb * shade * 255.0f));
				img.setPixel(x, y, (a << 24) | (nr << 16) | (ng << 8) | nb);
			}
		}
	}

	private static void uploadWithMipmaps(GpuTexture gpuTexture, int baseX, int baseY, NativeImage level0) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		int mipLevels = Math.max(1, gpuTexture.getMipLevels());
		NativeImage current = level0;
		try {
			for (int mip = 0; mip < mipLevels; mip++) {
				int mx = baseX >> mip;
				int my = baseY >> mip;
				int mw = current.getWidth();
				int mh = current.getHeight();
				if (mx + mw > gpuTexture.getWidth(mip) || my + mh > gpuTexture.getHeight(mip)) {
					break;
				}
				encoder.writeToTexture(gpuTexture, current, mip, 0, mx, my);

				if (mip + 1 < mipLevels) {
					int nextW = mw >> 1;
					int nextH = mh >> 1;
					if (nextW < 1 || nextH < 1) {
						break;
					}
					NativeImage next = downsample2x(current, nextW, nextH);
					if (current != level0) {
						current.close();
					}
					current = next;
				}
			}
		} finally {
			if (current != level0) {
				current.close();
			}
		}
	}

	private static NativeImage downsample2x(NativeImage src, int dstW, int dstH) {
		NativeImage dst = new NativeImage(NativeImage.Format.RGBA, dstW, dstH, false);
		int srcW = src.getWidth();
		int srcH = src.getHeight();
		for (int y = 0; y < dstH; y++) {
			int sy0 = y * 2;
			int sy1 = Math.min(srcH - 1, sy0 + 1);
			for (int x = 0; x < dstW; x++) {
				int sx0 = x * 2;
				int sx1 = Math.min(srcW - 1, sx0 + 1);
				int c00 = src.getPixel(sx0, sy0);
				int c10 = src.getPixel(sx1, sy0);
				int c01 = src.getPixel(sx0, sy1);
				int c11 = src.getPixel(sx1, sy1);
				int a = (((c00 >>> 24) & 0xFF) + ((c10 >>> 24) & 0xFF) + ((c01 >>> 24) & 0xFF) + ((c11 >>> 24) & 0xFF)) >> 2;
				int r = (((c00 >>> 16) & 0xFF) + ((c10 >>> 16) & 0xFF) + ((c01 >>> 16) & 0xFF) + ((c11 >>> 16) & 0xFF)) >> 2;
				int g = (((c00 >>> 8) & 0xFF) + ((c10 >>> 8) & 0xFF) + ((c01 >>> 8) & 0xFF) + ((c11 >>> 8) & 0xFF)) >> 2;
				int b = ((c00 & 0xFF) + (c10 & 0xFF) + (c01 & 0xFF) + (c11 & 0xFF)) >> 2;
				dst.setPixel(x, y, (a << 24) | (r << 16) | (g << 8) | b);
			}
		}
		return dst;
	}

	private static float luminance(int argb) {
		int r = (argb >>> 16) & 0xFF;
		int g = (argb >>> 8) & 0xFF;
		int b = argb & 0xFF;
		return (0.299f * r + 0.587f * g + 0.114f * b) / 255.0f;
	}

	private static float clamp01(float v) {
		return v < 0.0f ? 0.0f : Math.min(1.0f, v);
	}
}
