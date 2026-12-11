package dev.stormvisuals.client.render.core;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.stormvisuals.client.StormVisualsClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

public final class MainMenuSmokePipeline {
	@Nullable private static RenderPipeline pipeline;
	private static boolean attempted;

	private MainMenuSmokePipeline() {
	}

	@Nullable
	public static RenderPipeline get() {
		if (!attempted) {
			try {
				Minecraft mc = Minecraft.getInstance();
				if (mc != null && mc.getShaderManager() != null
					&& com.mojang.blaze3d.systems.RenderSystem.getDevice() != null) {
					attempted = true;
					tryReload(0, mc.getShaderManager()::getShader);
				}
			} catch (Throwable ignored) {
				pipeline = null;
			}
		}
		return pipeline;
	}

	static boolean tryReload(int revision, ShaderSource source) {
		var builder = RenderPipeline.builder()
			.withLocation(id("pipeline/main_menu_smoke" + (revision > 0 ? "_r" + revision : "")))
			.withBindGroupLayout(BindGroupLayouts.GLOBALS)
			.withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
			.withVertexShader(id("core/main_menu_smoke"))
			.withFragmentShader(id("core/main_menu_smoke"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		if (revision > 0) builder.withShaderDefine("STORM_HOTSWAP_REV", revision);
		RenderPipeline candidate = builder.build();
		if (!StormRenderPipelines.tryCompile(candidate, source)) return false;
		pipeline = candidate;
		attempted = true;
		return true;
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, path);
	}
}
