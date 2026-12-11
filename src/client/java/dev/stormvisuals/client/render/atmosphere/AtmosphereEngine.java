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
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Unified Atmosphere v2 world rendering engine:
 * <ol>
 *     <li><b>Sky Pass</b>: hardware depth-tested ({@code z=0.0, EQUAL}) stormy cloud dome / winter sky</li>
 *     <li><b>Ground Pass</b>: smooth puddles + reflections + ripples + wet footprints (Rain) OR 3D trampleable snowdrifts + carved boot trails (Snow)</li>
 *     <li><b>Particles Pass</b>: bold volumetric 3D rain streaks + splashes OR swirling crystalline snowflakes + boot puffs</li>
 *     <li><b>Mood Pass</b>: subtle full-scene atmospheric storm/winter tint &amp; vignette</li>
 * </ol>
 */
public final class AtmosphereEngine {
	private static final int UBO_SIZE = 272;

	private static final AtmosphereGroundMesh GROUND_MESH = new AtmosphereGroundMesh();
	private static final AtmosphereWeatherParticles PARTICLES = new AtmosphereWeatherParticles();
	private static final AtmosphereTrails TRAILS = new AtmosphereTrails();

	private static final Matrix4f INV_VIEW_ROT = new Matrix4f();

	private static GpuTexture trackedSourceColor = null;
	private static GpuTexture sceneCopyTexture = null;
	private static GpuTextureView sceneCopyView = null;

	private static long lastFrameNanos = 0L;
	private static float fadeAnim = 0f;
	private static float skyMoodAnim = 0f;
	private static boolean lastSnowMode = false;
	private static ClientLevel lastLevel = null;

	private AtmosphereEngine() {
	}

