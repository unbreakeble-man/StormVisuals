package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.environment.LavaFogEnvironment;
import net.minecraft.client.renderer.fog.environment.WaterFogEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NoRender fluid fog filter: pushes underwater &amp; under-lava fog distances out of sight
 * while keeping {@code isApplicable} intact so {@code FogRenderer.computeFogColor} always has a valid color source.
 */
@Mixin({WaterFogEnvironment.class, LavaFogEnvironment.class})
public abstract class FluidFogMixin {
	@Inject(method = "setupFog", at = @At("TAIL"))
	private void stormvisuals$pushFluidFogFar(
		FogData fogData, Camera camera, ClientLevel level, float viewDistance, DeltaTracker deltaTracker, CallbackInfo ci
	) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Water/Lava")) {
			fogData.environmentalStart = 9999.0f;
			fogData.environmentalEnd = 10000.0f;
			fogData.renderDistanceStart = 9999.0f;
			fogData.renderDistanceEnd = 10000.0f;
			fogData.skyEnd = 10000.0f;
		}
	}
}
