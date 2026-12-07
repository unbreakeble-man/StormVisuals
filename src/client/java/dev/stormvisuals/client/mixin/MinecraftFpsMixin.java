package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.FramerateLimiter;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftFpsMixin {
	@Inject(method = "runTick(Z)V", at = @At("TAIL"))
	private void stormvisuals$applyHighFpsLimit(CallbackInfo ci) {
		if (!ModuleManager.get().fpsLock.isEnabled()) {
			return;
		}
		Minecraft client = (Minecraft) (Object) this;
		int limit = client.gameRenderer.gameRenderState().framerateLimit;
		// Minecraft only invokes its limiter below 260 FPS.
		if (limit >= 260) {
			FramerateLimiter.limitDisplayFPS(limit);
		}
	}
}