	public static void tick(Minecraft mc) {
		if (mc == null || mc.level == null || mc.player == null) {
			reset();
			return;
		}
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			GROUND_MESH.invalidate();
			PARTICLES.reset();
			TRAILS.reset();
		}
		GROUND_MESH.onClientTick();
	}

	public static void reset() {
		lastLevel = null;
		fadeAnim = 0f;
		skyMoodAnim = 0f;
		lastFrameNanos = 0L;
		GROUND_MESH.reset();
		PARTICLES.reset();
		TRAILS.reset();
		releaseSceneCopy();
	}

	public static void close() {
		GROUND_MESH.releaseGpu();
		PARTICLES.releaseGpu();
		releaseSceneCopy();
	}

	public static void renderWorld(GameRenderer renderer) {
		Minecraft mc = Minecraft.getInstance();
		ClientLevel level = mc.level;
		if (level == null || mc.player == null) {
			return;
		}

		AtmosphereConfig cfg = AtmosphereConfig.get();
		boolean enabled = cfg.module.isEnabled();
		boolean snowMode = cfg.isSnow();

		if (snowMode != lastSnowMode) {
			lastSnowMode = snowMode;
			TRAILS.reset();
			GROUND_MESH.invalidate();
		}

		long now = System.nanoTime();
		float dt = lastFrameNanos == 0L
			? (1.0f / 60.0f)
			: Math.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		lastFrameNanos = now;

		float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		float targetActivity = 0f;
		if (enabled) {
			if (cfg.trigger.is("In Weather")) {
				targetActivity = Math.clamp(level.getRainLevel(pt), 0f, 1f);
			} else {
				targetActivity = 1.0f;
			}
		}

		fadeAnim = AnimUtil.damp(fadeAnim, targetActivity, targetActivity > fadeAnim ? 3.8f : 5.2f, dt);
		skyMoodAnim = AnimUtil.damp(skyMoodAnim, (cfg.skyAtmosphere.get() ? targetActivity : 0f), 3.2f, dt);

		if (!AtmosphereV2Pipelines.ensureReady()) {
			return;
		}
		if (fadeAnim <= 0.005f) {
			return;
		}

		LevelRenderState levelState = renderer.gameRenderState().levelRenderState;
		if (levelState == null) {
			return;
		}
		CameraRenderState camera = levelState.cameraRenderState;
		if (camera == null || !camera.initialized || camera.isPanoramicMode) {
			return;
		}
		if (camera.fogType == FogType.WATER || camera.fogType == FogType.LAVA) {
			return;
		}

		RenderTarget target = renderer.mainRenderTarget();
		if (target == null) {
			return;
		}
		GpuTexture colorTex = target.getColorTexture();
		GpuTextureView colorView = target.getColorTextureView();
		GpuTextureView depthView = target.getDepthTextureView();
		if (colorTex == null || colorView == null || depthView == null
			|| colorTex.isClosed() || colorView.isClosed() || depthView.isClosed()) {
			return;
		}

		GpuBufferSlice projBuf = RenderSystem.getProjectionMatrixBuffer();
		if (projBuf == null) {
			return;
		}

		RenderPipeline skyPipe = AtmosphereV2Pipelines.SKY;
		RenderPipeline moodPipe = AtmosphereV2Pipelines.MOOD;
		RenderPipeline groundPipe = AtmosphereV2Pipelines.GROUND;
		RenderPipeline partPipe = AtmosphereV2Pipelines.PARTICLES;

		Vec3 camPos = camera.pos;
		int radius = Math.clamp(Math.round(cfg.radius.get()), 8, 24);
		boolean doGround = cfg.groundEffect.get() && groundPipe != null;
		boolean doFootprints = cfg.footprints.get();

		// 1. Update fast top-only VoxelShape ground mesh & heightmap cache
		GROUND_MESH.ensureUpToDate(level, camPos.x, camPos.y, camPos.z, radius, snowMode);

		// 2. Track player footsteps & jump landings (with water splash / snow puff kick feedback!)
		final boolean snowSnap = snowMode;
		TRAILS.update(mc.player, dt, snowSnap, doFootprints && doGround, (kx, ky, kz, heavy) ->
			PARTICLES.spawnFootKick(kx, ky, kz, snowSnap, heavy, GROUND_MESH)
		);

		float time = (now % 1_000_000_000_000L) / 1_000_000_000.0f;
		float windStrength = cfg.wind.get();
		float windAngle = 0.52f + 0.25f * (float) Math.sin(time * 0.065f);
		float windX = (float) Math.cos(windAngle) * windStrength;
		float windZ = (float) Math.sin(windAngle) * windStrength;

		// Sky, sun/moon & fog info from LevelRenderState
		SkyRenderState sky = levelState.skyRenderState;
		float skyR = 0.40f, skyG = 0.48f, skyB = 0.60f;
		float sunAngle = 0.45f;
		if (sky != null) {
			int sc = sky.skyColor;
			skyR = ((sc >> 16) & 0xFF) / 255.0f;
			skyG = ((sc >> 8) & 0xFF) / 255.0f;
			skyB = (sc & 0xFF) / 255.0f;
			sunAngle = sky.sunAngle;
		}
		if (snowMode) {
			skyR = skyR * 0.55f + 0.34f;
			skyG = skyG * 0.58f + 0.36f;
			skyB = skyB * 0.62f + 0.38f;
		} else {
			skyR = skyR * 0.65f + 0.14f;
			skyG = skyG * 0.68f + 0.17f;
			skyB = skyB * 0.74f + 0.21f;
		}

		float rawSunY = (float) Math.cos(sunAngle);
		float rawSunX = -(float) Math.sin(sunAngle);
		float dayFactor = Math.clamp((rawSunY + 0.18f) / 0.52f, 0.0f, 1.0f);
		Vector3f keyDir = new Vector3f();
		if (rawSunY >= 0.08f) {
			keyDir.set(rawSunX, Math.max(rawSunY, 0.24f), 0.24f).normalize();
		} else {
			keyDir.set(-rawSunX, Math.max(Math.abs(rawSunY), 0.32f), -0.24f).normalize();
		}
		float sunIntensity = 0.50f + 0.50f * dayFactor;

		float fogR = skyR, fogG = skyG, fogB = skyB, fogEnd = 96f;
		if (camera.fogData != null && camera.fogData.color != null) {
			fogR = camera.fogData.color.x;
			fogG = camera.fogData.color.y;
			fogB = camera.fogData.color.z;
			fogEnd = Math.max(camera.fogData.environmentalEnd, 16f);
		}
		if (skyMoodAnim > 0.01f) {
			float mr = snowMode ? (0.14f + 0.62f * dayFactor) : (0.09f + 0.28f * dayFactor);
			float mg = snowMode ? (0.18f + 0.64f * dayFactor) : (0.11f + 0.32f * dayFactor);
			float mb = snowMode ? (0.25f + 0.64f * dayFactor) : (0.15f + 0.38f * dayFactor);
			fogR = fogR + (mr - fogR) * (0.55f * skyMoodAnim);
			fogG = fogG + (mg - fogG) * (0.55f * skyMoodAnim);
			fogB = fogB + (mb - fogB) * (0.55f * skyMoodAnim);
		}

		Color4 weatherTint = cfg.accentColor.getColor();
		float intensity = cfg.intensity.get();

		var device = RenderSystem.getDevice();
		CommandEncoder encoder = device.createCommandEncoder();
		int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();

		// Upload Trails UBO (2048 bytes)
		int trailCount;
		GpuBufferSlice trailsSlice;
		try (var mapped = encoder.transientMemory().allocateGpuMapped(AtmosphereTrails.UBO_SIZE, align, GpuBuffer.USAGE_UNIFORM)) {
			trailCount = TRAILS.writeToUbo(mapped.data(), GROUND_MESH.getOriginX(), GROUND_MESH.getOriginY(), GROUND_MESH.getOriginZ());
			trailsSlice = mapped.slice();
		}

		// Inverse of orthonormal ViewRotMat is its transpose
		INV_VIEW_ROT.set(camera.viewRotationMatrix).transpose();
		float invProjX = Math.abs(camera.projectionMatrix.m00()) > 1e-5f ? (1.0f / camera.projectionMatrix.m00()) : 1.0f;
		float invProjY = Math.abs(camera.projectionMatrix.m11()) > 1e-5f ? (1.0f / camera.projectionMatrix.m11()) : 1.0f;

		float oxMinusCam = (float) (GROUND_MESH.getOriginX() - camPos.x);
		float oyMinusCam = (float) (GROUND_MESH.getOriginY() - camPos.y);
		float ozMinusCam = (float) (GROUND_MESH.getOriginZ() - camPos.z);
		float oxMod = Math.floorMod(GROUND_MESH.getOriginX(), 4096);
		float oyMod = Math.floorMod(GROUND_MESH.getOriginY(), 4096);
		float ozMod = Math.floorMod(GROUND_MESH.getOriginZ(), 4096);

		// Upload Atmosphere UBO (272 bytes)
		GpuBufferSlice uboSlice;
		try (var mapped = encoder.transientMemory().allocateGpuMapped(UBO_SIZE, align, GpuBuffer.USAGE_UNIFORM)) {
			ByteBuffer buf = mapped.data();
			camera.viewRotationMatrix.get(0, buf);
			INV_VIEW_ROT.get(64, buf);
			// OriginMinusCam (128)
			buf.putFloat(128, oxMinusCam);
			buf.putFloat(132, oyMinusCam);
			buf.putFloat(136, ozMinusCam);
			buf.putFloat(140, time);
			// OriginMod (144)
			buf.putFloat(144, oxMod);
			buf.putFloat(148, oyMod);
			buf.putFloat(152, ozMod);
			buf.putFloat(156, Math.clamp(intensity * 0.85f, 0.2f, 2.2f));
			// Params0 (160)
			buf.putFloat(160, cfg.coverage.get());
			buf.putFloat(164, cfg.reflections.get());
			buf.putFloat(168, windX);
			buf.putFloat(172, windZ);
			// Params1 (176)
			buf.putFloat(176, cfg.ripples.get() ? 1.0f : 0.0f);
			buf.putFloat(180, (float) radius);
			buf.putFloat(184, snowMode ? 1.0f : 0.0f);
			buf.putFloat(188, sunIntensity);
			// SkyColor (192)
			buf.putFloat(192, skyR);
			buf.putFloat(196, skyG);
			buf.putFloat(200, skyB);
			buf.putFloat(204, skyMoodAnim);
			// SunDir (208)
			buf.putFloat(208, keyDir.x);
			buf.putFloat(212, keyDir.y);
			buf.putFloat(216, keyDir.z);
			buf.putFloat(220, dayFactor);
			// WeatherTint (224)
			buf.putFloat(224, weatherTint.r());
			buf.putFloat(228, weatherTint.g());
			buf.putFloat(232, weatherTint.b());
			buf.putFloat(236, fadeAnim);
			// FogColor (240)
			buf.putFloat(240, fogR);
			buf.putFloat(244, fogG);
			buf.putFloat(248, fogB);
			buf.putFloat(252, fogEnd);
			// ProjInfo (256)
			buf.putFloat(256, invProjX);
			buf.putFloat(260, invProjY);
			buf.putFloat(264, (float) trailCount);
			buf.putFloat(268, doFootprints ? 1.0f : 0.0f);
			uboSlice = mapped.slice();
		}

		// =====================================================================
		// PASS 1: STORM / WINTER 3D SKY DOME (draws strictly on sky pixels z==0!)
		// =====================================================================
		if (skyMoodAnim > 0.01f && skyPipe != null) {
			try (RenderPass pass = encoder.createRenderPass(
				() -> "StormVisuals Atmosphere Sky",
				colorView, Optional.empty(),
				depthView, OptionalDouble.empty()
			)) {
				pass.setPipeline(skyPipe);
				pass.setUniform("Atmosphere", uboSlice);
				pass.draw(3, 1, 0, 0);
			}
		}

		// =====================================================================
		// PASS 2: GROUND LAYER (Puddles + Reflections + Footprints OR 3D Snowdrifts!)
		// =====================================================================
		if (doGround && GROUND_MESH.getVertexCount() > 0 && (colorTex.usage() & GpuTexture.USAGE_COPY_SRC) != 0) {
			GpuBuffer groundVb = GROUND_MESH.syncGpuBuffer(encoder);
			if (groundVb != null) {
				ensureSceneCopy(colorTex, target.width, target.height);
				encoder.copyTextureToTexture(colorTex, sceneCopyTexture, 0, 0, 0, 0, 0, target.width, target.height);

				long vbBytes = (long) GROUND_MESH.getVertexCount() * AtmosphereGroundMesh.BYTES_PER_VERTEX;
				try (RenderPass pass = encoder.createRenderPass(
					() -> "StormVisuals Atmosphere Ground",
					colorView, Optional.empty(),
					depthView, OptionalDouble.empty()
				)) {
					pass.setPipeline(groundPipe);
					pass.setUniform("Projection", projBuf);
					pass.bindTexture("Sampler0", sceneCopyView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
					pass.setUniform("Atmosphere", uboSlice);
					pass.setUniform("Trails", trailsSlice);
					pass.setVertexBuffer(0, groundVb.slice(0L, vbBytes));
					pass.draw(GROUND_MESH.getVertexCount(), 1, 0, 0);
				}
			}
		}

		// =====================================================================
		// PASS 3: VOLUMETRIC 3D RAIN STREAKS & SPLASHES OR SWIRLING SNOWFLAKES
		// =====================================================================
		if (partPipe != null) {
			PARTICLES.updateAndBuild(
				camPos.x, camPos.y, camPos.z, camera.orientation,
				dt, time, (float) radius,
				snowMode, intensity, windX, windZ,
				cfg.ripples.get(), dayFactor, weatherTint, fadeAnim,
				GROUND_MESH
			);
			int pVerts = PARTICLES.getVertexCount();
			if (pVerts > 0) {
				GpuBuffer partVb = PARTICLES.uploadToGpu(encoder);
				if (partVb != null) {
					long vbBytes = (long) pVerts * AtmosphereWeatherParticles.BYTES_PER_VERTEX;
					try (RenderPass pass = encoder.createRenderPass(
						() -> "StormVisuals Atmosphere Particles",
						colorView, Optional.empty(),
						depthView, OptionalDouble.empty()
					)) {
						pass.setPipeline(partPipe);
						pass.setUniform("Projection", projBuf);
						pass.setUniform("Atmosphere", uboSlice);
						pass.setVertexBuffer(0, partVb.slice(0L, vbBytes));
						pass.draw(pVerts, 1, 0, 0);
					}
				}
			}
		}

		// =====================================================================
		// PASS 4: SUBTLE FULL-SCENE ATMOSPHERIC MOOD WASH
		// =====================================================================
		if (skyMoodAnim > 0.01f && moodPipe != null) {
			try (RenderPass pass = encoder.createRenderPass(
				() -> "StormVisuals Atmosphere Mood",
				colorView, Optional.empty()
			)) {
				pass.setPipeline(moodPipe);
				pass.setUniform("Atmosphere", uboSlice);
				pass.draw(3, 1, 0, 0);
			}
		}
	}

	private static void ensureSceneCopy(GpuTexture colorTex, int width, int height) {
		if (trackedSourceColor == colorTex && sceneCopyTexture != null && !sceneCopyTexture.isClosed()) {
			return;
		}
		releaseSceneCopy();
		var device = RenderSystem.getDevice();
		sceneCopyTexture = device.createTexture(
			"StormVisuals Atmosphere Scene Copy v2",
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
