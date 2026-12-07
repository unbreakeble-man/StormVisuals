package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.environment.BlindnessFogEnvironment;
import net.minecraft.client.renderer.fog.environment.DarknessFogEnvironment;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NoRender PvP fog filter: pushes Blindness &amp; Darkness fog distances out of sight
 * and zeros modified darkness without breaking FogRenderer's color source lookup.
 */
@Mixin({BlindnessFogEnvironment.class, DarknessFogEnvironment.class})
public abstract class MobEffectFogMixin {
	private boolean stormvisuals$shouldHide() {
		ModuleManager mm = ModuleManager.get();
		if (mm == null || mm.noRender == null || !mm.noRender.isEnabled()) {
			return false;
		}
		if ((Object) this instanceof BlindnessFogEnvironment) {
			return mm.noRenderHide.isEnabled("Blindness");
		}
		if ((Object) this instanceof DarknessFogEnvironment) {
			return mm.noRenderHide.isEnabled("Darkness");
		}
		return false;
	}

	@Inject(method = "setupFog", at = @At("TAIL"))
	private void stormvisuals$pushEffectFogFar(
		FogData fogData, Camera camera, ClientLevel level, float viewDistance, DeltaTracker deltaTracker, CallbackInfo ci
	) {
		if (stormvisuals$shouldHide()) {
			fogData.environmentalStart = 9999.0f;
			fogData.environmentalEnd = 10000.0f;
			fogData.renderDistanceStart = 9999.0f;
			fogData.renderDistanceEnd = 10000.0f;
			fogData.skyEnd = 10000.0f;
		}
	}

	@Inject(method = "getModifiedDarkness", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$zeroModifiedDarkness(
		LivingEntity entity, float darkness, float partialTick, CallbackInfoReturnable<Float> cir
	) {
		if (stormvisuals$shouldHide()) {
			cir.setReturnValue(0.0f);
		}
	}
}
