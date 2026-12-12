package dev.stormvisuals.client.render.blur;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.mixin.RenderTargetAccessor;
import dev.stormvisuals.client.render.ClickGuiLayer;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.core.SdfShapeRenderState;
import dev.stormvisuals.client.render.core.ShapeDataAtlas;
import dev.stormvisuals.client.render.core.StormGuiGraphicsAccess;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Two-pass separable Gaussian blur at quarter resolution on each axis.
 * <p>
 * Runs only on frames where at least one rounded blur panel is submitted (zero cost otherwise).
 */
public final class GaussianBlurEngine {
	private static final GaussianBlurEngine INSTANCE = new GaussianBlurEngine();

	private int cachedW = 0;
	private int cachedH = 0;
	private boolean requestedThisFrame = false;

	private GpuTexture pingTex;
	private GpuTextureView pingView;
	private GpuTexture pongTex;
	private GpuTextureView pongView;
	private GpuSampler linearSampler;
	private GpuSampler nearestSampler;
	private TextureSetup compositeSetup;

	private GaussianBlurEngine() {
	}

	public static GaussianBlurEngine get() {
		return INSTANCE;
	}

	private boolean ensureBuffers(int fullWidth, int fullHeight) {
		int blurWidth = Math.max(1, fullWidth / 4);
		int blurHeight = Math.max(1, fullHeight / 4);

		TextureSetup atlasSetup = ShapeDataAtlas.getInstance().getTextureSetup();
		if (atlasSetup == null || atlasSetup.texure0() == null || atlasSetup.texure0().isClosed()) {
			return false;
		}

		if (this.pingTex != null && !this.pingTex.isClosed()
			&& this.pongTex != null && !this.pongTex.isClosed()
			&& this.cachedW == blurWidth && this.cachedH == blurHeight) {
			if (this.compositeSetup == null || this.compositeSetup.texure1() != atlasSetup.texure0()) {
				this.compositeSetup = TextureSetup.doubleTexture(
					this.pongView, this.linearSampler,
					atlasSetup.texure0(), atlasSetup.sampler0()
				);
			}
			return true;
		}
		releaseTextures();

		GpuDevice device = RenderSystem.getDevice();
		if (device == null) {
			return false;
		}
		int usage = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING;
		this.pingTex = device.createTexture(() -> "StormVisuals Blur Ping", usage, GpuFormat.RGBA8_UNORM, blurWidth, blurHeight, 1, 1);
		this.pingView = device.createTextureView(this.pingTex);
		this.pongTex = device.createTexture(() -> "StormVisuals Blur Pong", usage, GpuFormat.RGBA8_UNORM, blurWidth, blurHeight, 1, 1);
		this.pongView = device.createTextureView(this.pongTex);

		if (this.linearSampler == null) {
			this.linearSampler = device.createSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				FilterMode.LINEAR,
				FilterMode.LINEAR,
				1,
				OptionalDouble.empty()
			);
		}

