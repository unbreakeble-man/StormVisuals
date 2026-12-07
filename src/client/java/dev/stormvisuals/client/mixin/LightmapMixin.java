package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Handles Fullbright (Gamma mode) and NoRender darkness/boss world darkening removal
 * cleanly via Minecraft 26.2's {@link LightmapRenderState}.
 */
@Mixin(Lightmap.class)
public abstract class LightmapMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void stormvisuals$applyFullbrightAndNoRender(LightmapRenderState state, CallbackInfo ci) {
		ModuleManager mm = ModuleManager.get();
		if (mm == null || state == null) {
			return;
		}
		if (mm.fullbright != null && mm.fullbright.isEnabled() && mm.fullbrightMode.is("Gamma")) {
			state.brightness = 15.0f;
			state.nightVisionEffectIntensity = 1.0f;
			state.needsUpdate = true;
		}
		if (mm.noRender != null && mm.noRender.isEnabled()) {
			boolean clearDark = mm.noRenderHide.isEnabled("Darkness") || mm.noRenderHide.isEnabled("Blindness");
			boolean clearBoss = clearDark || mm.noRenderHide.isEnabled("Wither");
			if (clearDark && state.darknessEffectScale > 0f) {
				state.darknessEffectScale = 0.0f;
				state.needsUpdate = true;
			}
			if (clearBoss && state.bossOverlayWorldDarkening > 0f) {
				state.bossOverlayWorldDarkening = 0.0f;
				state.needsUpdate = true;
			}
		}
	}
}
