package dev.stormvisuals.client.mixin;

import com.mojang.datafixers.util.Either;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import net.minecraft.client.gui.font.providers.GlyphProviderDefinition;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;

/**
 * Mitigates the FreeType RCE vulnerability ("minecraft2shell" / malicious TTF/OTF in resource packs)
 * by completely blocking TrueType font parsing before native FreeType is ever invoked.
 * Vanilla Minecraft bitmap fonts and StormVisuals MTSDF fonts are unaffected.
 */
@Mixin(TrueTypeGlyphProviderDefinition.class)
public abstract class TrueTypeFontGuardMixin {
	@Shadow
	@Final
	private Identifier location;

	@Inject(method = "unpack", at = @At("HEAD"), cancellable = true)
	private void stormvisuals$blockFreeTypeRce(
		CallbackInfoReturnable<Either<GlyphProviderDefinition.Loader, GlyphProviderDefinition.Reference>> cir
	) {
		StormVisualsClient.LOGGER.warn(
			"[Security] Blocked TrueType/FreeType font '{}' (minecraft2shell RCE protection)",
			this.location
		);
		SafeRenderGuard.showToast("Security: blocked TTF font (" + this.location.getPath() + ")", true);
		cir.setReturnValue(Either.left(resourceManager -> {
			throw new IOException("Blocked TrueType font by StormVisuals FreeType RCE protection: " + this.location);
		}));
	}
}
