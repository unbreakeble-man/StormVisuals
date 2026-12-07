package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NoRender particle suppression: hides obstructive Totem of Undying particle bursts in PvP.
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {
	@Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideTotemEmitter1(Entity entity, ParticleOptions options, CallbackInfo ci) {
		if (shouldHideTotem(options)) {
			ci.cancel();
		}
	}

	@Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideTotemEmitter2(Entity entity, ParticleOptions options, int lifetime, CallbackInfo ci) {
		if (shouldHideTotem(options)) {
			ci.cancel();
		}
	}

	private static boolean shouldHideTotem(ParticleOptions options) {
		if (options == null || options.getType() != ParticleTypes.TOTEM_OF_UNDYING) {
			return false;
		}
		ModuleManager mm = ModuleManager.get();
		return mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Totem Particles");
	}
}
