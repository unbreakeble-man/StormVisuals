package dev.stormvisuals.client.render.icon;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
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
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * High-DPI PNG icon with full premultiplied-alpha gamma-aware mipmap pyramid
 * and hardware trilinear + anisotropic filtering.
 */
public final class PngIcon {
	@Nullable
	private final Identifier resourceId;
	@Nullable
	private final Path externalPath;
	private final String debugName;

	private int width = 0;
	private int height = 0;
	private boolean loaded = false;
	private boolean failed = false;

	private GpuTexture texture;
	private GpuTextureView textureView;
	private TextureSetup textureSetup;

	PngIcon(Identifier resourceId) {
		this.resourceId = resourceId;
		this.externalPath = null;
		this.debugName = resourceId.toString();
	}

	PngIcon(Path externalPath) {
		this.resourceId = null;
		this.externalPath = externalPath;
		this.debugName = externalPath.getFileName().toString();
	}

	public int getWidth() {
		ensureLoaded();
		return this.width;
	}

	public int getHeight() {
		ensureLoaded();
		return this.height;
	}

	public boolean ensureLoaded() {
		if (this.loaded && this.texture != null && !this.texture.isClosed()) {
			return true;
		}
		if (this.failed) {
			return false;
		}
		try {
			NativeImage image = openImage();
			if (image == null) {
				return false;
			}
			try {
				uploadWithMipmaps(image);
			} finally {
				image.close();
			}
			this.loaded = true;
			return true;
		} catch (Exception e) {
			this.failed = true;
			StormVisualsClient.LOGGER.error("Failed to load PNG icon {}", this.debugName, e);
			return false;
		}
	}

	/**
	 * Atomically hot-reloads this icon directly from a PNG file on disk.
	 * Keeps the previous GPU texture alive if the new file is unreadable or corrupt.
	 */
	public boolean reloadFromFile(Path file) {
		if (file == null || !Files.isRegularFile(file)) {
			return false;
		}
		GpuTexture oldTex = this.texture;
		GpuTextureView oldView = this.textureView;
		TextureSetup oldSetup = this.textureSetup;
		int oldW = this.width;
		int oldH = this.height;
		boolean oldLoaded = this.loaded;

		try (InputStream in = Files.newInputStream(file);
			 NativeImage img = NativeImage.read(in)) {
			uploadWithMipmaps(img);
			this.loaded = true;
			this.failed = false;
			if (oldView != null && !oldView.isClosed()) oldView.close();
			if (oldTex != null && !oldTex.isClosed()) oldTex.close();
			return true;
		} catch (Throwable t) {
			this.texture = oldTex;
			this.textureView = oldView;
			this.textureSetup = oldSetup;
			this.width = oldW;
			this.height = oldH;
			this.loaded = oldLoaded;
			StormVisualsClient.LOGGER.warn("[HotSwap] Failed reloading icon {}: {}", file.getFileName(), t.getMessage());
			return false;
		}
	}

	@Nullable
	private NativeImage openImage() throws Exception {
		if (this.resourceId != null) {
			var rm = Minecraft.getInstance() != null ? Minecraft.getInstance().getResourceManager() : null;
			if (rm != null) {
				Optional<Resource> res = rm.getResource(this.resourceId);
				if (res.isPresent()) {
					try (InputStream in = res.get().open()) {
						return NativeImage.read(in);
					}
				}
			}
			// Early splash fallback directly from mod classpath before resource reload finishes
			String cpPath = "/assets/" + this.resourceId.getNamespace() + "/" + this.resourceId.getPath();
			try (InputStream in = StormVisualsClient.class.getResourceAsStream(cpPath)) {
				if (in != null) {
					return NativeImage.read(in);
				}
			}
			return null;
		}
		if (this.externalPath != null && Files.isRegularFile(this.externalPath)) {
			try (InputStream in = Files.newInputStream(this.externalPath)) {
				return NativeImage.read(in);
			}
		}
		return null;
	}

