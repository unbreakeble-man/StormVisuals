package dev.stormvisuals.client.render.core;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Custom Blaze3D RenderPipelines for StormVisuals with atomic, crash-proof live GLSL HotSwap.
 * <p>
 * During HotSwap, candidate pipelines are compiled & validated on the GPU BEFORE swapping;
 * if an edited shader has a GLSL syntax error, the previous valid pipeline stays active.
 */
public final class StormRenderPipelines {
	private static final AtomicInteger REVISION = new AtomicInteger(0);
	private static volatile boolean splashPrecomplied = false;

	/** Precompiles SDF_SHAPE, MTSDF_TEXT, and PNG_ICON directly from classpath so Render2D works on frame 0 of LoadingOverlay. */
	public static boolean ensureSplashReady() {
		if (splashPrecomplied) {
			return true;
		}
		try {
			ShaderSource cpSource = (shaderId, type) -> {
				if (StormVisualsClient.MOD_ID.equals(shaderId.getNamespace()) && shaderId.getPath().startsWith("core/")) {
					String base = shaderId.getPath().substring("core/".length());
					String ext = (type == ShaderType.VERTEX) ? ".vsh" : ".fsh";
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
			boolean ok = tryCompile(SDF_SHAPE, cpSource)
				&& tryCompile(MTSDF_TEXT, cpSource)
				&& tryCompile(PNG_ICON, cpSource);
			if (ok) {
				splashPrecomplied = true;
			}
			return ok;
		} catch (Throwable t) {
			return false;
		}
	}

	public static volatile RenderPipeline SDF_SHAPE = buildSdfShape(0);
	public static volatile RenderPipeline MTSDF_TEXT = buildMtsdfText(0);
	public static volatile RenderPipeline PNG_ICON = buildPngIcon(0);
	public static volatile RenderPipeline GAUSSIAN_BLUR_H = buildGaussianBlur(0, false);
	public static volatile RenderPipeline GAUSSIAN_BLUR_V = buildGaussianBlur(0, true);
	public static volatile RenderPipeline ROUNDED_BLUR = buildRoundedBlur(0);
	public static volatile RenderPipeline MOTION_BLUR = buildMotionBlur(0);
	public static volatile RenderPipeline MENU_BG = buildMenuBg(0);
	public static volatile RenderPipeline WORLD_GLOW = buildWorldGlow(0);
	public static volatile RenderType WORLD_GLOW_RENDER_TYPE = buildWorldGlowRenderType(WORLD_GLOW, 0);
	public static volatile RenderPipeline WORLD_CRYSTAL = buildWorldCrystal(0);
	public static volatile RenderType WORLD_CRYSTAL_RENDER_TYPE = buildWorldCrystalRenderType(WORLD_CRYSTAL, 0);

	private StormRenderPipelines() {
	}

	private static RenderPipeline buildSdfShape(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/sdf_shape" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.GLOBALS)
			.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexShader(id("core/sdf_shape"))
			.withFragmentShader(id("core/sdf_shape"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildMtsdfText(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/mtsdf_text" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.GLOBALS)
			.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexShader(id("core/mtsdf_text"))
			.withFragmentShader(id("core/mtsdf_text"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildPngIcon(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/png_icon" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.GLOBALS)
			.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexShader(id("core/png_icon"))
			.withFragmentShader(id("core/png_icon"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildGaussianBlur(int rev, boolean vertical) {
		String name = "pipeline/gaussian_blur_" + (vertical ? "v" : "h") + suffix(rev);
		var b = RenderPipeline.builder()
			.withLocation(id(name))
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexShader(id("core/gaussian_blur"))
			.withFragmentShader(id("core/gaussian_blur"))
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withCull(false)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (vertical) b.withShaderDefine("BLUR_VERTICAL");
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildRoundedBlur(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/rounded_blur" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.GLOBALS)
			.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
			.withVertexShader(id("core/rounded_blur"))
			.withFragmentShader(id("core/rounded_blur"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildMotionBlur(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/motion_blur" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withBindGroupLayout(BindGroupLayout.builder().withUniform("MotionBlur", UniformType.UNIFORM_BUFFER).build())
			.withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
			.withFragmentShader(id("core/motion_blur"))
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withCull(false)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	public static RenderPipeline getMenuBg() {
		if (MENU_BG == null) {
			MENU_BG = buildMenuBg(0);
		}
		return MENU_BG;
	}

	private static RenderPipeline buildMenuBg(int rev) {
		var b = RenderPipeline.builder()
			.withLocation(id("pipeline/menu_bg" + suffix(rev)))
			.withBindGroupLayout(BindGroupLayouts.GLOBALS)
			.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
			.withVertexShader(id("core/menu_bg"))
			.withFragmentShader(id("core/menu_bg"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderPipeline buildWorldGlow(int rev) {
		var b = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(id("pipeline/world_glow" + suffix(rev)))
			.withVertexShader(id("core/world_glow"))
			.withFragmentShader(id("core/world_glow"))
			.withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
			.withCull(false)
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderType buildWorldGlowRenderType(RenderPipeline pipeline, int rev) {
		return RenderType.create(
			"stormvisuals_world_glow" + suffix(rev),
			RenderSetup.builder(pipeline)
				.setOutputTarget(OutputTarget.MAIN_TARGET)
				.createRenderSetup()
		);
	}

	private static RenderPipeline buildWorldCrystal(int rev) {
		var b = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(id("pipeline/world_crystal" + suffix(rev)))
			.withVertexShader(Identifier.withDefaultNamespace("core/position_color"))
			.withFragmentShader(Identifier.withDefaultNamespace("core/position_color"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
			.withCull(false)
			.withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
		if (rev > 0) b.withShaderDefine("STORM_HOTSWAP_REV", rev);
		return b.build();
	}

	private static RenderType buildWorldCrystalRenderType(RenderPipeline pipeline, int rev) {
		return RenderType.create(
			"stormvisuals_world_crystal" + suffix(rev),
			RenderSetup.builder(pipeline)
				.setOutputTarget(OutputTarget.MAIN_TARGET)
				.createRenderSetup()
		);
	}

	/**
	 * Safely recompiles StormVisuals GLSL shaders directly from the dev source folder on disk.
	 * Invalid shaders are rejected cleanly while preserving the previous working pipelines.
	 */
	public static void hotReloadFromDisk(Path shadersCoreDir, String changedFileName) {
		if (shadersCoreDir == null || !Files.isDirectory(shadersCoreDir)) {
			return;
		}
		long startNs = System.nanoTime();
		int rev = REVISION.incrementAndGet();

		ShaderSource diskSource = (shaderId, type) -> {
			if (StormVisualsClient.MOD_ID.equals(shaderId.getNamespace()) && shaderId.getPath().startsWith("core/")) {
				String base = shaderId.getPath().substring("core/".length());
				String ext = (type == ShaderType.VERTEX) ? ".vsh" : ".fsh";
				Path file = shadersCoreDir.resolve(base + ext);
				if (Files.isRegularFile(file)) {
					try {
						return Files.readString(file, StandardCharsets.UTF_8);
					} catch (Exception e) {
						StormVisualsClient.LOGGER.error("Failed reading shader {}", file, e);
					}
				}
			}
			return Minecraft.getInstance().getShaderManager().getShader(shaderId, type);
		};

		List<String> failed = new ArrayList<>();
		String baseFilter = changedFileName == null ? "" : changedFileName.replace(".vsh", "").replace(".fsh", "");
		boolean all = baseFilter.isEmpty();

		if (all || baseFilter.equals("sdf_shape")) {
			RenderPipeline cand = buildSdfShape(rev);
			if (tryCompile(cand, diskSource)) SDF_SHAPE = cand; else failed.add("sdf_shape");
		}
		if (all || baseFilter.equals("mtsdf_text")) {
			RenderPipeline cand = buildMtsdfText(rev);
			if (tryCompile(cand, diskSource)) MTSDF_TEXT = cand; else failed.add("mtsdf_text");
		}
		if (all || baseFilter.equals("png_icon")) {
			RenderPipeline cand = buildPngIcon(rev);
			if (tryCompile(cand, diskSource)) PNG_ICON = cand; else failed.add("png_icon");
		}
		if (all || baseFilter.equals("gaussian_blur")) {
			RenderPipeline h = buildGaussianBlur(rev, false);
			RenderPipeline v = buildGaussianBlur(rev, true);
			if (tryCompile(h, diskSource) && tryCompile(v, diskSource)) {
				GAUSSIAN_BLUR_H = h;
				GAUSSIAN_BLUR_V = v;
			} else {
				failed.add("gaussian_blur");
			}
		}
		if (all || baseFilter.equals("rounded_blur")) {
			RenderPipeline cand = buildRoundedBlur(rev);
			if (tryCompile(cand, diskSource)) ROUNDED_BLUR = cand; else failed.add("rounded_blur");
		}
		if (all || baseFilter.equals("motion_blur")) {
			RenderPipeline cand = buildMotionBlur(rev);
			if (tryCompile(cand, diskSource)) MOTION_BLUR = cand; else failed.add("motion_blur");
		}
		if (all || baseFilter.equals("menu_bg")) {
			RenderPipeline cand = buildMenuBg(rev);
			if (tryCompile(cand, diskSource)) MENU_BG = cand; else failed.add("menu_bg");
		}
		if (all || baseFilter.equals("main_menu_smoke")) {
			if (!MainMenuSmokePipeline.tryReload(rev, diskSource)) failed.add("main_menu_smoke");
		}
		if (all || baseFilter.equals("world_glow")) {
			RenderPipeline cand = buildWorldGlow(rev);
			if (tryCompile(cand, diskSource)) {
				WORLD_GLOW = cand;
				WORLD_GLOW_RENDER_TYPE = buildWorldGlowRenderType(cand, rev);
			} else {
				failed.add("world_glow");
			}
		}
		dev.stormvisuals.client.render.atmosphere.AtmospherePipelines.hotReloadFromDisk(shadersCoreDir, changedFileName);

		long ms = (System.nanoTime() - startNs) / 1_000_000L;
		if (failed.isEmpty()) {
			String label = all ? "all GLSL shaders" : changedFileName;
			StormVisualsClient.LOGGER.info("[HotSwap] Recompiled {} in {}ms (rev {})", label, ms, rev);
			SafeRenderGuard.showToast("HotSwap GLSL: " + label + " (" + ms + "ms)", false);
		} else {
			String err = "GLSL Error: " + String.join(", ", failed) + " (kept prev)";
			StormVisualsClient.LOGGER.error("[HotSwap] {}", err);
			SafeRenderGuard.showToast(err, true);
		}
	}

	static boolean tryCompile(RenderPipeline candidate, ShaderSource source) {
		try {
			var device = RenderSystem.getDevice();
			if (device == null) {
				return false;
			}
			CompiledRenderPipeline compiled = device.precompilePipeline(candidate, source);
			return compiled != null && compiled.isValid();
		} catch (Throwable t) {
			StormVisualsClient.LOGGER.error("Shader compile exception for {}", candidate.getLocation(), t);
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
