package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.showcase.ShowcaseState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides vanilla BossHealthOverlay when StormVisuals' custom island-connected BossBar is enabled.
 */
@Mixin(BossHealthOverlay.class)
public abstract class BossHealthOverlayMixin {
	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$cancelVanillaBossBar(GuiGraphicsExtractor graphics, CallbackInfo ci) {
		if (ShowcaseState.get().hudOverlayEnabled && ModuleManager.get().bossBarHud().isEnabled()) {
			ci.cancel();
		}
	}
}
