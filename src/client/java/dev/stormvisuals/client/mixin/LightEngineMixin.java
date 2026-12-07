package dev.stormvisuals.client.mixin;

import dev.stormvisuals.client.render.visuals.FullbrightHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.BlockLightEngine;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Injects client-side-only dynamic torch block light around the player when Fullbright -> Dynamic is active.
 */
@Mixin(LightEngine.class)
public abstract class LightEngineMixin {
	@Shadow
	@Final
	protected LightChunkGetter chunkSource;

	@Inject(method = "getLightValue", at = @At("RETURN"), cancellable = true)
	private void stormvisuals$applyDynamicTorchLight(BlockPos pos, CallbackInfoReturnable<Integer> cir) {
		if (!FullbrightHandler.isDynamicActive()) {
			return;
		}
		if (!((Object) this instanceof BlockLightEngine)) {
			return;
		}
		if (this.chunkSource == null || !(this.chunkSource.getLevel() instanceof ClientLevel)) {
			return;
		}
		int dyn = FullbrightHandler.computeDynamicBlockLight(pos);
		if (dyn > cir.getReturnValue()) {
			cir.setReturnValue(dyn);
		}
	}
}
