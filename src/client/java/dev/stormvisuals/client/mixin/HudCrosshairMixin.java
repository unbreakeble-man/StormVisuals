package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides vanilla crosshair when StormVisuals Crosshair is enabled,
 * and hides the Nausea confusion overlay when NoRender -> Nausea is active.
 */
@Mixin(Hud.class)
public abstract class HudCrosshairMixin {
	@Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideVanillaCrosshair(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.customCrosshair != null && mm.customCrosshair.isEnabled()) {
			ci.cancel();
		}
	}

	@Inject(method = "extractConfusionOverlay", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$hideNauseaOverlay(GuiGraphicsExtractor graphics, float intensity, CallbackInfo ci) {
		ModuleManager mm = ModuleManager.get();
		if (mm != null && mm.noRender != null && mm.noRender.isEnabled() && mm.noRenderHide.isEnabled("Nausea")) {
			ci.cancel();
		}
	}
}
