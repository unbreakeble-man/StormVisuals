package dev.stormvisuals.client.mixin;

import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vulkan.VulkanGpuTextureView;
import dev.stormvisuals.client.render.blur.GaussianBlurEngine;
import dev.stormvisuals.client.render.core.ShapeDataAtlas;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.IconManager;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.TextureSetup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void stormvisuals$beforeGuiRender(CallbackInfo ci) {
		ShapeDataAtlas.getInstance().uploadFrame();
		GaussianBlurEngine.get().executeIfNeeded();
	}

	@Inject(method = "executeDraw", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$skipClosedVulkanTextures(GuiRenderer.Draw draw, RenderPass pass, CallbackInfo ci) {
		TextureSetup textures = draw.textureSetup();
		// GUI glyphs can retain a closed image view after a resource reload.
		if (stormvisuals$isClosedVulkanView(textures.texure0())
				|| stormvisuals$isClosedVulkanView(textures.texure1())
				|| stormvisuals$isClosedVulkanView(textures.texure2())) {
			ci.cancel();
		}
	}

	@Unique
	private static boolean stormvisuals$isClosedVulkanView(GpuTextureView view) {
		return view instanceof VulkanGpuTextureView && view.isClosed();
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void stormvisuals$onGuiRendererClose(CallbackInfo ci) {
		GaussianBlurEngine.get().close();
		ShapeDataAtlas.getInstance().close();
		MsdfFonts.closeAll();
		IconManager.get().closeAll();
	}
}