	/**
	 * Builds a full gamma-aware premultiplied-alpha mipmap pyramid so downscaled PNG icons
	 * (e.g. 128x128 -> 11x11) render with zero aliasing, zero shimmer, and zero dark halos.
	 */
	private void uploadWithMipmaps(NativeImage src) {
		this.width = src.getWidth();
		this.height = src.getHeight();
		int maxDim = Math.max(this.width, this.height);
		int mipLevels = 1 + (31 - Integer.numberOfLeadingZeros(Math.max(1, maxDim)));

		GpuDevice device = RenderSystem.getDevice();
		this.texture = device.createTexture(
			() -> "StormVisuals PNG Icon " + this.debugName,
			GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
			GpuFormat.RGBA8_UNORM,
			this.width,
			this.height,
			1,
			mipLevels
		);

		CommandEncoder encoder = device.createCommandEncoder();

		// Extract level 0 as linear-space RGBA floats (premultiplied RGB + straight alpha)
		int curW = this.width;
		int curH = this.height;
		float[] curLinear = new float[curW * curH * 4];
		ByteBuffer uploadBuf = MemoryUtil.memAlloc(curW * curH * 4);

		try {
			for (int y = 0; y < curH; y++) {
				for (int x = 0; x < curW; x++) {
					int argb = src.getPixel(x, y);
					int a = (argb >>> 24) & 0xFF;
					int r = (argb >>> 16) & 0xFF;
					int g = (argb >>> 8) & 0xFF;
					int b = argb & 0xFF;

					int idx = (y * curW + x) * 4;
					float af = a / 255.0f;
					curLinear[idx] = srgbToLinear(r / 255.0f) * af;
					curLinear[idx + 1] = srgbToLinear(g / 255.0f) * af;
					curLinear[idx + 2] = srgbToLinear(b / 255.0f) * af;
					curLinear[idx + 3] = af;

					uploadBuf.put((byte) r);
					uploadBuf.put((byte) g);
					uploadBuf.put((byte) b);
					uploadBuf.put((byte) a);
				}
			}
			uploadBuf.flip();
			encoder.writeToTexture(this.texture, uploadBuf, 0, 0, 0, 0, curW, curH);

			// Generate & upload every subsequent mip level
			for (int mip = 1; mip < mipLevels; mip++) {
				int nextW = Math.max(1, curW >> 1);
				int nextH = Math.max(1, curH >> 1);
				float[] nextLinear = new float[nextW * nextH * 4];
				uploadBuf.clear();

				for (int ny = 0; ny < nextH; ny++) {
					int sy0 = Math.min(curH - 1, ny * 2);
					int sy1 = Math.min(curH - 1, sy0 + 1);
					for (int nx = 0; nx < nextW; nx++) {
						int sx0 = Math.min(curW - 1, nx * 2);
						int sx1 = Math.min(curW - 1, sx0 + 1);

						int i00 = (sy0 * curW + sx0) * 4;
						int i10 = (sy0 * curW + sx1) * 4;
						int i01 = (sy1 * curW + sx0) * 4;
						int i11 = (sy1 * curW + sx1) * 4;

						float pr = 0.25f * (curLinear[i00] + curLinear[i10] + curLinear[i01] + curLinear[i11]);
						float pg = 0.25f * (curLinear[i00 + 1] + curLinear[i10 + 1] + curLinear[i01 + 1] + curLinear[i11 + 1]);
						float pb = 0.25f * (curLinear[i00 + 2] + curLinear[i10 + 2] + curLinear[i01 + 2] + curLinear[i11 + 2]);
						float pa = 0.25f * (curLinear[i00 + 3] + curLinear[i10 + 3] + curLinear[i01 + 3] + curLinear[i11 + 3]);

						int outIdx = (ny * nextW + nx) * 4;
						nextLinear[outIdx] = pr;
						nextLinear[outIdx + 1] = pg;
						nextLinear[outIdx + 2] = pb;
						nextLinear[outIdx + 3] = pa;

						// Un-premultiply safely so edges stay pure & bright without dark fringes
						float ur, ug, ub;
						if (pa > 1e-4f) {
							ur = linearToSrgb(Math.clamp(pr / pa, 0f, 1f));
							ug = linearToSrgb(Math.clamp(pg / pa, 0f, 1f));
							ub = linearToSrgb(Math.clamp(pb / pa, 0f, 1f));
						} else {
							ur = ug = ub = 1.0f;
						}

						uploadBuf.put((byte) Math.clamp(Math.round(ur * 255f), 0, 255));
						uploadBuf.put((byte) Math.clamp(Math.round(ug * 255f), 0, 255));
						uploadBuf.put((byte) Math.clamp(Math.round(ub * 255f), 0, 255));
						uploadBuf.put((byte) Math.clamp(Math.round(Math.clamp(pa, 0f, 1f) * 255f), 0, 255));
					}
				}
				uploadBuf.flip();
				encoder.writeToTexture(this.texture, uploadBuf, mip, 0, 0, 0, nextW, nextH);

				curW = nextW;
				curH = nextH;
				curLinear = nextLinear;
			}
		} finally {
			MemoryUtil.memFree(uploadBuf);
		}

		this.textureView = device.createTextureView(this.texture);
		GpuSampler sampler = IconManager.get().getHighQualitySampler();
		this.textureSetup = TextureSetup.singleTexture(this.textureView, sampler);
	}

