package dev.stormvisuals.client.render.font;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.core.StormGuiGraphicsAccess;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.joml.Matrix3x2f;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Multi-channel + True Signed Distance Field (MTSDF) font loader and renderer
 * for crisp, sub-pixel anti-aliased Quicksand typography in Minecraft 26.2.
 */
public final class MsdfFont {
	private final String baseName;
	private final Identifier jsonId;
	private final Identifier pngId;

	private final Map<Integer, Glyph> glyphs = new HashMap<>();
	private final Map<Long, Float> kerning = new HashMap<>();
	private float lineHeight = 1.25f;
	private float ascender = -0.95f;
	private float capHeight = 0.72f;
	private float atlasWidth = 1f;
	private float atlasHeight = 1f;

	private boolean loaded = false;
	private boolean failed = false;

	private GpuTexture texture;
	private GpuTextureView textureView;
	private GpuSampler linearSampler;
	private TextureSetup textureSetup;

	public MsdfFont(String baseName) {
		this.baseName = baseName;
		this.jsonId = Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, "fonts/" + baseName + ".json");
		this.pngId = Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, "fonts/" + baseName + ".png");
	}

	public String getBaseName() {
		return this.baseName;
	}

	/** Atomically hot-reloads this MTSDF font from {@code fontsDir/<baseName>.json} & {@code .png}. */
	public boolean reloadFromDisk(java.nio.file.Path fontsDir) {
		if (fontsDir == null) return false;
		java.nio.file.Path jsonPath = fontsDir.resolve(this.baseName + ".json");
		java.nio.file.Path pngPath = fontsDir.resolve(this.baseName + ".png");
		if (!java.nio.file.Files.isRegularFile(jsonPath) || !java.nio.file.Files.isRegularFile(pngPath)) {
			return false;
		}
		GpuTexture oldTex = this.texture;
		GpuTextureView oldView = this.textureView;
		GpuSampler oldSampler = this.linearSampler;
		TextureSetup oldSetup = this.textureSetup;
		try {
			try (InputStream in = java.nio.file.Files.newInputStream(jsonPath);
				 InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
				JsonObject atlas = root.getAsJsonObject("atlas");
				this.atlasWidth = atlas.get("width").getAsFloat();
				this.atlasHeight = atlas.get("height").getAsFloat();
				boolean yBottom = atlas.has("yOrigin") && "bottom".equalsIgnoreCase(atlas.get("yOrigin").getAsString());
				this.glyphs.clear();
				this.kerning.clear();
				if (root.has("variants")) {
					JsonArray variants = root.getAsJsonArray("variants");
					for (int i = 0; i < variants.size(); i++) {
						JsonObject variant = variants.get(i).getAsJsonObject();
						if (i == 0 && variant.has("metrics")) parseMetrics(variant.getAsJsonObject("metrics"));
						parseGlyphs(variant.getAsJsonArray("glyphs"), yBottom);
						if (variant.has("kerning")) parseKerning(variant.getAsJsonArray("kerning"));
					}
				} else {
					if (root.has("metrics")) parseMetrics(root.getAsJsonObject("metrics"));
					parseGlyphs(root.getAsJsonArray("glyphs"), yBottom);
					if (root.has("kerning")) parseKerning(root.getAsJsonArray("kerning"));
				}
				Glyph capH = this.glyphs.get((int) 'H');
				if (capH != null && capH.hasGeometry) this.capHeight = Math.abs(capH.planeTop);
			}
			try (InputStream pngIn = java.nio.file.Files.newInputStream(pngPath);
				 NativeImage img = NativeImage.read(pngIn)) {
				GpuDevice device = RenderSystem.getDevice();
				this.texture = device.createTexture(
					() -> "StormVisuals MTSDF " + this.baseName,
					GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
					GpuFormat.RGBA8_UNORM,
					img.getWidth(), img.getHeight(), 1, 1
				);
				device.createCommandEncoder().writeToTexture(this.texture, img);
				this.textureView = device.createTextureView(this.texture);
				this.linearSampler = device.createSampler(
					AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
					FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty()
				);
				this.textureSetup = TextureSetup.singleTexture(this.textureView, this.linearSampler);
			}
			this.loaded = true;
			this.failed = false;
			if (oldSampler != null) oldSampler.close();
			if (oldView != null && !oldView.isClosed()) oldView.close();
			if (oldTex != null && !oldTex.isClosed()) oldTex.close();
			return true;
		} catch (Throwable t) {
			this.texture = oldTex;
			this.textureView = oldView;
			this.linearSampler = oldSampler;
			this.textureSetup = oldSetup;
			StormVisualsClient.LOGGER.warn("[HotSwap] Failed reloading font {}: {}", this.baseName, t.getMessage());
			return false;
		}
	}

	private record Glyph(
		float advance,
		boolean hasGeometry,
		float planeLeft, float planeTop, float planeRight, float planeBottom,
		float u0, float v0, float u1, float v1
	) {
	}

	public boolean ensureLoaded() {
		if (this.loaded && this.texture != null && !this.texture.isClosed()) {
			return true;
		}
		if (this.failed) {
			return false;
		}
		try {
			var rm = Minecraft.getInstance() != null ? Minecraft.getInstance().getResourceManager() : null;
			Optional<Resource> jsonRes = rm != null ? rm.getResource(this.jsonId) : Optional.empty();
			Optional<Resource> pngRes = rm != null ? rm.getResource(this.pngId) : Optional.empty();

			InputStream jsonStream = jsonRes.isPresent()
				? jsonRes.get().open()
				: StormVisualsClient.class.getResourceAsStream("/assets/" + this.jsonId.getNamespace() + "/" + this.jsonId.getPath());
			InputStream pngStream = pngRes.isPresent()
				? pngRes.get().open()
				: StormVisualsClient.class.getResourceAsStream("/assets/" + this.pngId.getNamespace() + "/" + this.pngId.getPath());

			if (jsonStream == null || pngStream == null) {
				if (jsonStream != null) jsonStream.close();
				if (pngStream != null) pngStream.close();
				return false;
			}

			// 1. Parse msdf-atlas-gen JSON metadata (supports both multi-font variants[] and flat format)
			try (InputStream in = jsonStream;
				 InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
				JsonObject atlas = root.getAsJsonObject("atlas");
				this.atlasWidth = atlas.get("width").getAsFloat();
				this.atlasHeight = atlas.get("height").getAsFloat();
				boolean yBottom = atlas.has("yOrigin") && "bottom".equalsIgnoreCase(atlas.get("yOrigin").getAsString());

				this.glyphs.clear();
				this.kerning.clear();

				if (root.has("variants")) {
					JsonArray variants = root.getAsJsonArray("variants");
					for (int i = 0; i < variants.size(); i++) {
						JsonObject variant = variants.get(i).getAsJsonObject();
						if (i == 0 && variant.has("metrics")) {
							parseMetrics(variant.getAsJsonObject("metrics"));
						}
						parseGlyphs(variant.getAsJsonArray("glyphs"), yBottom);
						if (variant.has("kerning")) {
							parseKerning(variant.getAsJsonArray("kerning"));
						}
					}
				} else {
					if (root.has("metrics")) {
						parseMetrics(root.getAsJsonObject("metrics"));
					}
					parseGlyphs(root.getAsJsonArray("glyphs"), yBottom);
					if (root.has("kerning")) {
						parseKerning(root.getAsJsonArray("kerning"));
					}
				}

				// Derive accurate optical cap height from 'H' if present
				Glyph capH = this.glyphs.get((int) 'H');
				if (capH != null && capH.hasGeometry) {
					this.capHeight = Math.abs(capH.planeTop);
				}
			}

			// 2. Upload PNG atlas to RGBA8_UNORM GPU texture with LINEAR filtering
			try (InputStream pngIn = pngStream;
				 NativeImage img = NativeImage.read(pngIn)) {
				GpuDevice device = RenderSystem.getDevice();
				this.texture = device.createTexture(
					() -> "StormVisuals MTSDF " + this.pngId.getPath(),
					GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
					GpuFormat.RGBA8_UNORM,
					img.getWidth(),
					img.getHeight(),
					1,
					1
				);
				device.createCommandEncoder().writeToTexture(this.texture, img);
				this.textureView = device.createTextureView(this.texture);
				this.linearSampler = device.createSampler(
					AddressMode.CLAMP_TO_EDGE,
					AddressMode.CLAMP_TO_EDGE,
					FilterMode.LINEAR,
					FilterMode.LINEAR,
					1,
					OptionalDouble.empty()
				);
				this.textureSetup = TextureSetup.singleTexture(this.textureView, this.linearSampler);
			}

			this.loaded = true;
			StormVisualsClient.LOGGER.info("Loaded MTSDF font {} ({} glyphs)", this.jsonId.getPath(), this.glyphs.size());
			return true;
		} catch (Exception e) {
			this.failed = true;
			StormVisualsClient.LOGGER.error("Failed to load MTSDF font {}", this.jsonId, e);
			return false;
		}
	}

	private void parseMetrics(JsonObject metrics) {
		this.lineHeight = metrics.get("lineHeight").getAsFloat();
		this.ascender = metrics.get("ascender").getAsFloat();
	}

	private void parseGlyphs(JsonArray arr, boolean yBottom) {
		if (arr == null) return;
		for (JsonElement el : arr) {
			JsonObject g = el.getAsJsonObject();
			int code = g.get("unicode").getAsInt();
			float advance = g.get("advance").getAsFloat();
			if (g.has("planeBounds") && g.has("atlasBounds")) {
				JsonObject pb = g.getAsJsonObject("planeBounds");
				JsonObject ab = g.getAsJsonObject("atlasBounds");
				float pl = pb.get("left").getAsFloat();
				float pr = pb.get("right").getAsFloat();
				float pt = yBottom ? -pb.get("top").getAsFloat() : pb.get("top").getAsFloat();
				float pbot = yBottom ? -pb.get("bottom").getAsFloat() : pb.get("bottom").getAsFloat();

				float u0 = ab.get("left").getAsFloat() / this.atlasWidth;
				float u1 = ab.get("right").getAsFloat() / this.atlasWidth;
				float v0 = yBottom ? (1f - ab.get("top").getAsFloat() / this.atlasHeight) : (ab.get("top").getAsFloat() / this.atlasHeight);
				float v1 = yBottom ? (1f - ab.get("bottom").getAsFloat() / this.atlasHeight) : (ab.get("bottom").getAsFloat() / this.atlasHeight);

				this.glyphs.putIfAbsent(code, new Glyph(advance, true, pl, pt, pr, pbot, u0, v0, u1, v1));
			} else {
				this.glyphs.putIfAbsent(code, new Glyph(advance, false, 0, 0, 0, 0, 0, 0, 0, 0));
			}
		}
	}

	private void parseKerning(JsonArray arr) {
		if (arr == null) return;
		for (JsonElement el : arr) {
			JsonObject k = el.getAsJsonObject();
			long key = (((long) k.get("unicode1").getAsInt()) << 32) | (k.get("unicode2").getAsInt() & 0xFFFFFFFFL);
			this.kerning.put(key, k.get("advance").getAsFloat());
		}
	}

	public boolean canDraw(String text) {
		return ensureLoaded() && text.codePoints().allMatch(this.glyphs::containsKey);
	}

	public float width(String text, float size) {
		if (text == null || text.isEmpty() || !ensureLoaded()) {
			return 0f;
		}
		float w = 0f;
		int prev = -1;
		for (int i = 0; i < text.length(); i++) {
			int cp = text.charAt(i);
			Glyph g = this.glyphs.get(cp);
			if (g == null) g = this.glyphs.get((int) '?');
			if (g == null) continue;
			if (prev >= 0) {
				Float kern = this.kerning.get((((long) prev) << 32) | (cp & 0xFFFFFFFFL));
				if (kern != null) w += kern * size;
			}
			w += g.advance * size;
			prev = cp;
		}
		return w;
	}

	/** Visual cap-height in GUI pixels for crisp vertical centering inside buttons and badges. */
	public float capHeight(float size) {
		ensureLoaded();
		return this.capHeight * size;
	}

	public float lineHeight(float size) {
		ensureLoaded();
		return this.lineHeight * size;
	}

	public String truncate(String text, float size, float maxWidth) {
		if (text == null || text.isEmpty() || width(text, size) <= maxWidth) {
			return text == null ? "" : text;
		}
		String ellipsis = "..";
		float ellW = width(ellipsis, size);
		StringBuilder sb = new StringBuilder();
		float cur = 0f;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			Glyph g = this.glyphs.get((int) c);
			float adv = (g != null ? g.advance : 0.4f) * size;
			if (cur + adv + ellW > maxWidth) {
				break;
			}
			sb.append(c);
			cur += adv;
		}
		return sb.append(ellipsis).toString();
	}

	public void draw(GuiGraphicsExtractor graphics, String text, float x, float y, float size, int argb) {
		drawGradient(graphics, text, x, y, size, argb, argb);
	}

	public void drawCentered(GuiGraphicsExtractor graphics, String text, float centerX, float topY, float size, int argb) {
		float w = width(text, size);
		draw(graphics, text, centerX - w * 0.5f, topY, size, argb);
	}

	public void drawCenteredXY(GuiGraphicsExtractor graphics, String text, float centerX, float centerY, float size, int argb) {
		float w = width(text, size);
		float h = capHeight(size);
		draw(graphics, text, centerX - w * 0.5f, centerY - h * 0.5f, size, argb);
	}

	public void drawRight(GuiGraphicsExtractor graphics, String text, float rightX, float topY, float size, int argb) {
		float w = width(text, size);
		draw(graphics, text, rightX - w, topY, size, argb);
	}

	/**
	 * Renders text clipped cleanly to {@code [clipLeft, clipRight]} with smooth alpha fade-to-zero
	 * on whichever side overflows (right edge when truncated, left edge while scrolling).
	 */
	public void drawClippedFade(
		GuiGraphicsExtractor graphics, String text,
		float x, float y, float size, int argb,
		float clipLeft, float clipRight, float fadeWidth
	) {
		if (text == null || text.isEmpty() || (argb >>> 24) == 0 || clipRight <= clipLeft) {
			return;
		}
		if (!ensureLoaded()) {
			return;
		}

		float totalW = width(text, size);
		float fw = Math.max(4f, Math.min(fadeWidth, (clipRight - clipLeft) * 0.35f));
		float leftFadeStrength = Math.clamp((clipLeft - x) / fw, 0f, 1f);
		float rightFadeStrength = Math.clamp(((x + totalW) - clipRight) / fw, 0f, 1f);

		Color4 base = Color4.ofArgb(argb);
		float baselineY = y + this.capHeight * size;
		float cursorX = x;
		int prev = -1;

		List<MsdfTextRenderState.GlyphQuad> quads = new ArrayList<>(text.length());
		for (int i = 0; i < text.length(); i++) {
			int cp = text.charAt(i);
			Glyph g = this.glyphs.get(cp);
			if (g == null) g = this.glyphs.get((int) '?');
			if (g == null) continue;

			if (prev >= 0) {
				Float kern = this.kerning.get((((long) prev) << 32) | (cp & 0xFFFFFFFFL));
				if (kern != null) cursorX += kern * size;
			}

			if (g.hasGeometry) {
				float gx0 = cursorX + g.planeLeft * size;
				float gy0 = baselineY + g.planeTop * size;
				float gx1 = cursorX + g.planeRight * size;
				float gy1 = baselineY + g.planeBottom * size;

				if (gx1 > clipLeft && gx0 < clipRight && gx1 > gx0) {
					float u0 = g.u0;
					float u1 = g.u1;
					float origW = gx1 - gx0;

					if (gx0 < clipLeft) {
						float cut = (clipLeft - gx0) / origW;
						u0 = u0 + (u1 - u0) * cut;
						gx0 = clipLeft;
					}
					if (gx1 > clipRight) {
						float cut = (gx1 - clipRight) / origW;
						u1 = u1 - (u1 - u0) * cut;
						gx1 = clipRight;
					}

					float a0 = 1.0f;
					float a1 = 1.0f;
					if (leftFadeStrength > 0.001f) {
						float t0 = Math.clamp((gx0 - clipLeft) / fw, 0f, 1f);
						float t1 = Math.clamp((gx1 - clipLeft) / fw, 0f, 1f);
						a0 = Math.min(a0, 1.0f - (1.0f - t0 * t0 * (3.0f - 2.0f * t0)) * leftFadeStrength);
						a1 = Math.min(a1, 1.0f - (1.0f - t1 * t1 * (3.0f - 2.0f * t1)) * leftFadeStrength);
					}
					if (rightFadeStrength > 0.001f) {
						float t0 = Math.clamp((clipRight - gx0) / fw, 0f, 1f);
						float t1 = Math.clamp((clipRight - gx1) / fw, 0f, 1f);
						a0 = Math.min(a0, 1.0f - (1.0f - t0 * t0 * (3.0f - 2.0f * t0)) * rightFadeStrength);
						a1 = Math.min(a1, 1.0f - (1.0f - t1 * t1 * (3.0f - 2.0f * t1)) * rightFadeStrength);
					}
					if (a0 > 0.004f || a1 > 0.004f) {
						quads.add(new MsdfTextRenderState.GlyphQuad(
							gx0, gy0, gx1, gy1,
							u0, g.v0, u1, g.v1,
							base.mulAlpha(a0).toArgb(),
							base.mulAlpha(a1).toArgb()
						));
					}
				}
			}

			cursorX += g.advance * size;
			prev = cp;
		}

		if (quads.isEmpty()) {
			return;
		}

		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		access.stormvisuals$submitElement(MsdfTextRenderState.create(
			StormRenderPipelines.MTSDF_TEXT,
			this.textureSetup,
			new Matrix3x2f(graphics.pose()),
			quads,
			scissor
		));
	}

	private static float computeEdgeAlpha(float px, float clipLeft, float clipRight, float fw, boolean fadeLeft, boolean fadeRight) {
		float a = 1.0f;
		if (fadeLeft) {
			a = Math.min(a, Math.clamp((px - clipLeft) / fw, 0f, 1f));
		}
		if (fadeRight) {
			a = Math.min(a, Math.clamp((clipRight - px) / fw, 0f, 1f));
		}
		return a * a * (3.0f - 2.0f * a);
	}

	public void drawGradient(GuiGraphicsExtractor graphics, String text, float x, float y, float size, int leftArgb, int rightArgb) {
		if (text == null || text.isEmpty() || ((leftArgb >>> 24) == 0 && (rightArgb >>> 24) == 0)) {
			return;
		}
		if (!ensureLoaded()) {
			return;
		}

		float totalW = Math.max(width(text, size), 1f);
		boolean hasGrad = leftArgb != rightArgb;
		Color4 cL = hasGrad ? Color4.ofArgb(leftArgb) : null;
		Color4 cR = hasGrad ? Color4.ofArgb(rightArgb) : null;

		// Top of cap letters aligns right at 'y'
		float baselineY = y + this.capHeight * size;
		float cursorX = x;
		int prev = -1;

		List<MsdfTextRenderState.GlyphQuad> quads = new ArrayList<>(text.length());
		for (int i = 0; i < text.length(); i++) {
			int cp = text.charAt(i);
			Glyph g = this.glyphs.get(cp);
			if (g == null) g = this.glyphs.get((int) '?');
			if (g == null) continue;

			if (prev >= 0) {
				Float kern = this.kerning.get((((long) prev) << 32) | (cp & 0xFFFFFFFFL));
				if (kern != null) cursorX += kern * size;
			}

			if (g.hasGeometry) {
				float gx0 = cursorX + g.planeLeft * size;
				float gy0 = baselineY + g.planeTop * size;
				float gx1 = cursorX + g.planeRight * size;
				float gy1 = baselineY + g.planeBottom * size;

				int colL = leftArgb;
				int colR = rightArgb;
				if (hasGrad) {
					float t0 = Math.clamp((gx0 - x) / totalW, 0f, 1f);
					float t1 = Math.clamp((gx1 - x) / totalW, 0f, 1f);
					colL = Color4.lerp(cL, cR, t0).toArgb();
					colR = Color4.lerp(cL, cR, t1).toArgb();
				}

				quads.add(new MsdfTextRenderState.GlyphQuad(gx0, gy0, gx1, gy1, g.u0, g.v0, g.u1, g.v1, colL, colR));
			}

			cursorX += g.advance * size;
			prev = cp;
		}

		if (quads.isEmpty()) {
			return;
		}

		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		access.stormvisuals$submitElement(MsdfTextRenderState.create(
			StormRenderPipelines.MTSDF_TEXT,
			this.textureSetup,
			new Matrix3x2f(graphics.pose()),
			quads,
			scissor
		));
	}

	public void close() {
		if (this.linearSampler != null) {
			this.linearSampler.close();
			this.linearSampler = null;
		}
		if (this.textureView != null && !this.textureView.isClosed()) {
			this.textureView.close();
			this.textureView = null;
		}
		if (this.texture != null && !this.texture.isClosed()) {
			this.texture.close();
			this.texture = null;
		}
		this.textureSetup = null;
		this.loaded = false;
	}
}
