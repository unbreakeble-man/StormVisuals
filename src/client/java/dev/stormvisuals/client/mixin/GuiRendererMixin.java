package dev.stormvisuals.client.mixin;

import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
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
	@Inject(method = "render", at = @At("HEAD"), require = 0)
	private void stormvisuals$beforeGuiRender(CallbackInfo ci) {
		SafeRenderGuard.run("ShapeDataAtlas", () -> ShapeDataAtlas.getInstance().uploadFrame());
		SafeRenderGuard.run("GaussianBlur", () -> GaussianBlurEngine.get().executeIfNeeded());
	}

	@Inject(method = "executeDraw", at = @At("HEAD"), cancellable = true, require = 0)
	private void stormvisuals$skipClosedTextures(GuiRenderer.Draw draw, RenderPass pass, CallbackInfo ci) {
		if (draw == null) {
			return;
		}
		TextureSetup textures = draw.textureSetup();
		if (textures == null) {
			return;
		}
		// GUI glyphs or custom views can retain a closed texture view after a resource reload on OpenGL or Vulkan.
		if (stormvisuals$isClosedView(textures.texure0())
				|| stormvisuals$isClosedView(textures.texure1())
				|| stormvisuals$isClosedView(textures.texure2())) {
			ci.cancel();
		}
	}

	@Unique
	private static boolean stormvisuals$isClosedView(GpuTextureView view) {
		return view != null && view.isClosed();
	}

	@Inject(method = "close", at = @At("HEAD"), require = 0)
	private void stormvisuals$onGuiRendererClose(CallbackInfo ci) {
		SafeRenderGuard.run("GuiRendererClose", () -> {
			GaussianBlurEngine.get().close();
			ShapeDataAtlas.getInstance().close();
			MsdfFonts.closeAll();
			IconManager.get().closeAll();
		});
	}
}
