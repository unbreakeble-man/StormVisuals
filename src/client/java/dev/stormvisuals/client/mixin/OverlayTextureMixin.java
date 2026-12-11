package dev.stormvisuals.client.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.Color4;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(OverlayTexture.class)
public abstract class OverlayTextureMixin {
	@Shadow @Final private DynamicTexture texture;

	@Unique private static final int STORMVISUALS_VANILLA_HURT_PIXEL = 0xB2FF0000;
	@Unique private int stormvisuals$hurtPixel = STORMVISUALS_VANILLA_HURT_PIXEL;

	@Inject(method = "getTextureView", at = @At("HEAD"), require = 0)
	private void stormvisuals$updateHitColor(CallbackInfoReturnable<GpuTextureView> cir) {
		ModuleManager modules = ModuleManager.get();
		if (modules == null || modules.hitColor == null || this.texture == null) {
			return;
		}
		int pixel = STORMVISUALS_VANILLA_HURT_PIXEL;
		if (modules.hitColor.isEnabled()) {
			Color4 tint = modules.hitColorTint.getColor();
			// The entity shader uses alpha as the weight of the original texture.
			pixel = tint.withAlpha(1.0f - tint.a()).toArgb();
		}
		if (pixel == this.stormvisuals$hurtPixel) {
			return;
		}

		try {
			NativeImage image = this.texture.getPixels();
			if (image == null) {
				return;
			}
			// The lower half contains the white flash used by effects such as creeper charging.
			for (int y = 0; y < image.getHeight() / 2; y++) {
				for (int x = 0; x < image.getWidth(); x++) {
					image.setPixel(x, y, pixel);
				}
			}
			this.texture.upload();
			this.stormvisuals$hurtPixel = pixel;
		} catch (Throwable ignored) {
			// Some rendering mods manage OverlayTexture GPU backing without CPU pixels.
		}
	}
}