	private static float srgbToLinear(float c) {
		return c <= 0.04045f ? c / 12.92f : (float) Math.pow((c + 0.055) / 1.055, 2.4);
	}

	private static float linearToSrgb(float c) {
		return c <= 0.0031308f ? c * 12.92f : (float) (1.055 * Math.pow(c, 1.0 / 2.4) - 0.055);
	}

	// ---------- Drawing API ----------

	public void draw(GuiGraphicsExtractor graphics, float x, float y, float size, int argb) {
		draw(graphics, x, y, size, size, argb);
	}

	public void draw(GuiGraphicsExtractor graphics, float x, float y, float size, Color4 color) {
		draw(graphics, x, y, size, size, color.toArgb());
	}

	public void draw(GuiGraphicsExtractor graphics, float x, float y, float width, float height, int argb) {
		drawGradient(graphics, x, y, width, height, argb, argb, argb, argb);
	}

	public void drawCentered(GuiGraphicsExtractor graphics, float centerX, float centerY, float size, int argb) {
		draw(graphics, centerX - size * 0.5f, centerY - size * 0.5f, size, size, argb);
	}

	public void drawCentered(GuiGraphicsExtractor graphics, float centerX, float centerY, float size, Color4 color) {
		drawCentered(graphics, centerX, centerY, size, color.toArgb());
	}

	public void drawCenteredGradient(
		GuiGraphicsExtractor graphics, float centerX, float centerY, float size,
		Color4 colTL, Color4 colTR, Color4 colBR, Color4 colBL
	) {
		drawGradient(
			graphics,
			centerX - size * 0.5f, centerY - size * 0.5f, size, size,
			colTL.toArgb(), colTR.toArgb(), colBR.toArgb(), colBL.toArgb()
		);
	}

	public void drawGradient(
		GuiGraphicsExtractor graphics, float x, float y, float width, float height,
		int colTL, int colTR, int colBR, int colBL
	) {
		if (((colTL >>> 24) | (colTR >>> 24) | (colBR >>> 24) | (colBL >>> 24)) == 0) {
			return;
		}
		if (!ensureLoaded()) {
			return;
		}
		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		access.stormvisuals$submitElement(PngIconRenderState.axisAligned(
			StormRenderPipelines.PNG_ICON,
			this.textureSetup,
			new Matrix3x2f(graphics.pose()),
			x, y, width, height,
			colTL, colTR, colBR, colBL,
			scissor
		));
	}

	public void drawRotated(GuiGraphicsExtractor graphics, float centerX, float centerY, float size, float angleDeg, int argb) {
		if ((argb >>> 24) == 0 || !ensureLoaded()) {
			return;
		}
		float half = size * 0.5f;
		float rad = (float) Math.toRadians(angleDeg);
		float cos = (float) Math.cos(rad);
		float sin = (float) Math.sin(rad);

		float x0 = centerX + (-half * cos - (-half) * sin);
		float y0 = centerY + (-half * sin + (-half) * cos);
		float x1 = centerX + (-half * cos - half * sin);
		float y1 = centerY + (-half * sin + half * cos);
		float x2 = centerX + (half * cos - half * sin);
		float y2 = centerY + (half * sin + half * cos);
		float x3 = centerX + (half * cos - (-half) * sin);
		float y3 = centerY + (half * sin + (-half) * cos);

		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		access.stormvisuals$submitElement(PngIconRenderState.create(
			StormRenderPipelines.PNG_ICON,
			this.textureSetup,
			new Matrix3x2f(graphics.pose()),
			x0, y0, x1, y1, x2, y2, x3, y3,
			argb, argb, argb, argb,
			scissor
		));
	}

	void close() {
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