		this.compositeSetup = TextureSetup.doubleTexture(
			this.pongView, this.linearSampler,
			atlasSetup.texure0(), atlasSetup.sampler0()
		);
		this.cachedW = blurWidth;
		this.cachedH = blurHeight;
		return true;
	}

	/**
	 * Submits an exact SDF-rounded Gaussian blur region into Minecraft 26.2's GUI render queue.
	 */
	public void submitRoundedBlur(
		GuiGraphicsExtractor graphics,
		float x, float y, float width, float height,
		float rTL, float rTR, float rBR, float rBL,
		Color4 tintColor,
		float alpha
	) {
		if (alpha <= 0.002f || width <= 0.5f || height <= 0.5f) {
			return;
		}
		RenderTarget mainTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (mainTarget == null || mainTarget.width <= 0 || mainTarget.height <= 0) {
			return;
		}
		if (!ensureBuffers(mainTarget.width, mainTarget.height)) {
			return;
		}

		float[] buf = new float[ShapeDataAtlas.FLOATS_PER_SHAPE];
		buf[0] = width;
		buf[1] = height;
		buf[4] = rTL;
		buf[5] = rTR;
		buf[6] = rBR;
		buf[7] = rBL;
		buf[8] = tintColor.r();
		buf[9] = tintColor.g();
		buf[10] = tintColor.b();
		buf[11] = tintColor.a();

		Minecraft mc = Minecraft.getInstance();
		boolean menuSmoke = mc.level == null && mc.gui != null
			&& (mc.gui.screen() instanceof dev.stormvisuals.client.gui.menu.StormMainMenuScreen
				|| mc.gui.screen() instanceof dev.stormvisuals.client.alt.AltManagerScreen);
		if (menuSmoke) {
			long loopNanos = 240_000_000_000L;
			float phase = (float) (Math.floorMod(System.nanoTime(), loopNanos) / (double) loopNanos);
			var window = mc.getWindow();
			float guiW = Math.max(1f, window.getGuiScaledWidth());
			float guiH = Math.max(1f, window.getGuiScaledHeight());
			buf[2] = 4.0f; // MENU_SMOKE_BLUR mode in rounded_blur.fsh
			buf[3] = phase;
			buf[12] = x / guiW;
			buf[13] = y / guiH;
			buf[14] = width / guiW;
			buf[15] = height / guiH;
		}

		int shapeIndex = ShapeDataAtlas.getInstance().appendShape(buf);
		if (shapeIndex < 0) {
			return;
		}
		// The menu shader samples the procedural smoke directly, without a world blur pass.
		if (!menuSmoke) this.requestedThisFrame = true;

		float pad = 1.5f;
		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		int alphaByte = Math.clamp(Math.round(alpha * 255f), 0, 255);

		access.stormvisuals$submitElement(new SdfShapeRenderState(
			StormRenderPipelines.ROUNDED_BLUR,
			this.compositeSetup,
			new Matrix3x2f(graphics.pose()),
			x - pad, y - pad, x + width + pad, y + height + pad,
			-pad, -pad, width + pad, height + pad,
			shapeIndex,
			alphaByte,
			scissor
		));
	}

	/**
	 * Submits a GPU SDF smooth-union (metaball) bridge between two nearby rounded rectangles,
	 * creating seamless liquid concave fillets with matching Gaussian blur or solid tint.
	 */
	public void submitMetaballBridge(
		GuiGraphicsExtractor graphics,
		float ax, float ay, float aw, float ah, float ra,
		float bx, float by, float bw, float bh, float rb,
		float smoothK,
		Color4 tintColor,
		float alpha,
		boolean useBlur
	) {
		if (alpha <= 0.002f || smoothK <= 0.25f || aw <= 0.5f || ah <= 0.5f || bw <= 0.5f || bh <= 0.5f) {
			return;
		}
		RenderTarget mainTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (mainTarget == null || mainTarget.width <= 0 || mainTarget.height <= 0) {
			return;
		}
		if (!ensureBuffers(mainTarget.width, mainTarget.height)) {
			return;
		}

		float minX = Math.min(ax, bx) - 2f;
		float minY = Math.min(ay, by) - 2f;
		float maxX = Math.max(ax + aw, bx + bw) + 2f;
		float maxY = Math.max(ay + ah, by + bh) + 2f;
		float quadW = maxX - minX;
		float quadH = maxY - minY;
		if (quadW <= 1f || quadH <= 1f) {
			return;
		}

		float[] buf = new float[ShapeDataAtlas.FLOATS_PER_SHAPE];
		// Slot 0: meta (quadW, quadH, mode: 2.0 blur / 3.0 solid, smoothK)
		buf[0] = quadW;
		buf[1] = quadH;
		buf[2] = useBlur ? 2.0f : 3.0f;
		buf[3] = smoothK;
		// Slot 1: Rect A (centerLocalX, centerLocalY, halfW, halfH)
		buf[4] = (ax + aw * 0.5f) - minX;
		buf[5] = (ay + ah * 0.5f) - minY;
		buf[6] = aw * 0.5f;
		buf[7] = ah * 0.5f;
		// Slot 2: tint
		buf[8] = tintColor.r();
		buf[9] = tintColor.g();
		buf[10] = tintColor.b();
		buf[11] = tintColor.a();
		// Slot 3: Rect B (centerLocalX, centerLocalY, halfW, halfH)
		buf[12] = (bx + bw * 0.5f) - minX;
		buf[13] = (by + bh * 0.5f) - minY;
		buf[14] = bw * 0.5f;
		buf[15] = bh * 0.5f;
		// Slot 4: radii (rA, rB)
		buf[16] = ra;
		buf[17] = rb;

		int shapeIndex = ShapeDataAtlas.getInstance().appendShape(buf);
		if (shapeIndex < 0) {
			return;
		}
		if (useBlur) {
			this.requestedThisFrame = true;
		}

		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		int alphaByte = Math.clamp(Math.round(alpha * 255f), 0, 255);

		access.stormvisuals$submitElement(new SdfShapeRenderState(
			StormRenderPipelines.ROUNDED_BLUR,
			this.compositeSetup,
			new Matrix3x2f(graphics.pose()),
			minX, minY, maxX, maxY,
			0f, 0f, quadW, quadH,
			shapeIndex,
			alphaByte,
			scissor
		));
	}

	/**
	 * Submits a pixel-crisp, GPU SDF-rounded textured quad (e.g. player skin face or 2D mob face)
	 * with true alpha-antialiased rounded corners.
	 */
	public void submitRoundedTexture(
		GuiGraphicsExtractor graphics,
		Identifier textureId,
		float x, float y, float width, float height,
		float radius,
		float u0, float v0, float u1, float v1,
		Color4 tintColor,
		float alpha
	) {
		if (alpha <= 0.002f || width <= 0.5f || height <= 0.5f || textureId == null) {
			return;
		}
		AbstractTexture tex = Minecraft.getInstance().getTextureManager().getTexture(textureId);
		if (tex == null || tex.getTextureView() == null) {
			return;
		}
		if (this.nearestSampler == null) {
			this.nearestSampler = RenderSystem.getDevice().createSampler(
				AddressMode.CLAMP_TO_EDGE,
				AddressMode.CLAMP_TO_EDGE,
				FilterMode.NEAREST,
				FilterMode.NEAREST,
				1,
				OptionalDouble.empty()
			);
		}

		float[] buf = new float[ShapeDataAtlas.FLOATS_PER_SHAPE];
		buf[0] = width;
		buf[1] = height;
		buf[2] = 1.0f; // ROUNDED_TEXTURE mode in rounded_blur.fsh
		buf[4] = radius;
		buf[5] = radius;
		buf[6] = radius;
		buf[7] = radius;
		buf[8] = tintColor.r();
		buf[9] = tintColor.g();
		buf[10] = tintColor.b();
		buf[11] = tintColor.a();
		buf[12] = u0;
		buf[13] = v0;
		buf[14] = u1;
		buf[15] = v1;

		TextureSetup atlasSetup = ShapeDataAtlas.getInstance().getTextureSetup();
		if (atlasSetup == null || atlasSetup.texure0() == null || atlasSetup.texure0().isClosed()) {
			return;
		}
		int shapeIndex = ShapeDataAtlas.getInstance().appendShape(buf);
		if (shapeIndex < 0) {
			return;
		}

		TextureSetup texSetup = TextureSetup.doubleTexture(
			tex.getTextureView(), this.nearestSampler,
			atlasSetup.texure0(), atlasSetup.sampler0()
		);

		float pad = 1.0f;
		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		int alphaByte = Math.clamp(Math.round(alpha * 255f), 0, 255);

		access.stormvisuals$submitElement(new SdfShapeRenderState(
			StormRenderPipelines.ROUNDED_BLUR,
			texSetup,
			new Matrix3x2f(graphics.pose()),
			x - pad, y - pad, x + width + pad, y + height + pad,
			-pad, -pad, width + pad, height + pad,
			shapeIndex,
			alphaByte,
			scissor
		));
	}

	/**
	 * Executes the blur passes immediately before {@code GuiRenderer.render()}.
	 */
	public void executeIfNeeded() {
		if (!this.requestedThisFrame) {
			ClickGuiLayer.renderPending();
			return;
		}
		RenderTarget mainTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (mainTarget == null) {
			return;
		}
		// HUD caching can redirect the getter to an empty UI target while drawing.
		GpuTextureView worldView = null;
		if (mainTarget instanceof RenderTargetAccessor accessor) {
			worldView = accessor.stormvisuals$getColorTextureView();
		}
		if (worldView == null) {
			worldView = mainTarget.getColorTextureView();
		}
		if (worldView == null || worldView.isClosed()) {
			return;
		}
		if (!ensureBuffers(mainTarget.width, mainTarget.height)) {
			return;
		}

		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();

		runBlurPass(encoder, "StormBlur Horizontal", StormRenderPipelines.GAUSSIAN_BLUR_H, worldView, this.pingView);
		runBlurPass(encoder, "StormBlur Vertical", StormRenderPipelines.GAUSSIAN_BLUR_V, this.pingView, this.pongView);
		ClickGuiLayer.renderPending();
	}

	private void runBlurPass(
		CommandEncoder encoder,
		String label,
		RenderPipeline pipeline,
		GpuTextureView sourceView,
		GpuTextureView destView
	) {
		try (RenderPass pass = encoder.createRenderPass(() -> label, destView, Optional.empty())) {
			pass.setPipeline(pipeline);
			pass.bindTexture("Sampler0", sourceView, this.linearSampler);
			pass.draw(3, 1, 0, 0);
		}
	}

	public void resetFrame() {
		this.requestedThisFrame = false;
	}

	private void releaseTextures() {
		if (this.pingView != null && !this.pingView.isClosed()) this.pingView.close();
		if (this.pingTex != null && !this.pingTex.isClosed()) this.pingTex.close();
		if (this.pongView != null && !this.pongView.isClosed()) this.pongView.close();
		if (this.pongTex != null && !this.pongTex.isClosed()) this.pongTex.close();
		this.pingView = null;
		this.pingTex = null;
		this.pongView = null;
		this.pongTex = null;
		this.compositeSetup = null;
	}

	public void close() {
		ClickGuiLayer.close();
		releaseTextures();
		if (this.linearSampler != null) {
			this.linearSampler.close();
			this.linearSampler = null;
		}
		if (this.nearestSampler != null) {
			this.nearestSampler.close();
			this.nearestSampler = null;
		}
		this.cachedW = 0;
		this.cachedH = 0;
		this.requestedThisFrame = false;
	}
}
