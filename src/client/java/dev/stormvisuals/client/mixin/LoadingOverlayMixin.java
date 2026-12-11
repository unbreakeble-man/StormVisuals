package dev.stormvisuals.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.stormvisuals.client.gui.menu.MenuRedirectHandler;
import dev.stormvisuals.client.gui.menu.StormLoadingScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow private float currentProgress;
	@Shadow private long fadeOutStart;

	@Unique private long stormvisuals$firstFrame = -1L;

	@ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
	private int stormvisuals$background(int vanillaColor) {
		return MenuRedirectHandler.loadingBackgroundColor();
	}

	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V"))
	private void stormvisuals$replaceLogo(
		GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier texture,
		int x, int y, float u, float v, int width, int height, int regionWidth, int regionHeight,
		int textureWidth, int textureHeight, int color, Operation<Void> original
	) {
		// The vanilla logo is split into two blits. Draw the full StormVisuals overlay at the first one.
		if (v != 0f) return;

		long now = Util.getMillis();
		if (this.stormvisuals$firstFrame < 0L) this.stormvisuals$firstFrame = now;
		float progress = this.fadeOutStart >= 0L ? 1f : Math.min(this.currentProgress, 0.99f);
		float motion = this.minecraft.options.screenEffectScale().get().floatValue();
		StormLoadingScreen.extract(graphics, (now - this.stormvisuals$firstFrame) / 1000.0, progress, (color >>> 24) / 255f, motion);
	}

	@Inject(method = "extractProgressBar", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideVanillaProgress(
		GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, float alpha, CallbackInfo ci
	) {
		ci.cancel();
	}
}
