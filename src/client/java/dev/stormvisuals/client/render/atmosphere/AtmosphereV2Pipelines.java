package dev.stormvisuals.client.render.atmosphere;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Blaze3D pipelines for Atmosphere v2:
 * <ul>
 *     <li>{@code SKY} — Depth-tested ({@code CompareOp.EQUAL} at z=0) storm/winter 3D sky dome</li>
 *     <li>{@code MOOD} — Fullscreen atmospheric color/mist wash</li>
 *     <li>{@code GROUND} — Optimized top-only puddles/reflections/footprints + 3D trampleable snowdrifts</li>
 *     <li>{@code PARTICLES} — Bold volumetric rain streaks, splashes, crystalline snowflakes &amp; foot puffs</li>
 * </ul>
 */
public final class AtmosphereV2Pipelines {
	private static final AtomicInteger REVISION = new AtomicInteger(0);

	/** 36 bytes/vert: Position (12B) + UV0 (8B) + Color (16B) */
	public static final VertexFormat GROUND_FORMAT = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("UV0", GpuFormat.RG32_FLOAT)
		.addAttribute("Color", GpuFormat.RGBA32_FLOAT)
		.build();

	/** 36 bytes/vert: Position (12B) + UV0 (8B) + Color (16B) */
	public static final VertexFormat PARTICLE_FORMAT = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("UV0", GpuFormat.RG32_FLOAT)
		.addAttribute("Color", GpuFormat.RGBA32_FLOAT)
		.build();

	public static final BindGroupLayout ATMOSPHERE_UBO = BindGroupLayout.builder()
		.withUniform("Atmosphere", UniformType.UNIFORM_BUFFER)
		.build();

	public static final BindGroupLayout TRAILS_UBO = BindGroupLayout.builder()
		.withUniform("Trails", UniformType.UNIFORM_BUFFER)
		.build();

	public static volatile RenderPipeline SKY = null;
	public static volatile RenderPipeline MOOD = null;
	public static volatile RenderPipeline GROUND = null;
	public static volatile RenderPipeline PARTICLES = null;
	private static volatile boolean compiledOnce = false;

	private AtmosphereV2Pipelines() {
	}

	public static boolean ensureReady() {
		if (compiledOnce && SKY != null && MOOD != null && GROUND != null && PARTICLES != null) {
			return true;
		}
		ShaderSource source = createShaderSource(locateDevShadersDir());
		int rev = REVISION.incrementAndGet();
		RenderPipeline sky = buildSky(rev);
		RenderPipeline mood = buildMood(rev);
		RenderPipeline ground = buildGround(rev);
		RenderPipeline particles = buildParticles(rev);

		boolean okSky = tryCompile(sky, source);
		boolean okMood = tryCompile(mood, source);
		boolean okGround = tryCompile(ground, source);
		boolean okParticles = tryCompile(particles, source);

		if (okSky) SKY = sky;
		if (okMood) MOOD = mood;
		if (okGround) GROUND = ground;
		if (okParticles) PARTICLES = particles;
		compiledOnce = okSky && okMood && okGround && okParticles;

		StormVisualsClient.LOGGER.info(
			"[Atmosphere v2] GLSL pipelines compiled: sky={}, mood={}, ground={}, particles={}",
			okSky, okMood, okGround, okParticles
		);
		return compiledOnce;
	}

