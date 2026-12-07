package dev.stormvisuals.client.render.atmosphere;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.render.Color4;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Main world-space Atmosphere renderer executing inside Minecraft 26.2's Blaze3D pipeline right after
 * {@code LevelRenderer.render} (with intact hardware Reverse-Z depth buffer and live scene color copy):
 * <ol>
 *     <li>Copies main scene color texture for real-time puddle reflections, refractions, and wet darkening</li>
 *     <li>Renders VoxelShape-accurate puddles, ripples, reflections, specular glints &amp; vertical wall streams</li>
 *     <li>Renders volumetric 3D slanted rain streaks, ground impact splash rings, and overhang drips</li>
 * </ol>
 */
public final class AtmosphereRenderer {
	private static final int UBO_SIZE = 192;

	private static final AtmosphereSurfaceMesh SURFACE_MESH = new AtmosphereSurfaceMesh();
	private static final AtmosphereRainSystem RAIN_SYSTEM = new AtmosphereRainSystem();

	private static GpuTexture trackedSourceColor = null;
	private static GpuTexture sceneCopyTexture = null;
	private static GpuTextureView sceneCopyView = null;

	private static long lastFrameNanos = 0L;
	private static float fadeAnim = 0f;
	private static float rainAnim = 0f;
	private static ClientLevel lastLevel = null;

	private AtmosphereRenderer() {
	}

	public static void tickSafe(Minecraft mc) {
		dev.stormvisuals.client.hotswap.SafeRenderGuard.run("AtmosphereTick", () -> tick(mc));
	}

	public static void renderWorldSafe(GameRenderer renderer) {
		dev.stormvisuals.client.hotswap.SafeRenderGuard.run("Atmosphere", () -> renderWorld(renderer));
	}

	public static void tick(Minecraft mc) {
		AtmosphereEngine.tick(mc);
	}

	public static void reset() {
		AtmosphereEngine.reset();
	}

	public static void close() {
		AtmosphereEngine.close();
		SURFACE_MESH.releaseGpu();
		RAIN_SYSTEM.releaseGpu();
		releaseSceneCopy();
	}

	public static void renderWorld(GameRenderer renderer) {
		AtmosphereEngine.renderWorld(renderer);
	}

	private static void ensureSceneCopy(GpuTexture colorTex, int width, int height) {
		if (trackedSourceColor == colorTex && sceneCopyTexture != null && !sceneCopyTexture.isClosed()) {
			return;
		}
		releaseSceneCopy();
		var device = RenderSystem.getDevice();
		sceneCopyTexture = device.createTexture(
			"StormVisuals Atmosphere Scene Copy",
			GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
			colorTex.getFormat(),
			width, height, 1, 1
		);
		sceneCopyView = device.createTextureView(sceneCopyTexture);
		trackedSourceColor = colorTex;
	}

	private static void releaseSceneCopy() {
		if (sceneCopyView != null) {
			sceneCopyView.close();
			sceneCopyView = null;
		}
		if (sceneCopyTexture != null) {
			sceneCopyTexture.close();
			sceneCopyTexture = null;
		}
		trackedSourceColor = null;
	}
}
