package dev.stormvisuals.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NoRender 1st-person screen overlays: Fire, Water overlay, and Totem pop animation.
 */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
	@Inject(method = "submitFire", at = @At("HEAD"), cancellable = true)
	private static void stormvisuals$hideFireOverlay(
		PoseStack poseStack, SubmitNodeCollector collector, TextureAtlasSprite sprite, CallbackInfo ci
	) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Fire")) {
			ci.cancel();
		}
	}

	@Inject(method = "submitWater", at = @At("HEAD"), cancellable = true)
	private static void stormvisuals$hideWaterOverlay(
		Minecraft minecraft, PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci
	) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Water/Lava")) {
			ci.cancel();
		}
	}

	@Inject(method = "renderItemActivationAnimation", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideTotemPopAnimation(
		PoseStack poseStack, float partialTick, SubmitNodeCollector collector, CallbackInfo ci
	) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Totem Pop")) {
			ci.cancel();
		}
	}
}