	private static RenderPipeline buildSky(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/atmosphere_sky" + suffix(rev)))
			.withBindGroupLayout(ATMOSPHERE_UBO)
			.withVertexShader(id("core/atmosphere_sky"))
			.withFragmentShader(id("core/atmosphere_sky"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(new DepthStencilState(CompareOp.EQUAL, false))
			.withCull(false)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildMood(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/atmosphere_mood" + suffix(rev)))
			.withBindGroupLayout(ATMOSPHERE_UBO)
			.withVertexShader(id("core/atmosphere_sky"))
			.withFragmentShader(id("core/atmosphere_mood"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withCull(false)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildGround(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/atmosphere_ground" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withBindGroupLayout(ATMOSPHERE_UBO)
			.withBindGroupLayout(TRAILS_UBO)
			.withVertexShader(id("core/atmosphere_ground"))
			.withFragmentShader(id("core/atmosphere_ground"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
			.withCull(false)
			.withVertexBinding(0, GROUND_FORMAT)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildParticles(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/atmosphere_particles" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION)
			.withBindGroupLayout(ATMOSPHERE_UBO)
			.withVertexShader(id("core/atmosphere_particles"))
			.withFragmentShader(id("core/atmosphere_particles"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
			.withCull(false)
			.withVertexBinding(0, PARTICLE_FORMAT)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	public static void hotReloadFromDisk(Path shadersCoreDir, String changedFileName) {
		if (shadersCoreDir == null || !Files.isDirectory(shadersCoreDir)) {
			return;
		}
		String base = changedFileName == null ? "" : changedFileName.replace(".vsh", "").replace(".fsh", "");
		boolean all = base.isEmpty();
		boolean wantSky = all || base.equals("atmosphere_sky");
		boolean wantMood = all || base.equals("atmosphere_mood") || base.equals("atmosphere_sky");
		boolean wantGround = all || base.equals("atmosphere_ground");
		boolean wantPart = all || base.equals("atmosphere_particles");
		if (!wantSky && !wantMood && !wantGround && !wantPart) {
			return;
		}

		long startNs = System.nanoTime();
		int rev = REVISION.incrementAndGet();
		ShaderSource source = createShaderSource(shadersCoreDir);
		List<String> failed = new ArrayList<>();

		if (wantSky) {
			RenderPipeline c = buildSky(rev);
			if (tryCompile(c, source)) SKY = c; else failed.add("atmosphere_sky");
		}
		if (wantMood) {
			RenderPipeline c = buildMood(rev);
			if (tryCompile(c, source)) MOOD = c; else failed.add("atmosphere_mood");
		}
		if (wantGround) {
			RenderPipeline c = buildGround(rev);
			if (tryCompile(c, source)) GROUND = c; else failed.add("atmosphere_ground");
		}
		if (wantPart) {
			RenderPipeline c = buildParticles(rev);
			if (tryCompile(c, source)) PARTICLES = c; else failed.add("atmosphere_particles");
		}
		compiledOnce = (SKY != null && MOOD != null && GROUND != null && PARTICLES != null);

		long ms = (System.nanoTime() - startNs) / 1_000_000L;
		if (!all) {
			if (failed.isEmpty()) {
				StormVisualsClient.LOGGER.info("[HotSwap] Atmosphere GLSL {} recompiled in {}ms (rev {})", changedFileName, ms, rev);
				SafeRenderGuard.showToast("HotSwap GLSL: " + changedFileName + " (" + ms + "ms)", false);
			} else {
				String err = "GLSL Error: " + String.join(", ", failed) + " (kept prev)";
				StormVisualsClient.LOGGER.error("[HotSwap] {}", err);
				SafeRenderGuard.showToast(err, true);
			}
		}
	}

	private static ShaderSource createShaderSource(Path devShadersDir) {
		return (shaderId, type) -> {
			if (StormVisualsClient.MOD_ID.equals(shaderId.getNamespace()) && shaderId.getPath().startsWith("core/")) {
				String base = shaderId.getPath().substring("core/".length());
				String ext = (type == ShaderType.VERTEX) ? ".vsh" : ".fsh";
				if (devShadersDir != null) {
					Path file = devShadersDir.resolve(base + ext);
					if (Files.isRegularFile(file)) {
						try {
							return Files.readString(file, StandardCharsets.UTF_8);
						} catch (Exception e) {
							StormVisualsClient.LOGGER.error("[Atmosphere v2] Failed reading shader {}", file, e);
						}
					}
				}
				String cpPath = "/assets/" + StormVisualsClient.MOD_ID + "/shaders/core/" + base + ext;
				try (var in = StormVisualsClient.class.getResourceAsStream(cpPath)) {
					if (in != null) {
						return new String(in.readAllBytes(), StandardCharsets.UTF_8);
					}
				} catch (Exception ignored) {
				}
			}
			return Minecraft.getInstance().getShaderManager().getShader(shaderId, type);
		};
	}

	private static Path locateDevShadersDir() {
		try {
			Path gameDir = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
			Path[] candidates = {
				gameDir.resolve("..").resolve("src/client/resources/assets/stormvisuals/shaders/core").normalize(),
				gameDir.resolve("src/client/resources/assets/stormvisuals/shaders/core").normalize()
			};
			for (Path c : candidates) {
				if (Files.isDirectory(c)) {
					return c;
				}
			}
		} catch (Exception ignored) {
		}
		return null;
	}

	private static boolean tryCompile(RenderPipeline candidate, ShaderSource source) {
		try {
			var device = RenderSystem.getDevice();
			if (device == null) {
				return false;
			}
			CompiledRenderPipeline compiled = device.precompilePipeline(candidate, source);
			return compiled != null && compiled.isValid();
		} catch (Throwable t) {
			StormVisualsClient.LOGGER.error("[Atmosphere v2] Shader compile exception for {}", candidate.getLocation(), t);
			return false;
		}
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, path);
	}

	private static String suffix(int rev) {
		return rev > 0 ? ("_r" + rev) : "";
	}
}
