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
 * Custom Blaze3D RenderPipelines for Atmosphere (puddles, reflections, wall streams, 3D rain, splashes, drips).
 * Supports immediate disk-first HotSwap compilation without restarting Minecraft.
 */
public final class AtmospherePipelines {
	private static final AtomicInteger REVISION = new AtomicInteger(0);

	/**
	 * 48 bytes per vertex:
	 * Position (RGB32F: 12B) + Normal (RGB32F: 12B) + UV0 (RG32F: 8B) + Color (RGBA32F: 16B)
	 */
	public static final VertexFormat SURFACE_FORMAT = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("Normal", GpuFormat.RGB32_FLOAT)
		.addAttribute("UV0", GpuFormat.RG32_FLOAT)
		.addAttribute("Color", GpuFormat.RGBA32_FLOAT)
		.build();

	/**
	 * 36 bytes per vertex:
	 * Position (RGB32F: 12B) + UV0 (RG32F: 8B) + Color (RGBA32F: 16B)
	 */
	public static final VertexFormat RAIN_FORMAT = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("UV0", GpuFormat.RG32_FLOAT)
		.addAttribute("Color", GpuFormat.RGBA32_FLOAT)
		.build();

	public static final BindGroupLayout ATMOSPHERE_UBO = BindGroupLayout.builder()
		.withUniform("Atmosphere", UniformType.UNIFORM_BUFFER)
		.build();

	public static volatile RenderPipeline SURFACE = null;
	public static volatile RenderPipeline RAIN = null;
	private static volatile boolean compiledOnce = false;

	private AtmospherePipelines() {
	}

	public static boolean ensureReady() {
		if (compiledOnce && SURFACE != null && RAIN != null) {
			return true;
		}
		ShaderSource source = createShaderSource(locateDevShadersDir());
		int rev = REVISION.incrementAndGet();
		RenderPipeline surf = buildSurface(rev);
		RenderPipeline rain = buildRain(rev);
		boolean surfOk = tryCompile(surf, source);
		boolean rainOk = tryCompile(rain, source);
		if (surfOk) SURFACE = surf;
		if (rainOk) RAIN = rain;
		compiledOnce = surfOk && rainOk;
		StormVisualsClient.LOGGER.info("[Atmosphere] GLSL pipelines compiled: surface={}, rain={}", surfOk, rainOk);
		return compiledOnce;
	}

	private static RenderPipeline buildSurface(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/atmosphere_surface" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withBindGroupLayout(ATMOSPHERE_UBO)
			.withVertexShader(id("core/atmosphere_surface"))
			.withFragmentShader(id("core/atmosphere_surface"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
			.withCull(false)
			.withVertexBinding(0, SURFACE_FORMAT)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildRain(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/atmosphere_rain" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION)
			.withBindGroupLayout(ATMOSPHERE_UBO)
			.withVertexShader(id("core/atmosphere_rain"))
			.withFragmentShader(id("core/atmosphere_rain"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
			.withCull(false)
			.withVertexBinding(0, RAIN_FORMAT)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	public static void hotReloadFromDisk(Path shadersCoreDir, String changedFileName) {
		AtmosphereV2Pipelines.hotReloadFromDisk(shadersCoreDir, changedFileName);
		if (shadersCoreDir == null || !Files.isDirectory(shadersCoreDir)) {
			return;
		}
		String baseFilter = changedFileName == null ? "" : changedFileName.replace(".vsh", "").replace(".fsh", "");
		boolean all = baseFilter.isEmpty();
		boolean wantSurf = all || baseFilter.equals("atmosphere_surface");
		boolean wantRain = all || baseFilter.equals("atmosphere_rain");
		if (!wantSurf && !wantRain) {
			return;
		}

		long startNs = System.nanoTime();
		int rev = REVISION.incrementAndGet();
		ShaderSource source = createShaderSource(shadersCoreDir);
		List<String> failed = new ArrayList<>();

		if (wantSurf) {
			RenderPipeline cand = buildSurface(rev);
			if (tryCompile(cand, source)) {
				SURFACE = cand;
			} else {
				failed.add("atmosphere_surface");
			}
		}
		if (wantRain) {
			RenderPipeline cand = buildRain(rev);
			if (tryCompile(cand, source)) {
				RAIN = cand;
			} else {
				failed.add("atmosphere_rain");
			}
		}
		compiledOnce = (SURFACE != null && RAIN != null);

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
							StormVisualsClient.LOGGER.error("[Atmosphere] Failed reading shader {}", file, e);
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
			CompiledRenderPipeline compiled = RenderSystem.getDevice().precompilePipeline(candidate, source);
			return compiled != null && compiled.isValid();
		} catch (Throwable t) {
			StormVisualsClient.LOGGER.error("[Atmosphere] Shader compile exception for {}", candidate.getLocation(), t);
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
